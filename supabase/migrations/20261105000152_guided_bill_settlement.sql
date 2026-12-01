-- Final settlement is explicit. Deposits never silently finalize an in-house bill.
alter table public.folios add column settlement_requested_at timestamptz,add column settlement_by uuid references public.profiles(id)on delete set null,add column settlement_error text;
CREATE OR REPLACE FUNCTION private.finalize_invoice_core(p_folio uuid,p_actor uuid)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare f public.folios;r public.reservations;p public.properties;id uuid;seq int;total numeric;snap jsonb;
begin
 select * into f from public.folios where public.folios.id=p_folio;
 if not found then raise exception 'Folio unavailable.'using errcode='22023';end if;
 f:=private.billing_lock(f.reservation_id);select public.invoices.id into id from public.invoices where folio_id=f.id;
 if id is not null then return id;end if;
 if f.status<>'open' then raise exception 'This folio is closed.' using errcode='22023';end if;
 select * into r from public.reservations where public.reservations.id=f.reservation_id;
 if r.status not in ('checked_in','checked_out') then raise exception 'Only an in-house or checked-out stay can be invoiced.' using errcode='22023';end if;
 if exists(select 1 from public.orders where reservation_id=r.id and status in ('placed','preparing','ready','serving')) then raise exception 'Resolve or serve pending room orders before invoicing.' using errcode='22023';end if;
 perform private.post_room_nights(r.id,r.check_out-1);
 if private.folio_balance_raw(f.id)<>0 then raise exception 'Settle the folio to zero before issuing an invoice.' using errcode='22023';end if;
 select * into p from public.properties where public.properties.id=f.property_id;
 select coalesce(sum(amount),0) into total from public.folio_items where folio_id=f.id;
 if total<0 then raise exception 'A negative charge total cannot be invoiced.' using errcode='22023';end if;
 snap:=jsonb_build_object('property',jsonb_build_object('name',p.name,'address',p.address,'city',p.city,'country_code',p.country_code,'email',p.contact_email,'phone',p.contact_phone,'timezone',p.timezone),
 'guest',(select jsonb_build_object('name',full_name,'phone',phone,'email',email) from public.guests where public.guests.id=r.guest_id),
 'stay',jsonb_build_object('id',r.id,'check_in',r.check_in,'check_out',r.check_out),
 'items',coalesce((select jsonb_agg(jsonb_build_object('description',description,'kind',kind,'amount',amount,'date',business_date) order by business_date,entry_order) from public.folio_items where folio_id=f.id),'[]'::jsonb),
 'payments',coalesce((select sum(amount) from public.payments where folio_id=f.id),0),'refunds',coalesce((select sum(rf.amount) from public.refunds rf join public.payments py on py.id=rf.payment_id where py.folio_id=f.id),0),'total',total,'currency',f.currency,'issued_at',now());
 insert into public.invoice_counters(property_id,last_number) values(f.property_id,1) on conflict(property_id) do update set last_number=public.invoice_counters.last_number+1 returning last_number into seq;
 insert into public.invoices(tenant_id,property_id,folio_id,number,total,currency,issued_by,snapshot) values(f.tenant_id,f.property_id,f.id,'INV-'||to_char(now() at time zone p.timezone,'YYYY')||'-'||lpad(seq::text,6,'0'),total,f.currency,p_actor,snap) returning public.invoices.id into id;
 update public.folios set status='closed',closed_at=now() where public.folios.id=f.id;return id;
end $function$;


revoke all on function private.finalize_invoice_core(uuid,uuid)from public,anon,authenticated,service_role;
create or replace function public.finalize_invoice(p_folio uuid)returns uuid language plpgsql security definer set search_path=''as $$begin
 if not private.has_permission((select property_id from public.folios where id=p_folio),'billing.manage')then raise exception 'Billing access required.'using errcode='42501';end if;return private.finalize_invoice_core(p_folio,auth.uid());
