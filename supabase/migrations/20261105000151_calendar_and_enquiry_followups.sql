-- Missed arrivals remain reviewable even when their dates have left the calendar.
create function public.reservation_missed_arrivals(p_property uuid)returns jsonb language plpgsql stable security definer set search_path=''as $$
declare day date;begin
 if not private.has_permission(p_property,'reservations.read')then raise exception 'Reservation access required.'using errcode='42501';end if;
 select(now()at time zone timezone)::date into day from public.properties where id=p_property;
 return jsonb_build_object('total',(select count(*)from public.reservations where property_id=p_property and status='confirmed'and check_in<day),'rows',coalesce((select jsonb_agg(x)from(select r.id,g.full_name as guest,r.check_in,private.whatsapp_reservation_room_name(r.id)as room from public.reservations r join public.guests g on g.id=r.guest_id where r.property_id=p_property and r.status='confirmed'and r.check_in<day order by r.check_in,r.id limit 20)x),'[]'::jsonb));
end $$;
revoke all on function public.reservation_missed_arrivals(uuid)from public,anon;grant execute on function public.reservation_missed_arrivals(uuid)to authenticated;

alter table public.whatsapp_booking_settings add column followup_enabled boolean not null default true,add column followup_minutes integer not null default 30 check(followup_minutes between 15 and 180),add column followup_body text not null default 'Hi! You were enquiring about rooms at {{hotel_name}}. Would you like to continue planning your stay?'check(length(followup_body)between 10 and 700);
create function public.save_whatsapp_booking_followup(p_property uuid,p_version integer,p_enabled boolean,p_minutes integer,p_body text)returns void language plpgsql security definer set search_path=''as $$begin
 if not private.has_permission(p_property,'staff.manage')then raise exception 'Hotel administrator access required.'using errcode='42501';end if;
 perform 1 from public.properties where id=p_property for update;perform private.staff_share(p_property);
 if coalesce((select version from public.whatsapp_booking_settings where property_id=p_property),0)<>p_version then raise exception 'Booking settings changed. Refresh and review.'using errcode='40001';end if;
 if p_enabled is null or p_minutes is null or p_minutes not between 15 and 180 or p_body is null or length(trim(p_body))not between 10 and 700 or regexp_replace(p_body,'\{\{hotel_name\}\}','','g')~'\{\{|\}\}'then raise exception 'Use 15–180 minutes and 10–700 characters. Only {{hotel_name}} is supported.'using errcode='22023';end if;
 insert into public.whatsapp_booking_settings(property_id,followup_enabled,followup_minutes,followup_body)values(p_property,p_enabled,p_minutes,trim(p_body))on conflict(property_id)do update set followup_enabled=excluded.followup_enabled,followup_minutes=excluded.followup_minutes,followup_body=excluded.followup_body,version=whatsapp_booking_settings.version+1;
 insert into public.whatsapp_automation_audit(property_id,tenant_id,actor,action,details)select id,tenant_id,auth.uid(),'enquiry_followup_configured',jsonb_build_object('enabled',p_enabled,'minutes',p_minutes)from public.properties where id=p_property;
end $$;
revoke all on function public.save_whatsapp_booking_followup(uuid,integer,boolean,integer,text)from public,anon;grant execute on function public.save_whatsapp_booking_followup(uuid,integer,boolean,integer,text)to authenticated;
-- Existing hotels without an explicit settings row get the same documented defaults.
do $$declare d text;begin d:=pg_get_functiondef('public.whatsapp_booking_workspace(uuid)'::regprocedure);d:=replace(d,$old$jsonb_build_object('enabled',true,'version',0)$old$,$new$jsonb_build_object('enabled',true,'version',0,'followup_enabled',true,'followup_minutes',30,'followup_body','Hi! You were enquiring about rooms at {{hotel_name}}. Would you like to continue planning your stay?')$new$);execute d;end $$;

create table private.whatsapp_enquiry_followups(
 conversation_id uuid primary key references public.conversations(id)on delete cascade,session_key uuid not null,source_message uuid not null references public.messages(id)on delete cascade,
 due_at timestamptz not null,reply_at timestamptz not null,state text not null default 'pending'check(state in('pending','queued','cancelled')),message_id uuid references public.messages(id)on delete set null,reason text
);
revoke all on private.whatsapp_enquiry_followups from public,anon,authenticated,service_role;
create function private.track_enquiry_followup()returns trigger language plpgsql security definer set search_path=''as $$
declare s private.whatsapp_booking_sessions;cfg public.whatsapp_booking_settings;key uuid;c public.conversations;begin
 if new.direction='in'then
  update private.whatsapp_enquiry_followups set state='cancelled',reason='Guest replied.'where conversation_id=new.conversation_id and state='queued';
  update private.whatsapp_enquiry_followups f set source_message=new.id,reply_at=coalesce(new.created_at,now()),due_at=now()+make_interval(mins=>coalesce((select followup_minutes from public.whatsapp_booking_settings where property_id=new.property_id),30))where conversation_id=new.conversation_id and state='pending';return new;
 end if;
 if new.guest_reply_to is null or new.journey_purpose not in('enquiry_booking','public_hotel:rooms')then return new;end if;
 select *into c from public.conversations where id=new.conversation_id;select *into s from private.whatsapp_booking_sessions where conversation_id=c.id;select *into cfg from public.whatsapp_booking_settings where property_id=c.property_id;
 if not private.whatsapp_enquiry(c.id)or not coalesce(cfg.followup_enabled,true)or not coalesce(cfg.enabled,true)or s.step in('awaiting_payment','booked','cancelled')or(s.id is null and new.journey_purpose<>'public_hotel:rooms')then return new;end if;
 key:=coalesce(s.id,c.id);
 insert into private.whatsapp_enquiry_followups(conversation_id,session_key,source_message,due_at,reply_at)values(c.id,key,new.guest_reply_to,now()+make_interval(mins=>coalesce(cfg.followup_minutes,30)),c.last_inbound_at)
 on conflict(conversation_id)do update set session_key=excluded.session_key,source_message=excluded.source_message,due_at=excluded.due_at,reply_at=excluded.reply_at,state='pending',message_id=null,reason=null where whatsapp_enquiry_followups.session_key<>excluded.session_key or whatsapp_enquiry_followups.state='pending';return new;
