-- Hotel-specific invoice identity, immutable stationery and atomic numbering.
create table public.invoice_assets(
 id uuid primary key default gen_random_uuid(),property_id uuid not null references public.properties(id)on delete cascade,
 kind text not null check(kind in('background','reference')),name text not null check(length(name)between 1 and 180),
 storage_path text not null unique,created_at timestamptz not null default now(),uploaded_by uuid references public.profiles(id)on delete set null,
 check(storage_path like property_id::text||'/%')
);
alter table public.invoice_assets enable row level security;
create policy invoice_assets_read on public.invoice_assets for select to authenticated using(exists(select 1 from public.properties p where p.id=property_id and private.is_tenant_admin(p.tenant_id)));
revoke all on public.invoice_assets from anon,authenticated;grant select on public.invoice_assets to authenticated;grant all on public.invoice_assets to service_role;
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)values('invoice-assets','invoice-assets',false,4194304,array['application/pdf'])on conflict(id)do nothing;
create table public.hotel_invoice_settings(
 property_id uuid primary key references public.properties(id)on delete cascade,
 legal_name text not null default ''check(length(legal_name)<=120),gstin text not null default ''check(gstin=''or gstin~'^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z]Z[0-9A-Z]$'),
 prefix text not null default 'INV-'check(length(prefix)<=16 and prefix~'^[A-Za-z0-9/-]*$'),suffix text not null default ''check(length(suffix)<=16 and suffix~'^[A-Za-z0-9/-]*$'),
 include_year boolean not null default true,digits integer not null default 6 check(digits between 1 and 9),
 layout text not null default 'standard'check(layout in('standard','compact')),
 background_id uuid references public.invoice_assets(id)on delete set null,reference_id uuid references public.invoice_assets(id)on delete set null,
 top_mm integer not null default 15 check(top_mm between 10 and 80),bottom_mm integer not null default 20 check(bottom_mm between 10 and 65),
 footer text not null default 'Thank you for staying with us.'check(length(footer)<=500),version integer not null default 1,updated_at timestamptz not null default now()
);
alter table public.hotel_invoice_settings enable row level security;
create policy invoice_settings_read on public.hotel_invoice_settings for select to authenticated using(exists(select 1 from public.properties p where p.id=property_id and private.is_tenant_admin(p.tenant_id)));
revoke all on public.hotel_invoice_settings from anon,authenticated;grant select on public.hotel_invoice_settings to authenticated;grant all on public.hotel_invoice_settings to service_role;
create function public.invoice_settings_workspace(p_property uuid)returns jsonb language plpgsql stable security definer set search_path=''as $$
declare s jsonb;
begin
 if not exists(select 1 from public.properties where id=p_property and private.is_tenant_admin(tenant_id))then raise exception 'Hotel administrator access required.'using errcode='42501';end if;
 select to_jsonb(x)into s from public.hotel_invoice_settings x where property_id=p_property;
 return jsonb_build_object('settings',s,'next_number',coalesce((select last_number+1 from public.invoice_counters where property_id=p_property),1),'assets',coalesce((select jsonb_agg(jsonb_build_object('id',id,'name',name,'kind',kind)order by created_at desc)from public.invoice_assets where property_id=p_property),'[]'::jsonb),'property',(select jsonb_build_object('name',name,'address',address,'city',city,'country_code',country_code,'email',contact_email,'phone',contact_phone,'timezone',timezone,'currency',currency)from public.properties where id=p_property));
