begin;
create extension if not exists pgtap with schema extensions;
set local search_path=public,extensions;
select no_plan();
insert into auth.users(id,email)values('f1000000-0000-0000-0000-000000000001','enquiry-owner@test.invalid'),('f1000000-0000-0000-0000-000000000002','enquiry-other@test.invalid');
insert into public.tenants(id,name,slug)values('f2000000-0000-0000-0000-000000000001','Enquiry A','group-enquiry-a'),('f2000000-0000-0000-0000-000000000002','Enquiry B','group-enquiry-b');
insert into public.properties(id,tenant_id,name,property_type)values('f3000000-0000-0000-0000-000000000001','f2000000-0000-0000-0000-000000000001','Enquiry Resort','resort'),('f3000000-0000-0000-0000-000000000002','f2000000-0000-0000-0000-000000000002','Other Hotel','hotel');
insert into public.tenant_memberships(tenant_id,user_id,role)values('f2000000-0000-0000-0000-000000000001','f1000000-0000-0000-0000-000000000001','owner'),('f2000000-0000-0000-0000-000000000002','f1000000-0000-0000-0000-000000000002','owner');
insert into public.whatsapp_connections(id,tenant_id,property_id,phone_number_id,waba_id,credentials_ref)values('f6000000-0000-0000-0000-000000000001','f2000000-0000-0000-0000-000000000001','f3000000-0000-0000-0000-000000000001','135001','135002','test-enquiries');
insert into public.accommodation_types(id,tenant_id,property_id,name,base_rate,max_occupancy)values('f7000000-0000-0000-0000-000000000001','f2000000-0000-0000-0000-000000000001','f3000000-0000-0000-0000-000000000001','Deluxe',2500,3);
insert into public.accommodation_units(id,tenant_id,property_id,type_id,name)values('f8000000-0000-0000-0000-000000000001','f2000000-0000-0000-0000-000000000001','f3000000-0000-0000-0000-000000000001','f7000000-0000-0000-0000-000000000001','D101');
\set pid f3000000-0000-0000-0000-000000000001
\set owner f1000000-0000-0000-0000-000000000001
update public.properties set payment_test_mode=true where id=:'pid';
insert into public.hotel_payment_connections(id,tenant_id,property_id,mode,key_hint,checkout_enabled)values('a1410000-0000-0000-0000-000000000001','f2000000-0000-0000-0000-000000000001',:'pid','test','rzp_test_fixture',true);
insert into private.hotel_payment_credentials values('a1410000-0000-0000-0000-000000000001','v1.fixture');
insert into private.payment_worker_configuration(id,origin,secret_id,enabled)values(true,'https://invalid.example',gen_random_uuid(),true)on conflict(id)do update set enabled=true;
select ((now()at time zone 'Asia/Kolkata')::date+1)::text as arrival,((now()at time zone 'Asia/Kolkata')::date+3)::text as departure \gset
insert into public.room_date_prices(tenant_id,property_id,type_id,night,amount)values('f2000000-0000-0000-0000-000000000001',:'pid','f7000000-0000-0000-0000-000000000001',:'arrival',5500);
set local role service_role;
select public.sync_whatsapp_provider_templates('f6000000-0000-0000-0000-000000000001','135002','[{"provider_id":"1350001","name":"enquiry_booking_welcome","language":"en_US","category":"utility","provider_status":"APPROVED","body":"Hello {{guest_name}}, welcome to {{hotel_name}}. Upload documents at {{portal_url}}. Reply Hi for help.","parameter_names":["guest_name","hotel_name","portal_url"],"supported":true,"service_supported":true,"definition":{"components":[{"type":"BODY"}]}}]');
reset role;
set local role authenticated;
select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select public.save_whatsapp_journey(:'pid',0,true,1,true,'photo');
select id as tid from public.message_templates where property_id=:'pid'and name='enquiry_booking_welcome' \gset
select public.save_whatsapp_automation_rule(:'pid','booking_confirmed',0,true,:'tid','["guest_name","hotel_name","portal_url"]',0);
select is((public.whatsapp_booking_workspace(:'pid')->>'enabled')::boolean,true,'WhatsApp booking defaults on alongside the guest journey');
select throws_ok($$select public.save_whatsapp_booking_settings('f3000000-0000-0000-0000-000000000002',0,false)$$,'42501',null,'hotel owners cannot change another hotel’s booking settings');
reset role;
create function pg_temp.incoming(p_phone text,p_body text)returns uuid language plpgsql as $$declare cid uuid;key text:=gen_random_uuid()::text;begin
 cid:=public.ingest_whatsapp_inbound('135001',key,p_phone,'New Customer',key,case when p_body like 'journey:%'then'interactive'else'text'end,p_body,case when p_body like 'journey:%'then jsonb_build_object('interactive',jsonb_build_object('button_reply',jsonb_build_object('id',p_body,'title','Choose')))else'{}'::jsonb end,now());
 perform public.dispatch_whatsapp_guest_replies(50,'https://hotel.test');return cid;
