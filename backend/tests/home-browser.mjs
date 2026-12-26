// Browser test of the main screen on phones and PCs, against the real account code. Requires Playwright and Chrome.
// SHOTS=folder also saves pictures of each screen.
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import {DatabaseSync} from 'node:sqlite';
import assert from 'node:assert/strict';
import worker,{Accounts} from '../worker.js';
const {chromium}=createRequire(process.env.PLAYWRIGHT_FROM||import.meta.url)('playwright');
const db=new DatabaseSync(':memory:');
const storage={sql:{exec(q,...params){const s=db.prepare(q);const rows=s.columns().length?s.all(...params):(s.run(...params),[]);return {toArray:()=>rows}}}};
const accounts=new Accounts({storage},{ACCOUNT_PEPPER:'test-only-pepper-1234567890-1234567890'});
const env={ACCOUNTS:{idFromName:x=>x,get:()=>accounts}};
const rules=(await readFile(new URL('../public/_headers',import.meta.url),'utf8')).replaceAll('\r','');
const policy=/\n\/accounts\n[^/]*?Content-Security-Policy: (.*)/.exec(rules)[1];
const types={js:'text/javascript',css:'text/css',svg:'image/svg+xml',png:'image/png',webp:'image/webp',json:'application/json',woff2:'font/woff2',html:'text/html'};
const server=createServer(async(req,res)=>{
 const url=new URL(req.url,'http://'+req.headers.host);
 if(url.pathname.startsWith('/api/')){
  const parts=[];for await(const p of req)parts.push(p);
  const r=await worker.fetch(new Request(url,{method:req.method,headers:req.headers,...(req.method==='POST'?{body:Buffer.concat(parts)}:{})}),env);
  res.writeHead(r.status,Object.fromEntries(r.headers));res.end(Buffer.from(await r.arrayBuffer()));return;
 }
 const file=url.pathname==='/accounts'?'/accounts.html':url.pathname==='/'?'/index.html':url.pathname;
 try{const data=await readFile(new URL('../public'+file,import.meta.url));res.writeHead(200,{'Content-Type':types[file.split('.').pop()]||'text/plain',...(file==='/accounts.html'?{'Content-Security-Policy':policy}:{})});res.end(data)}
 catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const base='http://127.0.0.1:'+server.address().port;
const api=async(path,token,body)=>{const r=await fetch(base+'/api/'+path,{method:body?'POST':'GET',headers:token?{Authorization:'Bearer '+token}:{},...(body?{body:body instanceof Uint8Array?body:JSON.stringify(body)}:{})});const data=await r.json();assert.ok(r.ok,path+' '+JSON.stringify(data));return data};
const names=['dionicio','lucy','randy','marisol','tomas','abuela','pedro'],who={};
for(const [i,username] of names.entries()){
 const r=await accounts.fetch(new Request('https://test/api/register',{method:'POST',headers:{'CF-Connecting-IP':'10.0.0.'+i},body:JSON.stringify({username,password:'test-password',deviceId:crypto.randomUUID(),platform:'web'})}));
 const data=await r.json();who[username]={token:data.token,id:data.user.id};
}
const me=who.dionicio;
for(const name of names.slice(1)){await api('friends/request',who[name].token,{id:me.id});if(name!=='pedro')await api('friends/respond',me.token,{id:who[name].id,action:'accept'})}
const past=(name,minutes,video,outgoing,status,duration=0)=>{const created=Date.now()-minutes*60000;db.prepare('INSERT INTO history VALUES(?,?,?,?,?,?,?,?,?)').run(me.id,crypto.randomUUID(),who[name].id,outgoing?1:0,video?1:0,status,created,duration?created:0,created+duration*1000)};
past('lucy',12,true,false,'missed');past('lucy',300,true,true,'completed',754);past('lucy',1600,false,false,'completed',95);past('randy',50,false,true,'completed',61);past('marisol',1700,true,false,'completed',1300);past('tomas',6000,false,false,'missed');
accounts.bump(me.id);
const {chromePath,shots}={chromePath:process.env.CHROMIUM_PATH,shots:process.env.SHOTS};
const browser=await chromium.launch({...(chromePath?{executablePath:chromePath}:{}),headless:true,args:['--no-sandbox']});
try{
 // Photos made here, so the test needs no picture files.
 const artist=await browser.newPage();
 const portrait=(skin,shirt,sky,type='image/jpeg')=>artist.evaluate(async([skin,shirt,sky,type])=>{
  const c=document.createElement('canvas');c.width=1500;c.height=2000;const g=c.getContext('2d'),b=g.createLinearGradient(0,0,0,2000);b.addColorStop(0,sky);b.addColorStop(1,'#e9d8b8');g.fillStyle=b;g.fillRect(0,0,1500,2000);
  g.fillStyle=shirt;g.beginPath();g.ellipse(750,1900,640,560,0,0,7);g.fill();g.fillStyle='#2b1d16';g.beginPath();g.ellipse(750,820,390,470,0,0,7);g.fill();g.fillStyle=skin;g.beginPath();g.ellipse(750,900,310,400,0,0,7);g.fill();
  return c.toDataURL(type,.9).split(',')[1]},[skin,shirt,sky,type]).then(x=>Buffer.from(x,'base64'));
 const lucy=await portrait('#d9a27c','#c7365f','#7db4e6'),randy=await portrait('#a86f4a','#2f6b4f','#f0b878'),png=await portrait('#e3b08d','#3b4fa0','#a9c7b0','image/png');await artist.close();
 const small=async b=>new Uint8Array(b);
 await api('photo',who.lucy.token,await small(lucy));await api('photo',who.randy.token,await small(randy));
 for(const pc of [false,true]){
  const label=pc?'pc':'phone';
  const context=await browser.newContext({viewport:pc?{width:1440,height:900}:{width:390,height:844},locale:'en-US',colorScheme:'dark',reducedMotion:'reduce',deviceScaleFactor:pc?1:2,hasTouch:!pc});
  await context.addInitScript(t=>{if(!localStorage.getItem('test.started')){localStorage.setItem('ct.token',t);localStorage.setItem('test.started','1');localStorage.setItem('vr2.notifyLater',String(Date.now()))}},me.token);
  const page=await context.newPage(),bad=[];page.setDefaultTimeout(8000);
  page.on('pageerror',e=>bad.push(String(e)));page.on('console',m=>{if(m.type()==='error')bad.push(m.text())});
  const shot=async name=>{if(shots)await page.screenshot({path:shots+'/'+label+'-'+name+'.png'})};
  const names=()=>page.locator('.tile h3').allTextContents();
  await page.goto(base+'/accounts');await page.locator('.tile').first().waitFor();
  assert.deepEqual(await names(),['Lucy','Randy','Marisol','Tomas','Abuela'],'latest call first, then by name');
  await page.waitForFunction(()=>[...document.querySelectorAll('.tile img.photo')].filter(i=>i.naturalWidth>0).length===2);
  assert.match(await page.locator('.tile').nth(0).locator('.tile-last').textContent(),/^Missed\d/);
  assert.equal(await page.locator('.tile').nth(4).locator('.tile-last').textContent(),'No calls yet');
  assert.ok(await page.locator('.tile').nth(1).locator('.tile-call').getAttribute('aria-label').then(x=>x==='Call Randy'),'repeats the kind of the last call');
  assert.equal(await page.locator('.request h3').textContent(),'Pedro');
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true,'nothing sticks out sideways');
  await shot('home');
  if(!pc){
   const boxes=await page.locator('.tile').evaluateAll(all=>all.slice(0,2).map(e=>e.getBoundingClientRect().top));assert.equal(boxes[0],boxes[1],'two tiles side by side');
   await page.locator('#filterBtn').click();await shot('menu');
   await page.locator('#filterMenu [data-only="1"]').click();assert.deepEqual(await names(),['Lucy','Tomas']);
   await page.locator('#filterBtn').click();await page.keyboard.press('Escape');assert.equal(await page.locator('#filterMenu').isHidden(),true);
   await page.locator('#filterBtn').click();await page.locator('#filterMenu [data-only="0"]').click();assert.equal((await names()).length,5);
   await page.locator('#filterBtn').click();await page.locator('#filterMenu [role=menuitem]').click();
   await page.locator('.recent').first().waitFor();assert.equal(await page.locator('#pageTitle').textContent(),'Call history');assert.equal(await page.locator('.tile').first().isHidden(),true);
   await shot('history');await page.locator('#historyBack').click();await page.locator('.tile').first().waitFor();
  }else{
   await page.locator('.recent').first().waitFor();
   await page.locator('#recentsFilter [data-only="1"]').click();await page.waitForFunction(()=>document.querySelectorAll('.recent').length===2);
   await page.locator('#recentsFilter [data-only="0"]').click();await page.waitForFunction(()=>document.querySelectorAll('.recent').length===6);
  }
  await page.locator('[data-newcall]:visible').click();assert.deepEqual(await page.locator('#pickList h3').allTextContents(),['Abuela','Lucy','Marisol','Randy','Tomas']);
  await page.waitForTimeout(150);await shot('newcall');
  await page.locator('#pickQuery').fill('mar');assert.deepEqual(await page.locator('#pickList h3').allTextContents(),['Marisol']);
  await page.locator('#pickQuery').fill('zzz');assert.equal(await page.locator('#pickList .empty').count(),1);
  await page.locator('#newGroup').click();await page.locator('#groupPicker').waitFor();const boxes=page.locator('#groupChoices input');assert.equal(await boxes.count(),5);
  await page.locator('#groupVideo').click();assert.match(await page.locator('#groupError').textContent(),/two or three/);
  for(let i=0;i<4;i++)await boxes.nth(i).click();assert.equal(await page.locator('#groupChoices input:checked').count(),3,'four people at most, with you');await shot('group');
  await page.locator('#groupPicker [data-close]').click();await page.locator('[data-newcall]:visible').click();await page.locator('#pickAdd').click();
  if(pc)assert.equal(await page.evaluate(()=>document.activeElement.id),'query');else{assert.equal(await page.locator('#add').evaluate(e=>e.open),true);await page.locator('#add [data-close]').click()}
  // One person, and a photo chosen only for yourself.
  await page.locator('.tile').nth(0).locator('.tile-open').click();await page.locator('#personCalls li').nth(2).waitFor();
  assert.equal(await page.locator('#personCalls li').count(),3);assert.equal(await page.locator('#personPhotoRemove').isHidden(),true);await shot('person');
  const theirs=await page.locator('#personPhoto img').getAttribute('src');
  await page.locator('#photoInput').evaluate(()=>0);
  const [chooser]=await Promise.all([page.waitForEvent('filechooser'),page.locator('#personChange').click()]);
  await chooser.setFiles({name:'x.png',mimeType:'image/png',buffer:png});
  await page.locator('#personPhotoRemove').waitFor();await page.waitForFunction(old=>{const i=document.querySelector('#personPhoto img');return i&&i.src!==old&&i.naturalWidth>0},theirs);
  assert.ok(await page.locator('#personPhoto img').evaluate(i=>Math.max(i.naturalWidth,i.naturalHeight)<=1280),'reduced before sending');
  await page.locator('#personPhotoRemove').click();await page.locator('#personPhotoRemove').waitFor({state:'hidden'});
  const [again]=await Promise.all([page.waitForEvent('filechooser'),page.locator('#personChange').click()]);
  await again.setFiles({name:'x.jpg',mimeType:'image/jpeg',buffer:Buffer.from('not a photo')});
  await page.locator('#personView [data-message]').waitFor();assert.match(await page.locator('#personView [data-message]').textContent(),/couldn't be used/);
  if(pc)await page.keyboard.press('Escape');else await page.locator('#personView [data-close]').click();
  await page.waitForFunction(()=>!document.getElementById('personView').open);
  await page.locator('.tile').nth(2).locator('.tile-open').click();await page.locator('#personCalls li').first().waitFor();await shot('person-letter');assert.equal(await page.locator('#personView [data-message]').isHidden(),true,'messages stay with the person they are about');
  await page.locator('#personView [data-close]').click();
  // Your own photo, from Settings.
  await page.locator(pc?'.me-row':'#me').click();
  const [mine]=await Promise.all([page.waitForEvent('filechooser'),page.locator('#myPhoto').click()]);
  await mine.setFiles({name:'me.png',mimeType:'image/png',buffer:png});await page.locator('#myPhotoRemove').waitFor();await page.waitForFunction(()=>document.querySelector('#accountAvatar img')?.naturalWidth>0);
  await shot('settings');
  assert.ok((await api('friends',who.lucy.token)).friends[0].photo,'contacts receive it');
  await page.locator('#myPhotoRemove').click();await page.locator('#myPhotoRemove').waitFor({state:'hidden'});
  await page.locator('#themeChoice').evaluate(e=>{e.value='light';e.dispatchEvent(new Event('change'))});await page.locator('#language').evaluate(e=>{e.value='es';e.dispatchEvent(new Event('change'))});
  await page.waitForFunction(()=>document.querySelector('[data-newcall]').textContent==='Nueva llamada');
  await page.locator('#settings [data-close]:visible').first().click();await page.waitForTimeout(200);await shot('light-es');
  await page.locator('.tile').nth(0).locator('.tile-open').click();await page.locator('#personCalls li').nth(2).waitFor();await shot('person-light');await page.locator('#personView [data-close]').click();
  // A finished call moves to the front without reloading.
  if(!pc){past('abuela',0,true,false,'completed',30);accounts.bump(me.id);await page.waitForFunction(()=>document.querySelector('.tile h3').textContent==='Abuela',null,{timeout:12000});db.prepare("DELETE FROM history WHERE peer_id=?").run(who.abuela.id);accounts.bump(me.id)}
  // The request becomes a tile.
  if(pc){await page.locator('.request .pill').click();await page.waitForFunction(()=>document.querySelectorAll('.tile').length===6);assert.equal(await page.locator('.request').count(),0)}
  await page.evaluate(()=>localStorage.removeItem('ct.token'));await page.reload();await page.locator('#login').waitFor();await page.waitForTimeout(100);await shot('signin');
  assert.equal(await page.locator('.newcall').isHidden(),true);assert.equal(await page.locator('#wall').isHidden(),true);
  // The file that was not a photo is the only thing allowed to complain.
  assert.deepEqual(bad.filter(x=>!/404/.test(x)),[],'no page errors or blocked content');
  await context.close();
 }
 console.log('Main screen passed on phone and PC: tiles, filter, history, New call, person, photos, both themes and languages.');
}finally{await browser.close();server.close()}