end $$;
create function public.invoice_settings_save(p_property uuid,p_version integer,p_details jsonb)returns void language plpgsql security definer set search_path=''as $$
declare p public.properties;s public.hotel_invoice_settings;n integer;last_seq integer;bg uuid;ref uuid;
begin
 select * into p from public.properties where id=p_property;
 if not found or not private.is_tenant_admin(p.tenant_id)or p.archived_at is not null then raise exception 'Hotel administrator access required.'using errcode='42501';end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('invoice-settings:'||p_property::text,0));
 select * into s from public.hotel_invoice_settings where property_id=p_property;
 if p_version is null or coalesce(s.version,0)<>p_version then raise exception 'Invoice settings changed. Refresh and review them.'using errcode='40001';end if;
 if p_details is null or jsonb_typeof(p_details)<>'object'or coalesce(p_details->>'next_number','')!~'^[0-9]{1,9}$'then raise exception 'Choose a next invoice number between 1 and 999999999.'using errcode='22023';end if;
 n:=(p_details->>'next_number')::integer;select last_number into last_seq from public.invoice_counters where property_id=p_property;
 if n<coalesce(last_seq,0)+1 then raise exception 'The next number cannot go backwards or reuse an issued number.'using errcode='22023';end if;
 bg:=nullif(p_details->>'background_id','')::uuid;ref:=nullif(p_details->>'reference_id','')::uuid;
 if(bg is not null and not exists(select 1 from public.invoice_assets where id=bg and property_id=p_property and kind='background'))or(ref is not null and not exists(select 1 from public.invoice_assets where id=ref and property_id=p_property and kind='reference'))then raise exception 'Choose an uploaded file from this hotel.'using errcode='22023';end if;
 insert into public.hotel_invoice_settings(property_id,legal_name,gstin,prefix,suffix,include_year,digits,layout,background_id,reference_id,top_mm,bottom_mm,footer)
 values(p_property,trim(p_details->>'legal_name'),upper(trim(p_details->>'gstin')),p_details->>'prefix',p_details->>'suffix',(p_details->>'include_year')::boolean,(p_details->>'digits')::integer,p_details->>'layout',bg,ref,(p_details->>'top_mm')::integer,(p_details->>'bottom_mm')::integer,p_details->>'footer')
 on conflict(property_id)do update set legal_name=excluded.legal_name,gstin=excluded.gstin,prefix=excluded.prefix,suffix=excluded.suffix,include_year=excluded.include_year,digits=excluded.digits,layout=excluded.layout,background_id=excluded.background_id,reference_id=excluded.reference_id,top_mm=excluded.top_mm,bottom_mm=excluded.bottom_mm,footer=excluded.footer,version=hotel_invoice_settings.version+1,updated_at=now();
 insert into public.invoice_counters(property_id,last_number)values(p_property,n-1)on conflict(property_id)do update set last_number=n-1;
 insert into public.property_settings_events(tenant_id,property_id,section,actor_id,actor_name,reason,details)values(p.tenant_id,p_property,'invoice',auth.uid(),(select coalesce(full_name,email)from public.profiles where id=auth.uid()),'Invoice configuration updated',jsonb_build_object('before',to_jsonb(s),'after',p_details));
