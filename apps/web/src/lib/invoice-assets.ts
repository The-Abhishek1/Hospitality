import{PDFDocument}from'pdf-lib';
import sharp from'sharp';
import{backend}from'./whatsapp-onboarding';
import type{IssuedInvoice}from'./invoice-pdf';
// Import only static page contents: annotations, actions, attachments and scripts are not copied.
export async function normalizeInvoiceAsset(input:Uint8Array,kind:'background'|'reference'):Promise<Uint8Array>{
 if(input.length<12||input.length>4*1024*1024)throw Error('Choose a file up to 4 MB.');
 const out=await PDFDocument.create();
 if(Buffer.from(input.subarray(0,5)).toString()==='%PDF-'){
  let source;try{source=await PDFDocument.load(input,{updateMetadata:false});}catch{throw Error('Use an unencrypted, valid PDF.');}
  if(source.getPageCount()>(kind==='background'?1:5))throw Error(kind==='background'?'Letterheads must have one page.':'Reference formats can have up to five pages.');
  for(const page of source.getPages()){
   const{width,height}=page.getSize();if(width<50||height<50||width>3000||height>3000)throw Error('Choose a normal page size.');
   const embedded=await out.embedPage(page),p=out.addPage([595.28,841.89]);p.drawPage(embedded,{x:0,y:0,width:595.28,height:841.89});
  }
 }else{
  let data:Buffer;try{const image=sharp(input,{limitInputPixels:25000000,animated:false,failOn:'warning'}),m=await image.metadata();if(!['jpeg','png'].includes(m.format??'')||(m.pages??1)!==1)throw Error();data=await image.rotate().resize({width:1800,height:2546,fit:'inside',withoutEnlargement:true}).flatten({background:'#ffffff'}).jpeg({quality:88}).toBuffer();}catch{throw Error('Choose a JPG, PNG or unencrypted PDF.');}
  const image=await out.embedJpg(data),page=out.addPage([595.28,841.89]);page.drawImage(image,{x:0,y:0,width:595.28,height:841.89});
 }
 const bytes=await out.save();if(bytes.length>4*1024*1024)throw Error('The rebuilt file is too large. Choose a smaller file.');return bytes;
}
export async function invoiceBackground(d:IssuedInvoice):Promise<Uint8Array|undefined>{
 const key=d.snapshot.invoice_settings?.background_path;if(!key)return;
 if(!/^[0-9a-f-]{36}\/[0-9a-f-]{36}\.pdf$/i.test(key))throw Error('Invoice stationery unavailable.');
 const admin=backend(),{data:asset,error}=await admin.from('invoice_assets').select('property_id').eq('storage_path',key).eq('kind','background').single();const{data:invoice}=await admin.from('invoices').select('property_id').eq('id',d.id).single();if(error||!asset||!invoice||asset.property_id!==invoice.property_id)throw Error('Invoice stationery unavailable.');
 const{data,error:downloadError}=await admin.storage.from('invoice-assets').download(key);if(downloadError||!data)throw Error('Invoice stationery unavailable.');return new Uint8Array(await data.arrayBuffer());
}