end $$;
create function private.settlement_open_payment(p_res uuid)returns boolean language sql stable security definer set search_path=''as $$select exists(select 1 from public.hotel_payment_requests j where(j.reservation_id=p_res or exists(select 1 from public.hotel_payment_allocations a where a.request_id=j.id and a.reservation_id=p_res))and j.state in('pending','creating','unknown','ready','cancel_pending'))$$;
create function private.try_finalize_settlement(p_res uuid)returns uuid language plpgsql security definer set search_path=''as $$
declare f public.folios;r public.reservations;v_invoice uuid;begin
 select *into r from public.reservations where id=p_res for update;if r.id is null or r.status not in('checked_in','checked_out')then return null;end if;
 select *into f from public.folios where reservation_id=r.id for update;
 if f.id is null or f.settlement_requested_at is null or f.status<>'open'or private.folio_balance_raw(f.id)<>0 or private.settlement_open_payment(r.id)or exists(select 1 from public.orders where reservation_id=r.id and status not in('served','cancelled'))then return null;end if;
 if exists(select 1 from private.billing_stays(r.property_id)where reservation_id=r.id and unposted_room>0)then return null;end if;
 begin v_invoice:=private.finalize_invoice_core(f.id,f.settlement_by);update public.folios set settlement_error=null where public.folios.id=f.id;return v_invoice;
 exception when others then update public.folios set settlement_error=left(sqlerrm,300)where public.folios.id=f.id;return null;end;
end $$;
create function public.billing_begin_settlement(p_property uuid,p_reservation uuid,p_balance numeric)returns jsonb language plpgsql security definer set search_path=''as $$
declare f public.folios;r public.reservations;v_invoice uuid;begin
 if not private.has_permission(p_property,'billing.manage')then raise exception 'Billing access required.'using errcode='42501';end if;
 select *into r from public.reservations where id=p_reservation and property_id=p_property for update;
 if r.id is null or r.status not in('checked_in','checked_out')then raise exception 'Only in-house or checked-out stays can enter final settlement.'using errcode='22023';end if;
 f:=private.billing_lock(r.id);
 if p_balance is null or private.folio_balance_raw(f.id)<>p_balance then raise exception 'The bill changed. Refresh and review the latest charges.'using errcode='40001';end if;
 if exists(select 1 from public.orders where reservation_id=r.id and status not in('served','cancelled'))then raise exception 'Finish or cancel pending food orders before final settlement.'using errcode='22023';end if;
 perform private.post_room_nights(r.id,r.check_out-1);
 update public.folios set settlement_requested_at=coalesce(settlement_requested_at,now()),settlement_by=coalesce(settlement_by,auth.uid()),settlement_error=null where public.folios.id=f.id;
 v_invoice:=private.try_finalize_settlement(r.id);
 return jsonb_build_object('invoice_id',v_invoice,'balance',private.folio_balance_raw(f.id));
end $$;
revoke all on function public.billing_begin_settlement(uuid,uuid,numeric)from public,anon;grant execute on function public.billing_begin_settlement(uuid,uuid,numeric)to authenticated;
-- Deferred evaluation sees the committed final collection/refund/credit combination,
-- rather than a temporary zero balance in the middle of a multi-step transaction.
create function private.settlement_ledger_changed()returns trigger language plpgsql security definer set search_path=''as $$
declare f uuid;rid uuid;begin
 if tg_table_name='refunds'then select folio_id into f from public.payments where id=new.payment_id;else f:=new.folio_id;end if;
 select reservation_id into rid from public.folios where id=f;if rid is not null then perform private.try_finalize_settlement(rid);end if;return null;
end $$;
create constraint trigger settle_after_payment after insert on public.payments deferrable initially deferred for each row execute function private.settlement_ledger_changed();
create constraint trigger settle_after_refund after insert on public.refunds deferrable initially deferred for each row execute function private.settlement_ledger_changed();
create constraint trigger settle_after_charge after insert on public.folio_items deferrable initially deferred for each row execute function private.settlement_ledger_changed();
create function private.settlement_checkout_requested()returns trigger language plpgsql security definer set search_path=''as $$
declare f uuid;begin
 if new.status='checked_out'and old.status is distinct from new.status then f:=private.ensure_folio(new.id);update public.folios set settlement_requested_at=coalesce(settlement_requested_at,now()),settlement_by=coalesce(settlement_by,auth.uid())where id=f;perform private.try_finalize_settlement(new.id);end if;return new;
