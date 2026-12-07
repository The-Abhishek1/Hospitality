import type{NextRequest}from'next/server';
export function invoiceWriteOrigin(req:NextRequest):boolean{
 const supplied=req.headers.get('origin');if(!supplied)return false;
 try{
  const origin=new URL(supplied),expected=new URL(process.env.APP_URL||req.nextUrl.origin);
  if(supplied!==origin.origin)return false;
  if(origin.origin===expected.origin)return true;
  return process.env.NODE_ENV==='development'&&origin.protocol==='http:'&&req.nextUrl.protocol==='http:'&&['localhost','127.0.0.1','[::1]'].includes(origin.hostname)&&origin.port===req.nextUrl.port;
 }catch{return false;}
}
