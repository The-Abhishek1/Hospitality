-- A stale settings form is a domain validation failure, not a transaction
-- serialization failure. Return a normal 400 response instead of a retry signal.
do $$declare d text;begin
 d:=pg_get_functiondef('public.invoice_settings_save(uuid,integer,jsonb)'::regprocedure);
 if strpos(d,$old$raise exception 'Invoice settings changed. Refresh and review them.'using errcode='40001'$old$)=0 then raise exception 'Expected invoice settings version guard not found.';end if;
 d:=replace(d,$old$raise exception 'Invoice settings changed. Refresh and review them.'using errcode='40001'$old$,$new$raise exception 'Invoice settings changed. Refresh and review them.'using errcode='22023'$new$);
 execute d;
end $$;