end $$;
create trigger track_enquiry_followup after insert on public.messages for each row execute function private.track_enquiry_followup();
create function public.dispatch_whatsapp_enquiry_followups(p_limit integer default 25)returns integer language plpgsql security definer set search_path=''as $$
declare job private.whatsapp_enquiry_followups;c public.conversations;cfg public.whatsapp_booking_settings;body text;mid uuid;n integer:=0;begin
 for c in select cv.*from public.conversations cv join private.whatsapp_enquiry_followups f on f.conversation_id=cv.id where f.state='pending'and f.due_at<=now()order by f.due_at limit greatest(1,least(p_limit,100))for update of cv skip locked loop
  select *into job from private.whatsapp_enquiry_followups where conversation_id=c.id and state='pending'and due_at<=now()for update;
  if job.conversation_id is null then continue;end if;select *into cfg from public.whatsapp_booking_settings where property_id=c.property_id;
  if not private.whatsapp_enquiry(c.id)or c.human_handoff or c.status<>'open'or c.last_inbound_at<=now()-interval '24 hours'or not coalesce(cfg.followup_enabled,true)or not coalesce(cfg.enabled,true)or not private.whatsapp_booking_enabled(c.property_id)or private.is_opted_out(c.property_id,c.wa_contact_id)or not private.tenant_is_active(c.tenant_id)
  or exists(select 1 from private.whatsapp_booking_sessions where conversation_id=c.id and step in('awaiting_payment','booked','cancelled'))or exists(select 1 from public.properties where id=c.property_id and archived_at is not null)or exists(select 1 from public.whatsapp_default_setup where property_id=c.property_id and configured_by is not null and not enabled)then
   update private.whatsapp_enquiry_followups set state='cancelled',reason='Enquiry closed, replied, outside reply window or automation unavailable.'where conversation_id=c.id;continue;
  end if;
  body:=replace(coalesce(cfg.followup_body,'Hi! You were enquiring about rooms at {{hotel_name}}. Would you like to continue planning your stay?'),'{{hotel_name}}',(select left(name,180)from public.properties where id=c.property_id));
  mid:=private.queue_journey_reply(c.id,job.source_message,'enquiry_followup',body,private.journey_buttons_payload(body,jsonb_build_array(private.journey_button(c.id,null,'enquiry_start','Continue booking'),private.journey_button(c.id,null,'enquiry_reception','Ask reception'),private.journey_button(c.id,null,'enquiry_cancel','No thanks'))),null);
  update private.whatsapp_enquiry_followups set state=case when mid is null then'cancelled'else'queued'end,message_id=mid,reason=case when mid is null then'Guest messaging or sender is off.'end where conversation_id=c.id;if mid is not null then n:=n+1;end if;
 end loop;return n;
end $$;
revoke all on function private.track_enquiry_followup()from public,anon,authenticated,service_role;
revoke all on function public.dispatch_whatsapp_enquiry_followups(integer)from public,anon,authenticated;grant execute on function public.dispatch_whatsapp_enquiry_followups(integer)to service_role;
-- Reject a queued reminder if the guest replies or books before it is actually sent.
alter function private.inbox_delivery_error(uuid)rename to inbox_delivery_error_before_followups;
create function private.inbox_delivery_error(p_message uuid)returns text language plpgsql stable security definer set search_path=''as $$
declare m public.messages;c public.conversations;begin
 select *into m from public.messages where id=p_message;select *into c from public.conversations where id=m.conversation_id;
 if m.journey_purpose='enquiry_followup'and(not exists(select 1 from private.whatsapp_enquiry_followups f where f.conversation_id=c.id and f.message_id=m.id and f.state='queued')or not private.whatsapp_enquiry(c.id)or not private.whatsapp_booking_enabled(c.property_id)or not coalesce((select followup_enabled from public.whatsapp_booking_settings where property_id=c.property_id),true)or exists(select 1 from private.whatsapp_booking_sessions where conversation_id=c.id and step in('awaiting_payment','booked','cancelled')))then return 'Guest replied or enquiry follow-up is no longer enabled.';end if;
 return private.inbox_delivery_error_before_followups(p_message);
end $$;
revoke all on function private.inbox_delivery_error_before_followups(uuid),private.inbox_delivery_error(uuid)from public,anon,authenticated,service_role;

-- The public catalog is read-only; its revoked implementation helper stays inaccessible.
alter function public.whatsapp_automation_catalog()security definer;
