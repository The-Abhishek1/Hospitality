-- Enable only after the PDF endpoints and document-capable worker are deployed.
create table private.invoice_delivery_rollout(id boolean primary key default true check(id),pdf_enabled boolean not null default false);
insert into private.invoice_delivery_rollout(id)values(true);
revoke all on private.invoice_delivery_rollout from public,anon,authenticated,service_role;
create function public.configure_invoice_pdf_delivery(p_enabled boolean)returns void language sql security definer set search_path=''as $$update private.invoice_delivery_rollout set pdf_enabled=p_enabled where id$$;
revoke all on function public.configure_invoice_pdf_delivery(boolean)from public,anon,authenticated;grant execute on function public.configure_invoice_pdf_delivery(boolean)to service_role;

-- Read-only invoice capabilities expose one issued snapshot, never a guest's other tasks.
create table private.invoice_document_tokens(invoice_id uuid primary key references public.invoices(id)on delete cascade,property_id uuid not null references public.properties(id)on delete cascade,token_hash text not null unique,expires_at timestamptz not null);
revoke all on private.invoice_document_tokens from public,anon,authenticated,service_role;
create function public.portal_invoice_document(p_token text,p_invoice uuid)returns jsonb language plpgsql security definer set search_path=''as $$
declare inv public.invoices;r public.reservations;begin
 if p_token is null or p_token!~'^[a-f0-9]{64}$'then raise exception 'Invoice link unavailable.'using errcode='28000';end if;
 select *into inv from public.invoices where id=p_invoice;
 if inv.id is null or inv.snapshot is null or not private.tenant_is_active(inv.tenant_id)or exists(select 1 from public.properties where id=inv.property_id and archived_at is not null)then raise exception 'Invoice link unavailable.'using errcode='28000';end if;
 if not exists(select 1 from private.invoice_document_tokens where invoice_id=inv.id and property_id=inv.property_id and token_hash=encode(sha256(convert_to(p_token,'utf8')),'hex')and expires_at>now())then
  r:=private.portal_reservation(p_token);
  if r.property_id<>inv.property_id or not exists(select 1 from public.folios where id=inv.folio_id and reservation_id=r.id)then raise exception 'Invoice link unavailable.'using errcode='28000';end if;
 end if;
 return jsonb_build_object('id',inv.id,'number',inv.number,'issued_at',inv.issued_at,'snapshot',inv.snapshot);
end $$;
revoke all on function public.portal_invoice_document(text,uuid)from public;grant execute on function public.portal_invoice_document(text,uuid)to anon,authenticated;

