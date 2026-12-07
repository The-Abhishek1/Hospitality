import{invoiceWriteOrigin}from'@/lib/invoice-origin';
import{NextRequest,NextResponse}from'next/server';import{randomUUID}from'node:crypto';import{createClient}from'@/lib/supabase/server';import{backend}from'@/lib/whatsapp-onboarding';import{validId}from'@/lib/reservations';import{normalizeInvoiceAsset}from'@/lib/invoice-assets';
export const runtime='nodejs';export const maxDuration=60;
export async function POST(req:NextRequest,{params}:{params:Promise<{propertyId:string}>}){
 const reply=(body:object,status=200)=>NextResponse.json(body,{status,headers:{'Cache-Control':'no-store'}});
 if(!invoiceWriteOrigin(req))return reply({error:'Open the hotel app before uploading.'},403);
 const{propertyId:pid}=await params;if(!validId(pid)||Number(req.headers.get('content-length'))>4.2*1024*1024)return reply({error:'Choose a file up to 4 MB.'},413);
 const db=await createClient(),{data:{user}}=await db.auth.getUser();if(!user)return reply({error:'Sign in again.'},401);
 const{data:context,error}=await db.rpc('invoice_settings_workspace',{p_property:pid});if(error)return reply({error:'Hotel administrator access required.'},403);
 if(context.assets.length>=100)return reply({error:'This hotel has reached its 100-file stationery limit.'},400);
 try{const fd=await req.formData(),file=fd.get('file'),kind=fd.get('kind');if(!(file instanceof File)||!['background','reference'].includes(String(kind)))return reply({error:'Choose a file and its purpose.'},400);
 const bytes=await normalizeInvoiceAsset(new Uint8Array(await file.arrayBuffer()),kind as 'background'|'reference'),id=randomUUID(),path=`${pid}/${id}.pdf`,admin=backend(),store=admin.storage.from('invoice-assets');
 const upload=await store.upload(path,bytes,{contentType:'application/pdf',upsert:false});if(upload.error)throw Error('Upload could not be saved.');
 const asset={id,property_id:pid,kind,name:file.name.replace(/[\x00-\x1f\x7f]/g,'').slice(0,180)||'Invoice file',storage_path:path,uploaded_by:user.id};
 const saved=await admin.from('invoice_assets').insert(asset);if(saved.error){await store.remove([path]);throw Error('Upload could not be attached.');}
 return reply({asset:{id,name:asset.name,kind}});
 }catch(e){return reply({error:e instanceof Error?e.message:'Upload failed.'},400);}
}
export async function GET(req:NextRequest,{params}:{params:Promise<{propertyId:string}>}){
 const{propertyId:pid}=await params,id=req.nextUrl.searchParams.get('id');if(!validId(pid)||!validId(id??''))return new Response('Unavailable.',{status:404});
 const db=await createClient(),{data,error}=await db.from('invoice_assets').select('storage_path').eq('property_id',pid).eq('id',id!).single();if(error||!data)return new Response('Unavailable.',{status:404});
 const file=await backend().storage.from('invoice-assets').download(data.storage_path);if(file.error||!file.data)return new Response('Unavailable.',{status:404});
 return new Response(await file.data.arrayBuffer(),{headers:{'Content-Type':'application/pdf','Content-Disposition':'inline; filename="invoice-format.pdf"','Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff','Content-Security-Policy':"sandbox; default-src 'none'"}});
}