end $$;
create function pg_temp.pick(p_cid uuid,p_action text)returns text language sql as $$select 'journey:'||id from private.whatsapp_journey_actions where conversation_id=p_cid and action=p_action and consumed_at is null order by created_at desc,id desc limit 1$$;

update public.property_settings set check_in_time='13:00',check_out_time='11:30'where property_id=:'pid';
insert into public.accommodation_types(id,tenant_id,property_id,name,base_rate,max_occupancy)values('f7000000-0000-0000-0000-000000000002','f2000000-0000-0000-0000-000000000001',:'pid','Family',4500.01,5);
insert into public.accommodation_units(tenant_id,property_id,type_id,name)select 'f2000000-0000-0000-0000-000000000001',:'pid','f7000000-0000-0000-0000-000000000001','D'||n from generate_series(102,104)n;
insert into public.accommodation_units(tenant_id,property_id,type_id,name)select 'f2000000-0000-0000-0000-000000000001',:'pid','f7000000-0000-0000-0000-000000000002','F'||n from generate_series(201,203)n;
create function pg_temp.pick_room(p_cid uuid,p_type uuid)returns text language sql as $$select 'journey:'||a.id from private.whatsapp_journey_actions a join private.whatsapp_booking_sessions s on s.conversation_id=a.conversation_id where a.conversation_id=p_cid and a.action='enquiry_room'and a.details->>'type'=p_type::text and a.details->>'revision'=s.version::text and a.consumed_at is null order by a.created_at desc limit 1$$;
create function pg_temp.group_quote(p_phone text,p_offset integer)returns uuid language plpgsql as $$declare c uuid;d date:=(now()at time zone'Asia/Kolkata')::date+p_offset;begin
 c:=pg_temp.incoming(p_phone,'BOOK');perform pg_temp.incoming(p_phone,to_char(d,'DD-MM-YYYY')||' to '||to_char(d+2,'DD-MM-YYYY'));perform pg_temp.incoming(p_phone,'11 members');perform pg_temp.incoming(p_phone,'3 rooms');perform pg_temp.incoming(p_phone,'Group Contact');
 perform pg_temp.incoming(p_phone,pg_temp.pick_room(c,'f7000000-0000-0000-0000-000000000001'));perform pg_temp.incoming(p_phone,'2');
 perform pg_temp.incoming(p_phone,pg_temp.pick_room(c,'f7000000-0000-0000-0000-000000000002'));perform pg_temp.incoming(p_phone,'1');return c;
end $$;
create function pg_temp.snapshot(p_request uuid,p_tag text,p_status text default'paid',p_refunds jsonb default'[]')returns jsonb language sql as $$select jsonb_build_object('link',jsonb_build_object('id','plink_'||p_tag,'reference_id',replace(j.id::text,'-',''),'amount',j.amount,'currency','INR','status',p_status,'order_id','order_'||p_tag,'short_url','https://rzp.io/'||p_tag,'notes',jsonb_build_object('property_id',j.property_id,'reservation_id',j.reservation_id)),'payment',jsonb_build_object('id','pay_'||p_tag,'status','captured','captured',true,'amount',j.amount,'currency','INR','order_id','order_'||p_tag,'method','upi'),'refunds',p_refunds)from public.hotel_payment_requests j where j.id=p_request$$;

