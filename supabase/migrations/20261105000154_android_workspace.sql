-- Native staff clients receive only their own active hotels and effective capabilities.
create function public.mobile_workspace(p_property uuid default null)returns jsonb
language plpgsql stable security invoker set search_path=''as $$
declare p public.properties;selected uuid;hotels jsonb;rights jsonb;membership text;roles jsonb;begin
 if auth.uid()is null then raise exception 'Sign in to your hotel account.'using errcode='42501';end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',h.id,'name',h.name,'timezone',h.timezone,'currency',h.currency)order by h.name,h.id),'[]'::jsonb)into hotels
 from public.properties h where h.archived_at is null and private.has_property_access(h.id)and private.tenant_is_active(h.tenant_id);
 selected:=coalesce(p_property,(hotels->0->>'id')::uuid);
 if selected is null then return jsonb_build_object('user_id',auth.uid(),'properties',hotels,'property',null,'permissions','{}'::jsonb,'roles','[]'::jsonb,'membership','member','name',(select coalesce(nullif(full_name,''),email)from public.profiles where id=auth.uid()));end if;
 if not exists(select 1 from jsonb_array_elements(hotels)h where h->>'id'=selected::text)then raise exception 'This hotel is unavailable or your access has changed.'using errcode='42501';end if;
 select *into p from public.properties where id=selected;
 select role into membership from public.tenant_memberships where tenant_id=p.tenant_id and user_id=auth.uid();
 select coalesce(jsonb_agg(r.key order by r.key),'[]'::jsonb)into roles from public.user_roles u join public.roles r on r.id=u.role_id where u.property_id=p.id and u.user_id=auth.uid();
 select coalesce(jsonb_object_agg(key,private.has_permission(p.id,key)),'{}'::jsonb)into rights from public.permissions;
 return jsonb_build_object('user_id',auth.uid(),'name',(select coalesce(nullif(full_name,''),email)from public.profiles where id=auth.uid()),'properties',hotels,'property',jsonb_build_object('id',p.id,'name',p.name,'timezone',p.timezone,'currency',p.currency),'membership',membership,'roles',roles,'permissions',rights,'day',(now()at time zone p.timezone)::date,'updated_at',now());
end $$;
revoke all on function public.mobile_workspace(uuid)from public,anon;grant execute on function public.mobile_workspace(uuid)to authenticated;

-- Calendar dates are interpreted in hotel time, with explicit permission gates.
-- Counts describe scheduled stays; collections are receipts, not room revenue.
create function public.mobile_summary(p_property uuid,p_from date default null,p_to date default null)returns jsonb
language plpgsql stable security invoker set search_path=''as $$
declare p public.properties;d date;a date;b date;start_at timestamptz;end_at timestamptz;res boolean;money boolean;rooms boolean;result jsonb;begin
 if not private.has_property_access(p_property)then raise exception 'Hotel access required.'using errcode='42501';end if;
 select *into p from public.properties where id=p_property and archived_at is null;
 if p.id is null or not private.tenant_is_active(p.tenant_id)then raise exception 'Hotel unavailable.'using errcode='42501';end if;
 d:=(now()at time zone p.timezone)::date;a:=coalesce(p_from,d);b:=coalesce(p_to,a);
 if b<a or b-a>366 then raise exception 'Choose a date range of up to 367 days.'using errcode='22023';end if;
 start_at:=a::timestamp at time zone p.timezone;end_at:=(b+1)::timestamp at time zone p.timezone;
 res:=private.has_permission(p.id,'reservations.read');money:=private.has_permission(p.id,'finance.read')or private.has_permission(p.id,'billing.manage');rooms:=private.has_permission(p.id,'tasks.read')or private.has_permission(p.id,'inventory.manage');
 select jsonb_build_object('day',d,'from',a,'to',b,'timezone',p.timezone,'currency',p.currency,'updated_at',now(),
 'stays',case when res then jsonb_build_object(
  'scheduled_checkins',(select count(*)from public.reservations where property_id=p.id and check_in between a and b and status not in('cancelled','no_show','pending_payment')),
  'scheduled_checkouts',(select count(*)from public.reservations where property_id=p.id and check_out between a and b and status in('checked_in','checked_out')),
  'checked_in',(select count(*)from public.reservations where property_id=p.id and checked_in_at>=start_at and checked_in_at<end_at),
  'checked_out',(select count(*)from public.reservations where property_id=p.id and checked_out_at>=start_at and checked_out_at<end_at),
  'in_house_now',(select count(*)from public.reservations where property_id=p.id and status='checked_in'),
  'missed_arrivals',(select count(*)from public.reservations where property_id=p.id and status='confirmed'and check_in<d))end,
 'money',case when money then jsonb_build_object(
  'collected',coalesce((select sum(amount)from public.payments where property_id=p.id and created_at>=start_at and created_at<end_at),0),
  'refunded',coalesce((select sum(amount)from public.refunds where property_id=p.id and created_at>=start_at and created_at<end_at),0))end,
 'rooms',case when rooms then jsonb_build_object(
  'clean',(select count(*)from public.accommodation_units where property_id=p.id and active and housekeeping_status='clean'),
  'dirty',(select count(*)from public.accommodation_units where property_id=p.id and active and housekeeping_status='dirty'),
  'cleaning',(select count(*)from public.accommodation_units where property_id=p.id and active and housekeeping_status='in_progress'))end)into result;
 return result;
end $$;
revoke all on function public.mobile_summary(uuid,date,date)from public,anon;grant execute on function public.mobile_summary(uuid,date,date)to authenticated;
notify pgrst,'reload schema';
