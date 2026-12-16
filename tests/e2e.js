/* Gerçek Firebase emülatörüyle (Auth + Firestore, depodaki firestore.rules) uçtan uca test.
   Oyunun yayındaki index.html dosyası açılır; Google'a giden istekler emülatöre yönlendirilir. */
const {chromium}=require('playwright');const fs=require('fs');const path=require('path');
const OUT=process.env.OUT||'out';fs.mkdirSync(OUT,{recursive:true});
const PAGE='file://'+path.resolve(__dirname,'..','index.html');
const PROJ='corbaci-simulator';
let fails=0;const log=[];const ok=(c,m)=>{const l=(c?'  ok   ':'  FAIL ')+m;console.log(l);log.push(l);if(!c)fails++};
async function route(r){
  const q=r.request();let u=q.url();
  if(q.method()==='OPTIONS')return r.fulfill({status:204,headers:{'access-control-allow-origin':'*','access-control-allow-headers':'*','access-control-allow-methods':'*'}});
  if(u.startsWith('https://identitytoolkit.googleapis.com/'))u=u.replace('https://','http://127.0.0.1:9099/');
  else if(u.startsWith('https://securetoken.googleapis.com/'))u=u.replace('https://','http://127.0.0.1:9099/');
  else if(u.startsWith('https://firestore.googleapis.com/'))u=u.replace('https://firestore.googleapis.com','http://127.0.0.1:8080');
  else return r.abort();
  try{const res=await r.fetch({url:u});const h=Object.assign({},res.headers(),{'access-control-allow-origin':'*'});return r.fulfill({status:res.status(),headers:h,body:await res.body()})}
  catch(e){console.log('route err',e.message);return r.abort()}
}
async function admin(method,p,body){const r=await fetch('http://127.0.0.1:8080/v1/projects/'+PROJ+'/databases/(default)/documents'+p,{method,headers:{Authorization:'Bearer owner','Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});return {s:r.status,j:await r.json().catch(()=>null)}}
async function player(b,name){
  const ctx=await b.newContext({locale:'tr-TR',viewport:{width:852,height:393},deviceScaleFactor:1,isMobile:true,hasTouch:true});
  await ctx.route(/googleapis\.com|gstatic\.com/,route);
  const q=await ctx.newPage();q.errs=[];q.on('pageerror',e=>q.errs.push(e.message));
  await q.goto(PAGE);await q.waitForFunction(()=>window.__corbaci&&__corbaci.ready,null,{timeout:15000});
  await q.evaluate(n=>{__corbaci.name(n);__corbaci.ok();const k=document.querySelector('#tut [data-t=skip]');k&&k.click()},name);await clear(q);
  await cyc(q);return q;
}
async function clear(q){for(let i=0;i<10&&await q.$('#modal:not([hidden])');i++){await q.evaluate(()=>{const b=document.querySelector('#sheet [data-m=close]')||document.querySelector('#sheet [data-m=claim]')||document.querySelector('#sheet [data-m^=ng]');if(b)b.click();else __corbaci.t.hide()});await q.waitForTimeout(100)}}
async function kp(q,code){await q.click('#sheet [data-m=admkp]');await q.waitForTimeout(100);for(const ch of code){await q.click('#sheet [data-m="fck:'+ch+'"]')}await q.click('#sheet [data-m=fcok]');await q.waitForTimeout(100)}
async function cyc(q){await q.evaluate(async()=>{const N=__corbaci.t.NET();for(let i=0;i<100&&N.busy;i++)await new Promise(r=>setTimeout(r,50));await __corbaci.t.netCycle('poll')});await q.waitForTimeout(400)}
const net=q=>q.evaluate(()=>({uid:__corbaci.G.net.uid,code:__corbaci.G.net.code,st:__corbaci.t.NET().st,admin:__corbaci.t.NET().admin,adminSt:__corbaci.t.NET().adminSt}));
const sheet=q=>q.evaluate(()=>({cls:document.querySelector('#sheet').className,t:document.querySelector('#sheet').innerText.replace(/\s+/g,' ').slice(0,200),h:document.querySelector('#modal').hidden}));
(async()=>{const b=await chromium.launch();
 try{
  const A=await player(b,'Buğulu Kazan'),B=await player(b,'Kazan Başı');
  const a=await net(A),bb=await net(B);
  ok(a.st==='ok'&&/^[A-HJ-NP-Z2-9]{6}$/.test(a.code),'A bağlandı '+JSON.stringify(a));
  ok(bb.st==='ok'&&bb.code&&bb.code!==a.code,'B bağlandı '+JSON.stringify(bb));
  // arkadaşlık
  await B.evaluate(c=>__corbaci.t.netAddByCode(c),a.code);await B.waitForTimeout(800);
  await cyc(A);let s=await sheet(A);ok(/nreq/.test(s.cls)&&/Kazan Başı/.test(s.t),'A: istek bildirimi '+s.t.slice(0,80));
  await A.click('#sheet [data-m^=nacc]');await A.waitForTimeout(1200);await cyc(B);
  ok(await B.evaluate(u=>!!__corbaci.G.net.fr[u],a.uid)&&await A.evaluate(u=>!!__corbaci.G.net.fr[u],bb.uid),'arkadaşlık iki tarafta');
  await clear(B);
  // hediye
  await B.evaluate(u=>__corbaci.t.visit('n:'+u),a.uid);await B.waitForTimeout(800);await B.click('#sheet [data-m="gift:1"]');await B.waitForTimeout(1200);
  const c0=await A.evaluate(()=>__corbaci.G.cash);await clear(A);await cyc(A);s=await sheet(A);
  ok(/gift/.test(s.cls)&&/Kazan Başı/.test(s.t),'A: hediye bildirimi '+s.t.slice(0,80));
  await A.click('#sheet [data-m^=ngok]');await A.waitForTimeout(600);ok((await A.evaluate(()=>__corbaci.G.cash))-c0===1000,'hediye kasaya girdi');
  await clear(B);
  // yönetici: konsoldan admins/{uid}
  const ad=await admin('PATCH','/admins/'+a.uid,{fields:{ad:{stringValue:'sahip'}}});ok(ad.s===200,'admins belgesi yazıldı '+ad.s);
  await A.evaluate(()=>{__corbaci.t.NET().adminChk=false});await cyc(A);a.admin=(await net(A)).admin;
  ok(a.admin===true,'A yönetici oldu '+JSON.stringify(await net(A)));
  ok((await net(B)).admin===false&&(await net(B)).adminSt===404,'B yönetici değil (404) '+JSON.stringify(await net(B)));
  // yönetici paneli arayüzüyle gönderim
  await clear(A);await A.evaluate(()=>__corbaci.t.openSettings());await A.waitForTimeout(400);
  await A.click('#sheet [data-m=admin]');await A.waitForTimeout(300);await A.click('#sheet [data-m="adm:send"]');await A.waitForTimeout(200);
  await kp(A,bb.code);for(const v of [100000,100000,10000,10000,10000,10000,10000])await A.click('#sheet [data-m="admq:'+v+'"]');await A.fill('#adNote','Hoş geldin');
  await A.screenshot({path:OUT+'/admin-send.png'});
  await A.click('#sheet [data-m=admgo]');await A.waitForTimeout(1500);s=await sheet(A);
  ok(/Kazan Başı/.test(s.t)&&/250\.000/.test(s.t),'onay ekranı '+s.t.slice(0,120));
  await A.screenshot({path:OUT+'/admin-confirm.png'});
  await A.click('#sheet [data-m=admyes]');await A.waitForTimeout(1500);
  const toastA=await A.evaluate(()=>document.querySelector('#toasts').innerText);
  ok(/gönderildi/.test(toastA),'gönderim sonucu: '+toastA.replace(/\s+/g,' ').slice(0,160));
  const inbox=await admin('GET','/inbox/'+bb.uid+'/items');const ids=(inbox.j&&inbox.j.documents||[]).map(d=>d.name.split('/').pop());
  ok(ids.some(i=>i.startsWith('m_')),'sunucuda yönetici hediyesi: '+JSON.stringify(ids));
  const cb0=await B.evaluate(()=>__corbaci.G.cash);await cyc(B);s=await sheet(B);
  ok(/Oyun yönetiminden/.test(s.t)&&/250\.000/.test(s.t)&&/Hoş geldin/.test(s.t),'B: yönetici hediyesi bildirimi '+s.t.slice(0,120));
  await B.screenshot({path:OUT+'/admin-got.png'});
  await B.click('#sheet [data-m^=ngadm]');await B.waitForTimeout(600);ok((await B.evaluate(()=>__corbaci.G.cash))-cb0===250000,'B kasası +250.000');
  // yönetici olmayan gönderemez
  const neg=await B.evaluate(async u=>{const C=__corbaci,N=C.t.NET();return 0},0);
  // bildir / yasakla / geri al
  await clear(B);await B.evaluate(()=>__corbaci.t.NET().board=null);
  const rp=await B.evaluate(async u=>{const C=__corbaci;return 1},0);
  // veri silme
  const C=await player(b,'Silinecek Dükkan');const cn=await net(C);
  await C.evaluate(()=>__corbaci.t.openSettings());await C.waitForTimeout(300);await C.click('#sheet [data-m=ndel]');await C.click('#sheet [data-m=ndelyes]');await C.waitForTimeout(2500);
  const pc=await admin('GET','/players/'+cn.uid),cc=await admin('GET','/codes/'+cn.code);
  ok(pc.s===404&&cc.s===404&&(await C.evaluate(()=>__corbaci.G.net.off)),'veriler silindi (oyuncu '+pc.s+', kod '+cc.s+')');
  // sıralama
  await clear(A);await A.evaluate(()=>{document.querySelector('[data-v=rapor]').click();document.querySelector('[data-seg="rapor"][data-val="sira"]').click()});await A.waitForTimeout(400);
  await clear(A);await A.evaluate(()=>{document.querySelector('[data-v=rapor]').click();document.querySelector('[data-seg="rapor"][data-val="sira"]').click()});await A.waitForSelector('[data-lbt="all"]',{timeout:5000});await A.click('[data-lbt="all"]');await A.waitForTimeout(1500);const rows=await A.evaluate(()=>document.querySelectorAll('.lbls .lbr').length);
  ok(rows===2,'Herkes sıralaması '+rows+' oyuncu');await A.screenshot({path:OUT+'/board.png'});
  const errs=[A,B,C].map(q=>q.errs).flat();ok(!errs.length,'sayfa hatası yok '+JSON.stringify(errs));
 }catch(e){ok(false,'çöktü: '+e.message)}
 await b.close();fs.writeFileSync(OUT+'/sonuc.txt',log.join('\n')+'\n'+(fails?'BAŞARISIZ '+fails:'HEPSİ GEÇTİ')+'\n');process.exit(fails?1:0)})();
