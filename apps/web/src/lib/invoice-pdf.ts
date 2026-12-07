import'regenerator-runtime/runtime.js';
import{PDFDocument,rgb,type PDFFont}from'pdf-lib';import fontkit from'@pdf-lib/fontkit';import{readFile}from'node:fs/promises';import path from'node:path';import type{InvoiceData}from'./billing';
export type IssuedInvoice=Pick<InvoiceData,'id'|'number'|'issued_at'|'snapshot'>;
const fontNames=['NotoSans','NotoSansDevanagari','NotoSansKannada'];let fontFiles:Promise<Buffer[]>|undefined;
export const invoiceFilename=(n:string)=>`${n.replace(/[^a-zA-Z0-9_-]/g,'_').slice(0,100)||'invoice'}.pdf`;
export async function invoicePdf(d:IssuedInvoice,background?:Uint8Array):Promise<Uint8Array>{
 const pdf=await PDFDocument.create();pdf.registerFontkit(fontkit);fontFiles??=Promise.all(fontNames.map(n=>readFile(path.join(process.cwd(),'src/assets/invoice-fonts',n+'-Regular.ttf'))));
 const fonts=await Promise.all((await fontFiles).map(b=>pdf.embedFont(b,{subset:true}))),sets=fonts.map(f=>new Set(f.getCharacterSet())),segmenter=new Intl.Segmenter('en',{granularity:'grapheme'});
 const clean=(v:unknown)=>String(v??'').replace(/[\x00-\x1f\x7f]/g,' ');
 function runs(value:string){const r:{text:string;font:PDFFont}[]=[];for(const{segment}of segmenter.segment(clean(value))){const index=sets.findIndex(s=>[...segment].every(c=>s.has(c.codePointAt(0)!)));if(index<0)throw Error('PDF font does not support this text. The secure invoice page remains available.');const last=r.at(-1);if(last?.font===fonts[index])last.text+=segment;else r.push({text:segment,font:fonts[index]});}return r;}
 function width(t:string,size:number){return runs(t).reduce((n,r)=>n+r.font.widthOfTextAtSize(r.text,size),0);}
 const stationery=background?await pdf.embedPdf(background,[0]):[];const config=d.snapshot.invoice_settings,top=Math.max(10,Math.min(80,config?.top_mm??15))*72/25.4,bottom=Math.max(10,Math.min(65,config?.bottom_mm??20))*72/25.4;
 function addPage(){const p=pdf.addPage([595.28,841.89]);if(stationery[0])p.drawPage(stationery[0],{x:0,y:0,width:595.28,height:841.89});return p;}
 let page=addPage(),y=841.89-top;const navy=rgb(.12,.22,.35),grey=rgb(.35,.39,.44);
 function next(required=35){if(y-required<bottom){page=addPage();y=841.89-top;draw(d.number+' · continued',45,y,10);y-=28;}}
 function draw(t:string,x:number,pos:number,size=10,color=navy){for(const run of runs(t)){page.drawText(run.text,{x,y:pos,size,font:run.font,color});x+=run.font.widthOfTextAtSize(run.text,size);}}
 function lines(text:unknown,size=10,max=505){const out:string[]=[];let line='';for(const{segment}of segmenter.segment(clean(text))){if(width(line+segment,size)>max&&line){out.push(line);line='';}line+=segment;}if(line)out.push(line);return out;}
 function paragraph(t:unknown,size=10,max=505){for(const line of lines(t,size,max)){next(20);draw(line,45,y,size);y-=size+5;}y-=5;}
 const s=d.snapshot,day=(v:string)=>/^\d{4}-\d{2}-\d{2}/.test(v)?v.slice(8,10)+'-'+v.slice(5,7)+'-'+v.slice(0,4):v,amount=(v:unknown)=>new Intl.NumberFormat('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2}).format(Number(v));
 pdf.setTitle('Invoice '+d.number);pdf.setAuthor(s.property.name);pdf.setSubject('Issued hotel invoice');
 paragraph(config?.legal_name||s.property.name,18);paragraph([s.property.address,s.property.city,s.property.country_code].filter(Boolean).join(', '));paragraph([s.property.email,s.property.phone].filter(Boolean).join(' · '));if(config?.gstin)paragraph('GSTIN: '+config.gstin,10);y-=8;
 paragraph('INVOICE '+d.number,16);paragraph('Issued '+new Intl.DateTimeFormat('en-GB',{timeZone:s.property.timezone||'UTC',day:'2-digit',month:'2-digit',year:'numeric'}).format(new Date(d.issued_at)).replaceAll('/','-'));paragraph('Issued to: '+s.guest.name,12);paragraph([s.guest.email,s.guest.phone].filter(Boolean).join(' · '));paragraph('Stay: '+day(s.stay.check_in)+' to '+day(s.stay.check_out)+' · Booking '+s.stay.id.slice(0,8).toUpperCase());y-=8;
 if(s.legacy_snapshot)paragraph('Legacy invoice: identity details reflect current records.',9);
 function tableHeading(){next(42);page.drawRectangle({x:40,y:y-6,width:515,height:23,color:rgb(.93,.95,.97)});draw('Description',45,y,10);draw('Date',365,y,9);draw('Amount ('+s.currency+')',466,y,9);y-=25;}
 tableHeading();
 for(const item of s.items){
  const text=lines(item.description.replace(/\b\d{4}-\d{2}-\d{2}\b/g,day),9,300);if(y-30<bottom){next(30);tableHeading();}
  const first=y;draw(day(item.date),365,first,9);const value=amount(item.amount);draw(value,550-width(value,9),first,9);
  for(const line of text){if(y-17<bottom){next(20);tableHeading();draw('(continued)',365,y,8);}draw(line,45,y,9);y-=14;}
  y-=config?.layout==='compact'?4:10;page.drawLine({start:{x:40,y:y+4},end:{x:555,y:y+4},thickness:.5,color:rgb(.82,.85,.88)});
 }
 y-=8;paragraph('Invoice total: '+s.currency+' '+amount(s.total),13);if(s.payments!==undefined)paragraph('Payments at issue: '+s.currency+' '+amount(s.payments));if(s.refunds!==undefined)paragraph('Refunds before issue: '+s.currency+' '+amount(s.refunds));paragraph('Balance at issue: '+s.currency+' 0.00',11);y-=10;
 paragraph(config?.footer||'Thank you for staying with us.',11);paragraph('This invoice records the ledger at issue. Later refunds and credit notes are separate documents.',9);paragraph('Order charges include their recorded tax. No additional accommodation tax is calculated by this document.',9);
 const pages=pdf.getPages();pages.forEach((p,i)=>{page=p;draw(`${d.number} · ${i+1} / ${pages.length}`,45,Math.max(18,bottom-15),8,grey);});return pdf.save();
}