-- A greeting alone must not schedule a sales follow-up.
select pg_temp.incoming('919000001511','Hi')as greeting \gset
select ok(not exists(select 1 from private.whatsapp_enquiry_followups where conversation_id=:'greeting'),'Hi alone does not schedule a reminder');
select pg_temp.incoming('919000001512','BOOK')as cid \gset
select ok(exists(select 1 from private.whatsapp_enquiry_followups where conversation_id=:'cid'and state='pending'),'room enquiry schedules one follow-up');
update private.whatsapp_enquiry_followups set due_at=now()-interval '1 second'where conversation_id=:'cid';
select is(public.dispatch_whatsapp_enquiry_followups(25),1,'quiet enquiry receives one reminder');
select message_id as reminder from private.whatsapp_enquiry_followups where conversation_id=:'cid' \gset
select is(private.inbox_delivery_error(:'reminder'),null::text,'reminder passes delivery validation');
select is(public.dispatch_whatsapp_enquiry_followups(25),0,'scheduled repeats cannot duplicate the reminder');
select pg_temp.incoming('919000001512',to_char((now()at time zone'Asia/Kolkata')::date+1,'DD-MM-YYYY')||' to '||to_char((now()at time zone'Asia/Kolkata')::date+3,'DD-MM-YYYY'));
select ok(private.inbox_delivery_error(:'reminder')is not null,'reply arriving before send invalidates queued reminder');
select is((select state from private.whatsapp_enquiry_followups where conversation_id=:'cid'),'cancelled','same enquiry cannot repeatedly remind after a reply');
select pg_temp.incoming('919000001513','BOOK')as paused \gset
update public.conversations set human_handoff=true where id=:'paused';update private.whatsapp_enquiry_followups set due_at=now()-interval '1 second'where conversation_id=:'paused';
select is(public.dispatch_whatsapp_enquiry_followups(25),0,'reception handoff cancels reminder');
select pg_temp.incoming('919000001514','BOOK')as old_cid \gset
update public.conversations set last_inbound_at=now()-interval '25 hours'where id=:'old_cid';update private.whatsapp_enquiry_followups set due_at=now()-interval '1 second'where conversation_id=:'old_cid';
select is(public.dispatch_whatsapp_enquiry_followups(25),0,'no freeform follow-up outside the reply window');
set local role authenticated;select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select public.save_whatsapp_booking_followup(:'pid',0,false,45,'Hello from {{hotel_name}}. Continue your room enquiry?');
select is((public.whatsapp_booking_workspace(:'pid')->>'followup_enabled')::boolean,false,'owner can turn reminders off');
select throws_ok(format('select public.save_whatsapp_booking_followup(%L,1,true,1,%L)',:'pid','Hello from {{hotel_name}}'),'22023',null,'unsafe reminder frequency rejected');
reset role;
-- Missed arrivals remain visible independent of displayed calendar dates.
insert into public.guests(tenant_id,full_name)values('f2000000-0000-0000-0000-000000000001','Past Guest')returning id as guest \gset
insert into public.reservations(tenant_id,property_id,guest_id,status,check_in,check_out,total_amount,currency)values('f2000000-0000-0000-0000-000000000001',:'pid',:'guest','confirmed',current_date-30,current_date-28,1000,'INR'),('f2000000-0000-0000-0000-000000000001',:'pid',:'guest','confirmed',current_date,current_date+2,1000,'INR');
set local role authenticated;select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select is((public.reservation_missed_arrivals(:'pid')->>'total')::integer,1,'missed arrivals include old stays outside the calendar, exclude arrivals due today');
select set_config('request.jwt.claims',json_build_object('sub','f1000000-0000-0000-0000-000000000002','role','authenticated')::text,true);
select throws_ok(format('select public.reservation_missed_arrivals(%L)',:'pid'),'42501',null,'missed arrivals cannot leak another hotel');
reset role;select *from finish();rollback;
