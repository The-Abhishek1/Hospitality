begin;
create extension if not exists pgtap with schema extensions;
set local search_path=public,extensions;
select no_plan();
select public.configure_invoice_pdf_delivery(true);
insert into auth.users(id,email)values('e1000000-0000-0000-0000-000000000001','automation-owner@test.invalid'),('e1000000-0000-0000-0000-000000000002','automation-other@test.invalid');
insert into public.tenants(id,name,slug)values('e2000000-0000-0000-0000-000000000001','Automation A','automation-a'),('e2000000-0000-0000-0000-000000000002','Automation B','automation-b');
insert into public.properties(id,tenant_id,name,property_type)values('e3000000-0000-0000-0000-000000000001','e2000000-0000-0000-0000-000000000001','Hotel A','hotel'),('e3000000-0000-0000-0000-000000000002','e2000000-0000-0000-0000-000000000002','Hotel B','hotel');
insert into public.tenant_memberships(tenant_id,user_id,role)values('e2000000-0000-0000-0000-000000000001','e1000000-0000-0000-0000-000000000001','owner'),('e2000000-0000-0000-0000-000000000002','e1000000-0000-0000-0000-000000000002','owner');
insert into public.guests(id,tenant_id,full_name,phone)values('e4000000-0000-0000-0000-000000000001','e2000000-0000-0000-0000-000000000001','Asha','+919111111111');
insert into public.whatsapp_connections(id,tenant_id,property_id,phone_number_id,waba_id,display_phone,credentials_ref)values('e6000000-0000-0000-0000-000000000001','e2000000-0000-0000-0000-000000000001','e3000000-0000-0000-0000-000000000001','12345678001','12345678002','+919999999999','automation-test');
\set pid e3000000-0000-0000-0000-000000000001
\set tenant e2000000-0000-0000-0000-000000000001
\set guest e4000000-0000-0000-0000-000000000001
\set rid e5000000-0000-0000-0000-000000000001
\set owner e1000000-0000-0000-0000-000000000001
\set connection 11400000-0000-4000-8000-000000000001
\set other_connection 11400000-0000-4000-8000-000000000002
\set request 11400000-0000-4000-8000-000000000003
set local role service_role;
select throws_ok(format('select public.payment_connection_commit(%L,%L,%L,''rzp_test_…1234'',''v1.fixture'',false)',:'pid',:'owner',:'connection'),'22023',null,'Test Mode requires a dedicated test hotel declaration');
select throws_ok(format('select public.payment_connection_commit(%L,%L,%L,''rzp_test_…1234'',''v1.fixture'',true)',:'pid','e1000000-0000-0000-0000-000000000002',:'connection'),'42501',null,'another hotel owner cannot connect this hotel');
select public.payment_connection_commit(:'pid',:'owner',:'connection','rzp_test_…1234','v1.fixture',true);
select public.payment_connection_commit('e3000000-0000-0000-0000-000000000002','e1000000-0000-0000-0000-000000000002',:'other_connection','rzp_test_…5678','v1.otherfixture',true);
reset role;
insert into public.accommodation_types(id,tenant_id,property_id,name,max_occupancy,base_rate)values('11400000-0000-4000-8000-000000000010',:'tenant',:'pid','Payment Deluxe',2,500);
insert into public.accommodation_units(id,tenant_id,property_id,type_id,name,housekeeping_status)values('11400000-0000-4000-8000-000000000011',:'tenant',:'pid','11400000-0000-4000-8000-000000000010','PAY101','clean');
insert into public.reservations(id,tenant_id,property_id,guest_id,status,check_in,check_out,total_amount,currency)values(:'rid',:'tenant',:'pid',:'guest','checked_in',current_date,current_date+2,1000,'INR');
insert into public.unit_holds(tenant_id,property_id,unit_id,reservation_id,during,kind)values(:'tenant',:'pid','11400000-0000-4000-8000-000000000011',:'rid',daterange(current_date,current_date+2,'[)'),'reservation');
set local role service_role;
select public.ingest_whatsapp_inbound('12345678001','payment-hi','919111111111','Asha','payment-hi','text','Hi','{}')as cid\gset
reset role;set local role authenticated;
select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select throws_ok(format('select public.payment_credential(%L)',:'connection'),'42501',null,'browser cannot read payment credentials');
select throws_ok(format('select public.payment_connection_commit(%L,%L,%L,''rzp_test_…1234'',''v1.fake'',true)',:'pid',:'owner',gen_random_uuid()),'42501',null,'browser cannot forge verified merchant credentials');
select public.payment_connection_action(:'pid',:'connection',1,'enable');
select throws_ok(format('select public.payment_connection_action(%L,%L,1,''pause'')',:'pid',:'connection'),'40001',null,'connection changes are version checked');
select public.save_whatsapp_journey(:'pid',0,true,1,false,'photo');
select public.authorize_whatsapp_stay_updates(:'pid',:'rid',0,'granted','Guest agreed to stay updates and their WhatsApp number was verified.',true);

