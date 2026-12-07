begin;
create extension if not exists pgtap with schema extensions;
set local search_path=public,extensions;
select no_plan();
insert into auth.users(id,email)values('15500000-0000-4000-8000-000000000001','invoice-owner@test.invalid'),('15500000-0000-4000-8000-000000000002','invoice-other@test.invalid');
insert into public.tenants(id,name,slug)values('15500000-0000-4000-8000-000000000010','Invoice Hotel A','invoice-hotel-a'),('15500000-0000-4000-8000-000000000011','Invoice Hotel B','invoice-hotel-b');
insert into public.properties(id,tenant_id,name,property_type)values('15500000-0000-4000-8000-000000000020','15500000-0000-4000-8000-000000000010','Invoice Hotel A','hotel'),('15500000-0000-4000-8000-000000000021','15500000-0000-4000-8000-000000000011','Invoice Hotel B','hotel');
insert into public.tenant_memberships(tenant_id,user_id,role)values('15500000-0000-4000-8000-000000000010','15500000-0000-4000-8000-000000000001','owner'),('15500000-0000-4000-8000-000000000011','15500000-0000-4000-8000-000000000002','owner');
\set pid 15500000-0000-4000-8000-000000000020
\set other 15500000-0000-4000-8000-000000000021
\set owner 15500000-0000-4000-8000-000000000001
\set tid 15500000-0000-4000-8000-000000000010
\set rid 15500000-0000-4000-8000-000000000040
\set asset 15500000-0000-4000-8000-000000000050
insert into public.invoice_assets(id,property_id,kind,name,storage_path)values(:'asset',:'pid','background','A letterhead',:'pid'||'/'||:'asset'||'.pdf'),('15500000-0000-4000-8000-000000000051',:'other','background','Other letterhead',:'other'||'/15500000-0000-4000-8000-000000000051.pdf');
insert into public.guests(id,tenant_id,full_name)values('15500000-0000-4000-8000-000000000030',:'tid','Sample guest');
insert into public.reservations(id,tenant_id,property_id,guest_id,status,check_in,check_out,total_amount,currency)values(:'rid',:'tid',:'pid','15500000-0000-4000-8000-000000000030','checked_in',current_date,current_date+1,1000,'INR');
set local role authenticated;
select set_config('request.jwt.claims',json_build_object('sub',:'owner','role','authenticated')::text,true);
select is((public.invoice_settings_workspace(:'pid')->>'next_number')::integer,1,'default numbering begins at one');
select is(public.invoice_settings_workspace(:'pid')->'settings','null'::jsonb,'hotel may use the default without saved settings');
select throws_ok(format('select public.invoice_settings_workspace(%L)',:'other'),'42501',null,'another hotel settings are private');
select is((select count(*)::integer from public.invoice_assets),1,'asset metadata is isolated by hotel owner');
select throws_ok(format('insert into public.invoice_assets(property_id,kind,name,storage_path)values(%L,''background'',''Forged'',''forged'')',:'pid'),'42501',null,'browser cannot register unvalidated assets');
\set config '{"legal_name":"Sample Resort","gstin":"29ASJPG5865E3ZE","prefix":"A-","suffix":"-26-27","include_year":false,"digits":4,"next_number":8,"layout":"compact","background_id":"15500000-0000-4000-8000-000000000050","reference_id":null,"top_mm":52,"bottom_mm":42,"footer":"Thank you for visiting."}'
select lives_ok(format('select public.invoice_settings_save(%L,0,%L)',:'pid',:'config'),'owner can choose GSTIN, stationery and a starting number');
select is((public.invoice_settings_workspace(:'pid')->>'next_number')::integer,8,'custom next invoice number is reserved');
select throws_ok(format('select public.invoice_settings_save(%L,0,%L)',:'pid',:'config'),'40001',null,'stale settings changes cannot overwrite newer ones');
select throws_ok(format('select public.invoice_settings_save(%L,null,%L)',:'pid',:'config'),'40001',null,'missing version cannot bypass concurrency checks');
select throws_ok(format('select public.invoice_settings_save(%L,1,%L)',:'pid',jsonb_set(:'config'::jsonb,'{background_id}','"15500000-0000-4000-8000-000000000051"')),'22023',null,'foreign hotel letterhead is rejected');
select throws_ok(format('select public.invoice_settings_save(%L,1,%L)',:'pid',jsonb_set(:'config'::jsonb,'{gstin}','"INVALID"')),'23514',null,'invalid GSTIN is rejected');
select throws_ok(format('select public.invoice_settings_save(%L,1,%L)',:'pid',jsonb_set(:'config'::jsonb,'{next_number}','7')),'22023',null,'number cannot move backwards');
select throws_ok(format('select public.invoice_settings_save(%L,1,%L)',:'pid',jsonb_set(:'config'::jsonb,'{top_mm}','0')),'23514',null,'header space stays within safe bounds');
select public.billing_action(:'pid',:'rid',gen_random_uuid(),'payment','{"amount":"1000","method":"cash","allow_credit":true}');
select public.finalize_invoice((select id from public.folios where reservation_id=:'rid'))as invoice\gset
select is((select number from public.invoices where id=:'invoice'),'A-0008-26-27','invoice uses the chosen sequence, prefix and suffix');
select is((select snapshot#>>'{invoice_settings,gstin}'from public.invoices where id=:'invoice'),'29ASJPG5865E3ZE','GSTIN is snapshotted at issue');
select is((select snapshot#>>'{invoice_settings,background_path}'from public.invoices where id=:'invoice'),:'pid'||'/'||:'asset'||'.pdf','immutable letterhead is snapshotted at issue');
select is((select total from public.invoices where id=:'invoice'),1000::numeric,'GSTIN configuration never invents or adds tax');
select is(public.finalize_invoice((select id from public.folios where reservation_id=:'rid')),:'invoice'::uuid,'invoice retry remains idempotent');
select is((public.invoice_settings_workspace(:'pid')->>'next_number')::integer,9,'retry consumes no extra invoice number');
select throws_ok(format('select public.invoice_settings_save(%L,1,%L)',:'pid',:'config'),'22023',null,'issued numbers cannot be reused');
select public.invoice_settings_save(:'pid',1,jsonb_set(jsonb_set(jsonb_set(:'config'::jsonb,'{next_number}','9'),'{gstin}','""'),'{background_id}','null'));
select is((select snapshot#>>'{invoice_settings,gstin}'from public.invoices where id=:'invoice'),'29ASJPG5865E3ZE','later tax-identity changes do not rewrite issued invoices');
select is((select snapshot#>>'{invoice_settings,background_path}'from public.invoices where id=:'invoice'),:'pid'||'/'||:'asset'||'.pdf','removing background from settings preserves issued stationery');
select set_config('request.jwt.claims',json_build_object('sub','15500000-0000-4000-8000-000000000002','role','authenticated')::text,true);
select is((public.invoice_settings_workspace(:'other')->>'next_number')::integer,1,'other hotel retains its independent numbering');
select throws_ok(format('select public.invoice_settings_save(%L,2,%L)',:'pid',:'config'),'42501',null,'another owner cannot change invoice settings');
reset role;
select ok(pg_get_functiondef('private.hotel_deletion_files(uuid)'::regprocedure)like'%invoice-assets%','hotel deletion cleans stationery');
select ok(pg_get_functiondef('private.business_deletion_files(uuid)'::regprocedure)like'%invoice-assets%','business deletion cleans stationery');
select ok(pg_get_functiondef('private.guard_deleted_hotel_upload()'::regprocedure)like'%invoice-assets%','deletion freeze includes stationery uploads');
set local role anon;
select throws_ok(format('select public.invoice_settings_workspace(%L)',:'pid'),'42501',null,'anonymous clients cannot read invoice setup');
reset role;select *from finish();rollback;