end $$;
revoke all on function public.invoice_settings_workspace(uuid),public.invoice_settings_save(uuid,integer,jsonb)from public,anon;
grant execute on function public.invoice_settings_workspace(uuid),public.invoice_settings_save(uuid,integer,jsonb)to authenticated;
CREATE OR REPLACE FUNCTION private.finalize_invoice_core(p_folio uuid,p_actor uuid)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare f public.folios;r public.reservations;p public.properties;id uuid;seq int;total numeric;snap jsonb;cfg public.hotel_invoice_settings;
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
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('invoice-settings:'||f.property_id::text,0));
 select * into cfg from public.hotel_invoice_settings where property_id=f.property_id;
 select * into p from public.properties where public.properties.id=f.property_id;
 select coalesce(sum(amount),0) into total from public.folio_items where folio_id=f.id;
 if total<0 then raise exception 'A negative charge total cannot be invoiced.' using errcode='22023';end if;
 snap:=jsonb_build_object('property',jsonb_build_object('name',p.name,'address',p.address,'city',p.city,'country_code',p.country_code,'email',p.contact_email,'phone',p.contact_phone,'timezone',p.timezone),
 'invoice_settings',jsonb_build_object('legal_name',coalesce(cfg.legal_name,''),'gstin',coalesce(cfg.gstin,''),'footer',coalesce(cfg.footer,''),'top_mm',coalesce(cfg.top_mm,15),'bottom_mm',coalesce(cfg.bottom_mm,20),'background_path',(select a.storage_path from public.invoice_assets a where a.id=cfg.background_id),'layout',coalesce(cfg.layout,'standard')),
 'guest',(select jsonb_build_object('name',full_name,'phone',phone,'email',email) from public.guests where public.guests.id=r.guest_id),
 'stay',jsonb_build_object('id',r.id,'check_in',r.check_in,'check_out',r.check_out),
 'items',coalesce((select jsonb_agg(jsonb_build_object('description',description,'kind',kind,'amount',amount,'date',business_date) order by business_date,entry_order) from public.folio_items where folio_id=f.id),'[]'::jsonb),
 'payments',coalesce((select sum(amount) from public.payments where folio_id=f.id),0),'refunds',coalesce((select sum(rf.amount) from public.refunds rf join public.payments py on py.id=rf.payment_id where py.folio_id=f.id),0),'total',total,'currency',f.currency,'issued_at',now());
 insert into public.invoice_counters(property_id,last_number) values(f.property_id,1) on conflict(property_id) do update set last_number=public.invoice_counters.last_number+1 returning last_number into seq;
 insert into public.invoices(tenant_id,property_id,folio_id,number,total,currency,issued_by,snapshot) values(f.tenant_id,f.property_id,f.id,coalesce(cfg.prefix,'INV-')||case when coalesce(cfg.include_year,true)then to_char(now() at time zone p.timezone,'YYYY')||'-'else ''end||lpad(seq::text,greatest(length(seq::text),coalesce(cfg.digits,6)),'0')||coalesce(cfg.suffix,''),total,f.currency,p_actor,snap) returning public.invoices.id into id;
 update public.folios set status='closed',closed_at=now() where public.folios.id=f.id;return id;
end $function$;



-- Include stationery in the existing full-deletion lifecycle and upload guards.
do $$declare fn text;d text;begin
 foreach fn in array array['private.hotel_deletion_files(uuid)','private.business_deletion_files(uuid)','private.guard_deleted_hotel_upload()','private.guard_business_deletion_upload()','public.platform_hotel_deletion_preview(uuid)']loop
  d:=pg_get_functiondef(fn::regprocedure);d:=replace(d,'''hotel-whatsapp-photos'',''food-menu-photos'',''whatsapp-inbox-photos''','''hotel-whatsapp-photos'',''food-menu-photos'',''whatsapp-inbox-photos'',''invoice-assets''');execute d;
 end loop;
end $$;
create trigger invoice_settings_hotel_deletion before insert or update or delete on public.hotel_invoice_settings for each row execute function private.guard_hotel_deletion_write();
create trigger invoice_assets_hotel_deletion before insert or update or delete on public.invoice_assets for each row execute function private.guard_hotel_deletion_write();
create function private.guard_invoice_business_write()returns trigger language plpgsql security definer set search_path=''as $$
declare tid uuid;begin
 select tenant_id into tid from public.properties where id=new.property_id;
 perform 1 from public.tenants where id=tid for share;
 if exists(select 1 from private.business_deletions where tenant_id=tid)then raise exception 'This business is being permanently deleted.'using errcode='55000';end if;return new;
end $$;
revoke all on function private.guard_invoice_business_write()from public,anon,authenticated,service_role;
create trigger invoice_settings_business_deletion before insert or update on public.hotel_invoice_settings for each row execute function private.guard_invoice_business_write();
create trigger invoice_assets_business_deletion before insert or update on public.invoice_assets for each row execute function private.guard_invoice_business_write();