-- Within the reply window the invoice itself is attached, even if a text template is ready.
do $$declare d text;begin
 d:=pg_get_functiondef('private.whatsapp_native_event_error(uuid)'::regprocedure);
 d:=replace(d,$find$if e.event_key not in('booking_confirmed'$find$,$find$if e.event_key not in('invoice_issued','booking_confirmed'$find$);
 d:=replace(d,$find$e.event_key not in('booking_payment_expired','booking_payment_failed')$find$,$find$e.event_key not in('invoice_issued','booking_payment_expired','booking_payment_failed')$find$);execute d;
 d:=pg_get_functiondef('public.dispatch_whatsapp_automations(integer,text)'::regprocedure);
 d:=replace(d,'declare e public.whatsapp_automation_events;','declare invoice_url text;token text;pdf jsonb;e public.whatsapp_automation_events;');
 d:=replace(d,'if e.rule_id is not null and private.whatsapp_automation_error(e.id)is null then continue;end if;',$find$if(e.event_key<>'invoice_issued'or not(select pdf_enabled from private.invoice_delivery_rollout where id))and e.rule_id is not null and private.whatsapp_automation_error(e.id)is null then continue;end if;$find$);
 d:=replace(d,'body:=private.whatsapp_native_event_body(e.id,p_portal_origin);if body is null then continue;end if;',$replacement$
  pdf:=null;
  if e.event_key='invoice_issued'then
   if not(select pdf_enabled from private.invoice_delivery_rollout where id)then continue;end if;
   if not private.whatsapp_public_link(p_portal_origin)or p_portal_origin~'[?#]'or not exists(select 1 from public.invoices i join public.folios f on f.id=i.folio_id where i.id=e.source_id and i.property_id=e.property_id and f.reservation_id=e.reservation_id and i.snapshot is not null)then continue;end if;
   token:=encode(extensions.gen_random_bytes(32),'hex');
   insert into private.invoice_document_tokens(invoice_id,property_id,token_hash,expires_at)values(e.source_id,e.property_id,encode(sha256(convert_to(token,'utf8')),'hex'),now()+interval '7 days')on conflict(invoice_id)do update set token_hash=excluded.token_hash,expires_at=excluded.expires_at;
   invoice_url:=rtrim(p_portal_origin,'/')||'/s/'||token||'/invoice/'||e.source_id;
   body:=(e.payload->>'hotel_name')||' issued invoice '||(e.payload->>'invoice_number')||' for '||(e.payload->>'amount')||' '||(e.payload->>'currency')||'. Your final bill is settled. Invoice and download: '||invoice_url;
   pdf:=jsonb_build_object('type','document','document',jsonb_build_object('link',invoice_url||'/pdf','filename',regexp_replace(e.payload->>'invoice_number','[^a-zA-Z0-9_-]','_','g')||'.pdf','caption',left(body,1024)));
  else body:=private.whatsapp_native_event_body(e.id,p_portal_origin);end if;
  if body is null then continue;end if;$replacement$);
 d:=replace(d,$find$'milestone:'||e.id::text,body,null,null$find$,$find$'milestone:'||e.id::text,body,pdf,null$find$);execute d;
 -- Outside the reply window, existing approved invoice templates remain usable.
 d:=pg_get_functiondef('public.portal_workspace(text,jsonb)'::regprocedure);
 d:=replace(d,$find$'invoice',(select jsonb_build_object('number',number$find$, $find$'invoice',(select jsonb_build_object('id',id,'number',number$find$);execute d;
 d:=pg_get_functiondef('public.billing_detail(uuid,uuid,integer)'::regprocedure);
 d:=replace(d,$find$'id',r.id,'status',r.status$find$, $find$'id',r.id,'version',r.version,'status',r.status$find$);
 d:=replace(d,'select p.id,p.amount,p.method,','select p.id,p.online_request_id,p.provider_payment_id,p.amount,p.method,');
 d:=replace(d,$find$'can_manage',private.has_permission$find$,$replace$'can_checkout',private.has_permission(p_property,'frontdesk.manage'),
 'invoice_delivery',(select jsonb_build_object('invoice_id',i.id,'state',coalesce(e.state,'not_queued'),'reason',coalesce(m.error,e.reason,case when e.id is null then 'Enable invoice messages in WhatsApp setup and verify the guest contact.'end),'message_status',m.status,'format',case when m.type='document'then 'PDF attachment'when m.type='template'then 'Approved invoice template'end,'message_id',m.id,'can_retry',m.status='failed'and not m.delivery_uncertain and m.wa_message_id is null)from public.invoices i left join public.whatsapp_automation_events e on e.source_id=i.id and e.event_key='invoice_issued'left join public.messages m on m.id=e.message_id where i.folio_id=f.id order by e.created_at desc limit 1),
 'can_manage',private.has_permission$replace$);execute d;
end $$;

-- Explicit retries reuse the failed event/message. Accepted or uncertain sends cannot be duplicated.
create function public.retry_invoice_delivery(p_property uuid,p_invoice uuid)returns void language plpgsql security definer set search_path=''as $$
declare inv public.invoices;e public.whatsapp_automation_events;m public.messages;r public.reservations;begin
 if not private.has_permission(p_property,'billing.manage')then raise exception 'Billing access required.'using errcode='42501';end if;
 select *into inv from public.invoices where id=p_invoice and property_id=p_property;
 if inv.id is null then raise exception 'Invoice unavailable.'using errcode='22023';end if;
 select *into e from public.whatsapp_automation_events where source_id=inv.id and event_key='invoice_issued'for update;
 if e.id is null then
  select rr.*into r from public.folios f join public.reservations rr on rr.id=f.reservation_id where f.id=inv.folio_id;
  perform private.capture_whatsapp_event(p_property,r.id,'invoice_issued','invoices:'||inv.id||':invoice_issued','invoices',inv.id,null,jsonb_build_object('invoice_number',inv.number,'amount',inv.total));
 elsif e.message_id is not null then
  select *into m from public.messages where id=e.message_id for update;
  if m.wa_message_id is not null or m.delivery_uncertain or m.status in('sent','delivered','read','queued','sending')then raise exception 'This invoice is already queued, sent or awaiting delivery verification.'using errcode='22023';end if;
  if m.status='failed'then
   update public.messages set status='queued',error=null,next_attempt_at=now(),locked_at=null where id=m.id;
   update public.whatsapp_automation_events set state='queued',reason=null,next_check_at=now(),expires_at=now()+interval '24 hours'where id=e.id;
   update private.invoice_document_tokens set expires_at=now()+interval '7 days'where invoice_id=inv.id;
  end if;
 else update public.whatsapp_automation_events set state='pending',next_check_at=now(),expires_at=now()+interval '24 hours'where id=e.id;end if;
 perform private.wake_whatsapp_guest_worker();
end $$;
revoke all on function public.retry_invoice_delivery(uuid,uuid)from public,anon;grant execute on function public.retry_invoice_delivery(uuid,uuid)to authenticated;
-- Rich payloads must honor the same automation capability as text/template jobs.
do $$declare d text;begin
 d:=pg_get_functiondef('public.claim_outbound_messages_v5(integer,boolean,boolean)'::regprocedure);
 d:=replace(d,'and m.attempts<5', $replace$and m.attempts<5 and(p_allow_automations or(m.automation_event_id is null and m.journey_purpose is distinct from 'enquiry_followup'))$replace$);execute d;
end $$;
notify pgrst,'reload schema';
