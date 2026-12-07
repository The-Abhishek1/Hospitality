"""Isolated invoice series/settings races. Requires a local migrated PostgreSQL database."""
import concurrent.futures,json,os,subprocess,threading,uuid
DB=os.environ.get('BILLING_TEST_DB_URL','postgresql://postgres:postgres@127.0.0.1:54322/postgres')
if not any(host in DB for host in ['127.0.0.1','localhost','host=/tmp']):
    raise SystemExit('Use a local test database only.')
owner,tenant,prop,guest=[str(uuid.uuid4()) for _ in range(4)]
stays=[str(uuid.uuid4()) for _ in range(6)]
def sql(q,required=True):
    r=subprocess.run(['psql',DB,'-X','-qAt','-v','ON_ERROR_STOP=1','-c',q],capture_output=True,text=True,timeout=35)
    if required and r.returncode:raise RuntimeError(r.stderr.strip())
    return r

def actor(q):return "begin;set local role authenticated;select set_config('request.jwt.claims','"+json.dumps({'sub':owner,'role':'authenticated'})+"',true);"+q+';commit;'
def settings(next_number):return json.dumps({'legal_name':'Race Hotel','gstin':'','prefix':'R-','suffix':'','include_year':False,'digits':4,'next_number':next_number,'layout':'standard','background_id':None,'reference_id':None,'top_mm':15,'bottom_mm':20,'footer':'Thank you'})
def race(qs):
    barrier=threading.Barrier(len(qs))
    def run(q):barrier.wait();return sql(actor(q),False)
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(qs))as pool:return list(pool.map(run,qs))
try:
    sql(f"insert into auth.users(id,email)values('{owner}','invoice-race-{owner}@test.invalid');insert into public.tenants(id,name,slug)values('{tenant}','Invoice Race','ir-{tenant}');insert into public.properties(id,tenant_id,name,property_type)values('{prop}','{tenant}','Invoice Race','hotel');insert into public.tenant_memberships(tenant_id,user_id,role)values('{tenant}','{owner}','owner');insert into public.guests(id,tenant_id,full_name)values('{guest}','{tenant}','Invoice Race Guest');")
    sql(actor(f"select public.invoice_settings_save('{prop}',0,'{settings(500)}')"))
    for rid in stays:
        sql(f"insert into public.reservations(id,tenant_id,property_id,guest_id,status,check_in,check_out,total_amount,currency)values('{rid}','{tenant}','{prop}','{guest}','checked_in',current_date,current_date+1,100,'INR')")
        sql(actor(f"select public.billing_action('{prop}','{rid}','{uuid.uuid4()}','payment','{{\"amount\":\"100\",\"method\":\"cash\",\"allow_credit\":true}}')"))
    issue=lambda rid:f"select public.finalize_invoice((select id from public.folios where reservation_id='{rid}'))"
    results=race([issue(rid)for rid in stays[:4]])
    assert all(r.returncode==0 for r in results),'Parallel invoices failed'
    assert sql(f"select string_agg(number,','order by number)from public.invoices where property_id='{prop}'").stdout.strip()=='R-0500,R-0501,R-0502,R-0503','Invoice numbers collided or were lost'
    print('Four parallel invoices: unique consecutive custom series R-0500 through R-0503.')
    results=race([issue(stays[4]),f"select public.invoice_settings_save('{prop}',1,'{settings(504)}')"])
    assert results[0].returncode==0,'Invoice failed during settings race'
    sql(actor(issue(stays[5])))
    assert sql(f"select count(distinct number)from public.invoices where property_id='{prop}'").stdout.strip()=='6','Settings race reused an issued number'
    assert sql(f"select last_number from public.invoice_counters where property_id='{prop}'").stdout.strip()=='505','Settings race moved the counter backwards'
    print('Concurrent settings save and invoice issue: no number reuse or backwards counter.')
finally:
    sql(f"begin;set constraints all deferred;delete from public.properties where id='{prop}';delete from public.tenants where id='{tenant}';delete from auth.users where id='{owner}';commit;")
    print('Synthetic invoice race fixtures removed.')