end $$;
create trigger settlement_checkout_requested after update of status on public.reservations for each row execute function private.settlement_checkout_requested();
create function private.guard_settlement_intent()returns trigger language plpgsql set search_path=''as $$begin
 if current_user in('anon','authenticated','service_role')and(new.settlement_requested_at is distinct from old.settlement_requested_at or new.settlement_by is distinct from old.settlement_by)then raise exception 'Use the reviewed settlement workflow.'using errcode='42501';end if;return new;
end $$;
create trigger guard_settlement_intent before update on public.folios for each row execute function private.guard_settlement_intent();
-- A checkout payment request is itself an explicit final-bill instruction.
do $$declare d text;begin
 d:=pg_get_functiondef('private.request_online_payment(uuid,uuid,uuid,uuid)'::regprocedure);
 d:=replace(d,' perform private.invoke_payment_cloud_worker();return job.id;',$replace$ update public.folios set settlement_requested_at=coalesce(settlement_requested_at,now()),settlement_by=coalesce(settlement_by,auth.uid())where id=job.folio_id;
 perform private.invoke_payment_cloud_worker();return job.id;$replace$);execute d;
 d:=pg_get_functiondef('public.billing_detail(uuid,uuid,integer)'::regprocedure);
 d:=replace(d,$find$'can_manage',private.has_permission$find$,$replace$'settlement',jsonb_build_object('requested_at',f.settlement_requested_at,'error',f.settlement_error,'payment_pending',private.settlement_open_payment(r.id)),
 'can_manage',private.has_permission$replace$);execute d;
end $$;
revoke all on function private.settlement_open_payment(uuid),private.try_finalize_settlement(uuid),private.settlement_ledger_changed(),private.settlement_checkout_requested(),private.guard_settlement_intent()from public,anon,authenticated,service_role;

-- A verified gateway refund after invoicing needs the same immutable credit-note
-- accounting as a manual refund. The provider refund remains the money record.
create function private.gateway_refund_credit_note()returns trigger language plpgsql security definer set search_path=''as $$
declare pay public.payments;f public.folios;inv public.invoices;seq integer;tz text;credited numeric;begin
 if new.provider_refund_id is null then return new;end if;
 select *into pay from public.payments where id=new.payment_id;
 if pay.folio_id is null then return new;end if;
 f:=private.billing_lock((select reservation_id from public.folios where id=pay.folio_id));
 if f.status<>'closed'then return new;end if;
 select *into inv from public.invoices where folio_id=f.id;
 select coalesce(sum(amount),0)into credited from public.credit_notes where invoice_id=inv.id;
 if inv.id is null or new.amount>inv.total-credited then raise exception 'Verified refund exceeds the remaining uncredited invoice amount; review the gateway reconciliation.'using errcode='22023';end if;
 if exists(select 1 from public.credit_notes where refund_id=new.id)then return new;end if;
 select timezone into tz from public.properties where id=pay.property_id;
 insert into public.credit_note_counters(property_id,last_number)values(pay.property_id,1)on conflict(property_id)do update set last_number=credit_note_counters.last_number+1 returning last_number into seq;
 insert into public.credit_notes(tenant_id,property_id,folio_id,invoice_id,refund_id,number,amount,currency,reason,snapshot,issued_by)
 values(pay.tenant_id,pay.property_id,f.id,inv.id,new.id,'CN-'||to_char(now()at time zone tz,'YYYY')||'-'||lpad(seq::text,6,'0'),new.amount,inv.currency,new.reason,jsonb_build_object('invoice_number',inv.number,'invoice_snapshot',inv.snapshot,'amount',new.amount,'reason',new.reason),null);
 return new;
end $$;
create trigger gateway_refund_credit_note after insert on public.refunds for each row execute function private.gateway_refund_credit_note();
revoke all on function private.gateway_refund_credit_note()from public,anon,authenticated,service_role;
create function private.settlement_payment_reconciled()returns trigger language plpgsql security definer set search_path=''as $$begin
 if new.purpose='checkout'and new.state in('paid','cancelled','expired')then perform private.try_finalize_settlement(new.reservation_id);end if;return null;
end $$;
create constraint trigger settlement_payment_reconciled after update on public.hotel_payment_requests deferrable initially deferred for each row execute function private.settlement_payment_reconciled();
revoke all on function private.settlement_payment_reconciled()from public,anon,authenticated,service_role;
