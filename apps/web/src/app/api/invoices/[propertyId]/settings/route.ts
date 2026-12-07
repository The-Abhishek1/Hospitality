import{invoiceWriteOrigin}from'@/lib/invoice-origin';
import{NextRequest,NextResponse}from'next/server';import{createClient}from'@/lib/supabase/server';import{validId}from'@/lib/reservations';
export async function POST(req:NextRequest,{params}:{params:Promise<{propertyId:string}>}){
 const reply=(body:object,status=200)=>NextResponse.json(body,{status,headers:{'Cache-Control':'no-store'}});
 if(!invoiceWriteOrigin(req))return reply({error:'Open the hotel app before saving.'},403);
 const{propertyId}=await params;if(!validId(propertyId)||Number(req.headers.get('content-length'))>12000)return reply({error:'Invalid settings request.'},400);
 try{const b=await req.json();if(!b||!Number.isInteger(b.version)||b.version<0)return reply({error:'Refresh the invoice settings form before saving.'},400);const db=await createClient(),{error}=await db.rpc('invoice_settings_save',{p_property:propertyId,p_version:b.version,p_details:b}).retry(false).abortSignal(AbortSignal.timeout(15000));if(error)return reply({error:['22023','40001','42501'].includes(error.code)?error.message:'Check the GSTIN, numbering and layout fields, then try again.'},400);return reply({success:true});}catch{return reply({error:'Saving could not be confirmed. Refresh to check the current settings before trying again.'},400);}
}