reset role;set local role service_role;
select public.sync_whatsapp_provider_templates('e6000000-0000-0000-0000-000000000001','12345678002','[{"provider_id":"153001","name":"invoice_ready_153","language":"en_US","category":"utility","provider_status":"APPROVED","body":"Invoice {{invoice_number}} for {{amount}}: {{portal_url}}","parameter_names":["invoice_number","amount","portal_url"],"supported":true,"service_supported":true,"definition":{"components":[{"type":"BODY"}]}}]');
reset role;
select id as template from public.message_templates where property_id=:'pid'and name='invoice_ready_153' \gset
set local role authenticated;select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select public.save_whatsapp_automation_rule(:'pid','invoice_issued',0,true,:'template','["invoice_number","amount","portal_url"]',0);
-- An ordinary advance is not final settlement and cannot create an invoice.
select public.billing_action(:'pid',:'rid',gen_random_uuid(),'payment','{"amount":"200","method":"cash","allow_credit":true}');
set constraints settle_after_payment immediate;set constraints settle_after_payment deferred;
select is((select count(*)::integer from public.invoices where property_id=:'pid'),0,'ordinary deposit never finalizes an in-house bill');
select throws_ok(format('select public.billing_begin_settlement(%L,%L,0)',:'pid',:'rid'),'40001',null,'review rejects a stale posted balance');
select public.billing_begin_settlement(:'pid',:'rid',-200);
select is((public.billing_detail(:'pid',:'rid')->'settlement'->>'requested_at')is not null,true,'review records final-settlement intent');
select is((public.billing_detail(:'pid',:'rid')->'summary'->>'balance')::numeric,800::numeric,'review posts all booked nights before collecting the final balance');
select public.billing_action(:'pid',:'rid',gen_random_uuid(),'payment','{"amount":"800","method":"cash","expected_balance":"800"}');
set constraints settle_after_payment immediate;set constraints settle_after_payment deferred;
select id as invoice from public.invoices where property_id=:'pid' \gset
select is((select count(*)::integer from public.invoices where property_id=:'pid'),1,'settled final bill automatically issues one invoice');
select is((select status from public.folios where reservation_id=:'rid'),'closed','automatic invoice locks the final folio');
select is((select status from public.reservations where id=:'rid'),'checked_in','invoice does not silently check the guest out');
select is(public.finalize_invoice((select id from public.folios where reservation_id=:'rid')),:'invoice'::uuid,'manual invoice retry returns the existing invoice');
reset role;
savepoint delivery_rollout;
select public.configure_invoice_pdf_delivery(false);
select is(public.dispatch_whatsapp_automations(50,'https://hotel.test'),1,'deployment guard preserves the existing approved invoice delivery');
select is((select type from public.messages where automation_event_id=(select id from public.whatsapp_automation_events where source_id=:'invoice'and event_key='invoice_issued')),'template','PDF stays off until the application and worker are ready');
rollback to delivery_rollout;
savepoint outside_window;
update public.conversations set last_inbound_at=now()-interval '25 hours'where id=:'cid';
select is(public.dispatch_whatsapp_automations(50,'https://hotel.test'),1,'outside the reply window the invoice still queues through its approved template');
select is((select type from public.messages where automation_event_id=(select id from public.whatsapp_automation_events where source_id=:'invoice'and event_key='invoice_issued')),'template','outside-window delivery uses a template instead of a free-form PDF');
rollback to outside_window;
select is(public.dispatch_whatsapp_automations(50,'https://hotel.test'),1,'invoice event automatically queues after settlement');
select message_id as document from public.whatsapp_automation_events where event_key='invoice_issued'and source_id=:'invoice' \gset
select is((select type from public.messages where id=:'document'),'document','invoice is a PDF attachment even with a ready text template');
select is(private.inbox_delivery_error(:'document'),null::text,'invoice attachment passes actual outbound delivery checks');
select ok(not exists(select 1 from public.claim_outbound_messages_v5(10,false,false)where message_id=:'document'),'automation-disabled consumer cannot send the invoice PDF');
select substring(outbound_payload#>>'{document,link}'from '/s/([a-f0-9]{64})/')as token from public.messages where id=:'document' \gset
set local role anon;
select is(public.portal_invoice_document(:'token',:'invoice')->>'number',(select 'INV-'||to_char(now()at time zone'Asia/Kolkata','YYYY')||'-000001'),'dedicated capability opens the exact issued invoice');
select throws_ok(format('select public.portal_invoice_document(%L,%L)',repeat('a',64),:'invoice'),'28000',null,'unrelated or fabricated capability cannot read an invoice');
select throws_ok(format('select public.portal_invoice_document(%L,%L)',:'token',gen_random_uuid()),'28000',null,'valid capability cannot read another invoice');
select throws_ok(format('select public.portal_get_stay(%L)',:'token'),'28000',null,'invoice capability cannot open private stay or document tasks');
reset role;
select is(public.dispatch_whatsapp_automations(50,'https://hotel.test'),0,'repeated worker dispatch cannot duplicate the invoice');
set local role authenticated;select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select throws_ok(format('select public.retry_invoice_delivery(%L,%L)',:'pid',:'invoice'),'22023',null,'queued invoice cannot be resent as a new delivery');
reset role;
update public.messages set status='failed',error='Test known rejection'where id=:'document';
set local role authenticated;select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select lives_ok(format('select public.retry_invoice_delivery(%L,%L)',:'pid',:'invoice'),'known rejection can retry the same invoice message');
reset role;
update public.messages set status='failed',delivery_uncertain=true where id=:'document';
set local role authenticated;
select throws_ok(format('select public.retry_invoice_delivery(%L,%L)',:'pid',:'invoice'),'22023',null,'uncertain provider outcome cannot be duplicated');
select set_config('request.jwt.claims',json_build_object('sub','e1000000-0000-0000-0000-000000000002','role','authenticated')::text,true);
select throws_ok(format('select public.billing_begin_settlement(%L,%L,0)',:'pid',:'rid'),'42501',null,'another hotel cannot start settlement');
reset role;select *from finish();rollback;
