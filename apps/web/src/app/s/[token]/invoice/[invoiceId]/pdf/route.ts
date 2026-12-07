import{invoiceBackground}from'@/lib/invoice-assets';
import{anon}from'@/lib/guest-supabase';import{validToken}from'@/lib/guest-portal';import{validId}from'@/lib/reservations';import{invoicePdf,invoiceFilename}from'@/lib/invoice-pdf';
export const runtime='nodejs';export const dynamic='force-dynamic';
export async function GET(req:Request,{params}:{params:Promise<{token:string;invoiceId:string}>}){
 const{token,invoiceId}=await params;if(!validToken(token)||!validId(invoiceId))return new Response('Invoice link unavailable.',{status:404});
 const{data,error}=await anon().rpc('portal_invoice_document',{p_token:token,p_invoice:invoiceId});if(error||!data)return new Response('Invoice link unavailable.',{status:404,headers:{'Cache-Control':'no-store'}});
 try{return new Response(Buffer.from(await invoicePdf(data,await invoiceBackground(data))),{headers:{'Content-Type':'application/pdf','Content-Disposition':`${new URL(req.url).searchParams.get('view')==='1'?'inline':'attachment'}; filename="${invoiceFilename(data.number)}"`,'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer'}});}catch{return new Response('PDF unavailable. Open the secure invoice page to view the original invoice or print it.',{status:503,headers:{'Cache-Control':'no-store'}});}
}
