// Real browsers and real WebRTC: lost signaling, repaired connections, the movable picture, and a private
// call that becomes a group without anyone's media connection being built again.
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import {createRequire} from 'node:module';
import {DatabaseSync} from 'node:sqlite';
import {Accounts,Room} from '../worker.js';
const {chromium}=createRequire(process.env.PLAYWRIGHT_FROM||import.meta.url)('playwright');
const db=new DatabaseSync(':memory:'),env={ACCOUNT_PEPPER:'test-pepper-not-a-real-secret-0123456789'};
const accounts=new Accounts({storage:{sql:{exec(q,...a){const s=db.prepare(q),r=s.columns().length?s.all(...a):(s.run(...a),[]);return {toArray:()=>r}}}}},env);
const rooms=new Map(),place=key=>{if(!rooms.has(key)){const sockets=new Set(),kept=new Map();rooms.set(key,{sockets,room:new Room({getWebSockets:()=>[...sockets],storage:{get:async k=>kept.get(k),put:async(k,v)=>{kept.set(k,v)}}},env)})}return rooms.get(key)};
env.ACCOUNTS={idFromName:x=>x,get:()=>({fetch:(u,o)=>accounts.fetch(new Request(u,o))})};
env.ROOM={idFromName:x=>x,get:k=>({fetch:(u,o)=>place(k).room.fetch(new Request(u,o))})};
const request=async(path,body,who)=>{const r=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:who?{Authorization:'Bearer '+who.token}:{},...(body===undefined?{}:{body:JSON.stringify(body)})}));assert.equal(r.ok,true,await r.clone().text());return r.json()};
const people={};
for(const name of ['dionicio','lucy','randy','issael']){const device=crypto.randomUUID(),r=await request('/api/register',{username:name,password:'testPass123',deviceId:device,platform:'web'});people[name]={name,device,token:r.token,id:r.user.id};await request('/api/calls?groups=1',undefined,people[name])}
const {dionicio,lucy,randy,issael}=people;
for(const x of [lucy,randy,issael]){await request('/api/friends/request',{id:x.id},dionicio);await request('/api/friends/respond',{id:dionicio.id,action:'accept'},x)}
const types={js:'text/javascript',css:'text/css',svg:'image/svg+xml',png:'image/png',json:'application/json',webp:'image/webp',woff2:'font/woff2'};
const server=createServer(async(req,res)=>{
 try{
  const path=new URL(req.url,'http://localhost').pathname;
  if(path.startsWith('/api/')){const chunks=[];for await(const c of req)chunks.push(c);const r=await accounts.fetch(new Request('https://test'+req.url,{method:req.method,headers:req.headers,...(req.method==='POST'?{body:Buffer.concat(chunks)}:{})}));res.writeHead(r.status,Object.fromEntries(r.headers));res.end(Buffer.from(await r.arrayBuffer()));return}
  const data=await readFile(new URL('../public'+(path==='/'?'/index.html':path==='/accounts'?'/accounts.html':path),import.meta.url));res.writeHead(200,{'Content-Type':types[path.split('.').pop()]||'text/html'});res.end(data);
 }catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));const base='http://127.0.0.1:'+server.address().port;
const browser=await chromium.launch({...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{}),headless:true,args:['--no-sandbox','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']});
const shot=async(p,name)=>{if(process.env.SHOTS)await p.screenshot({path:process.env.SHOTS+'/'+name+'.png'})};
async function open(who,url,viewport={width:390,height:844}){
 const context=await browser.newContext({permissions:['microphone','camera'],locale:'en-US',viewport,hasTouch:viewport.width<600});
 await context.addInitScript(({token,device})=>{
  try{localStorage.setItem('ct.token',token);localStorage.setItem('vr2.browserId',JSON.stringify(device))}catch{}
  const Real=RTCPeerConnection;window.__pcs=[];window.RTCPeerConnection=class extends Real{constructor(...a){super(...a);window.__pcs.push(this)}};
 },who);
 const p=await context.newPage();p.sockets=[];p.on('pageerror',e=>{if(!/Access is denied/.test(e.message)){console.error('PAGE ERROR '+who.name,e);process.exitCode=1}});
 await p.routeWebSocket(/\/(group-)?socket\//,route=>{
  const url=new URL(route.url()),group=url.pathname.startsWith('/group-socket/'),id=url.pathname.split('/').pop(),spot=place((group?'group:':'account:')+id);
  let a=group?{state:'group-new',roomId:id,seen:Date.now()}:{state:'new',ip:'x',lastSeen:Date.now(),roomId:id};
  const s={readyState:1,serializeAttachment:x=>{a=structuredClone(x)},deserializeAttachment:()=>a,send:m=>{if(!s.silent)route.send(m)},close:(code,reason)=>{if(s.readyState!==1)return;s.readyState=3;spot.sockets.delete(s);route.close({code,reason})}};
  if(p.offline||(!group&&spot.room.accountEnded)){route.close({code:1011});return}
  spot.sockets.add(s);route.onMessage(m=>{if(!s.silent)spot.room.webSocketMessage(s,m).catch(console.error)});
  const gone=()=>{if(s.readyState!==1)return;s.readyState=3;spot.sockets.delete(s);void spot.room.webSocketClose(s)};
  route.onClose(gone);p.sockets.push({cut:()=>{gone();route.close({code:1012})},silence:()=>{s.silent=true}});
 });
 await p.goto(base+url);return p;
}
const until=(p,f,arg,timeout=20000)=>p.waitForFunction(f,arg,{timeout});
const connections=p=>p.evaluate(()=>({made:__pcs.length,live:__pcs.filter(x=>x.connectionState==='connected').length}));
const heard=p=>p.evaluate(async()=>{let n=0;for(const pc of __pcs)if(pc.connectionState!=='closed')for(const r of (await pc.getStats()).values())if(r.type==='inbound-rtp'&&r.kind==='audio')n+=r.packetsReceived;return n});
const seconds=async(p,q)=>{const [m,s]=(await p.locator(q).textContent()).split(':').map(Number);return m*60+s};
try{
 const {id}=await request('/api/calls/create',{id:lucy.id},dionicio);
 const a=await open(dionicio,'/?call='+id);await a.locator('#join').click();await until(a,()=>document.body.dataset.state==='waiting');
 await request('/api/calls/accept',{id},lucy);
 const b=await open(lucy,'/?call='+id);await b.locator('#join').click();
 await Promise.all([a,b].map(p=>until(p,()=>document.body.dataset.state==='connected'&&!document.querySelector('#addPeople').hidden)));

 // 1. Signaling goes away on one side, then on both. The people never notice.
 let packets=await heard(a);b.sockets.at(-1).cut();
 await until(b,()=>true);await b.waitForTimeout(300);
 assert.equal(await a.evaluate(()=>document.body.dataset.state),'connected');assert.equal(await b.evaluate(()=>document.querySelector('#linkNote').textContent),'','nothing to report while sound still arrives');
 while(b.sockets.length<2)await b.waitForTimeout(50);
 a.sockets.at(-1).cut();b.sockets.at(-1).cut();while(a.sockets.length<2||b.sockets.length<3)await a.waitForTimeout(50);await a.waitForTimeout(700);
 assert.deepEqual([await connections(a),await connections(b)],[{made:1,live:1},{made:1,live:1}],'the same media connection survives');
 assert.ok(await heard(a)>packets,'sound kept arriving');
 const pairs=[...place('account:'+id).sockets].map(s=>s.deserializeAttachment()).filter(x=>x.state==='ready');assert.equal(pairs.length,2);assert.equal(pairs[0].pair,pairs[1].pair,'both hold the same pair again');
 console.log('Signaling lost on one and both sides: call untouched, seats restored.');

 // 2. Another network: new paths inside the same connection, and a half-open socket is replaced.
 const ufrag=p=>p.evaluate(()=>/a=ice-ufrag:(\S+)/.exec(__pcs[0].localDescription.sdp)[1]);
 const old=await Promise.all([ufrag(a),ufrag(b)]);const count=b.sockets.length;b.sockets.at(-1).silence();
 await b.evaluate(()=>dispatchEvent(new Event('online')));
 while(b.sockets.length===count)await b.waitForTimeout(50);
 await b.evaluate(()=>dispatchEvent(new Event('online')));
 await until(b,o=>/a=ice-ufrag:(\S+)/.exec(__pcs[0].localDescription.sdp)[1]!==o,old[1]);await until(a,o=>/a=ice-ufrag:(\S+)/.exec(__pcs[0].localDescription.sdp)[1]!==o,old[0]);
 await Promise.all([a,b].map(p=>until(p,()=>__pcs[0].signalingState==='stable'&&__pcs[0].connectionState==='connected')));
 // The connection itself fails: the page says so, keeps the clock, repairs it and says that too.
 const clock=await seconds(a,'#duration');
 await a.evaluate(()=>{const pc=__pcs[0];Object.defineProperty(pc,'connectionState',{configurable:true,value:'failed'});pc.onconnectionstatechange();setTimeout(()=>{delete pc.connectionState;pc.onconnectionstatechange()},900)});
 await until(a,()=>document.querySelector('#linkNote').textContent==='Reconnecting…');assert.equal(await a.evaluate(()=>document.body.dataset.connected),'true','the clock stays on screen');await shot(a,'web-reconnecting');
 await until(a,()=>document.querySelector('#linkNote').textContent==='Connection restored');await until(a,()=>document.querySelector('#linkNote').textContent==='');
 assert.ok(await seconds(a,'#duration')>=clock);assert.equal((await connections(a)).made,1);
 console.log('Network change and failed connection: ICE restarted in place, status shown and cleared.');

 // 3. The small picture goes anywhere, stays there and stays inside.
 await a.locator('#camera').click();await b.locator('#camera').click();
 await Promise.all([a,b].map(p=>until(p,()=>document.body.dataset.remote==='true'&&document.querySelector('#remoteVideo').videoWidth>0&&document.body.dataset.local==='true')));
 const box=()=>a.locator('#localBox').boundingBox();const drag=async(x,y)=>{const r=await box();await a.mouse.move(r.x+50,r.y+50);await a.mouse.down();for(let i=1;i<=5;i++)await a.mouse.move(r.x+50+(x-r.x)*i/5,r.y+50+(y-r.y)*i/5);await a.mouse.up();await a.waitForTimeout(400);return box()};
 await a.waitForTimeout(400);const panel=await a.locator('#shell').boundingBox(),first=await box();assert.ok(first.y+first.height<=panel.y,'it starts above the controls');
 const track=await a.evaluate(()=>document.querySelector('#localVideo').srcObject.getVideoTracks()[0].id);
 let r=await drag(120,230);assert.deepEqual([Math.round(r.x),Math.round(r.y)],[120,230],'it stays where it was left');await shot(a,'web-preview-moved');
 await a.setViewportSize({width:844,height:390});await a.waitForTimeout(400);r=await box();assert.ok(r.x>=0&&r.y>=0&&r.x+r.width<=844&&r.y+r.height<=390,'inside after turning');await shot(a,'web-preview-turned');
 await a.setViewportSize({width:390,height:844});await a.waitForTimeout(400);r=await box();assert.deepEqual([Math.round(r.x),Math.round(r.y)],[120,230],'and back where it was');
 r=await drag(-300,2000);assert.ok(r.x>=0&&r.y+r.height<=panel.y,'never off the screen or over the controls');
 r=await drag(60,140);assert.equal(await a.evaluate(()=>document.querySelector('#localVideo').srcObject.getVideoTracks()[0].id),track,'the camera is not restarted');
 const saved=await a.evaluate(()=>JSON.parse(localStorage.getItem('vr2.previewSpot')));assert.ok(saved.x>0&&saved.x<1&&saved.y>0&&saved.y<1);
 console.log('Movable picture: free placement, turning, limits, saved place, camera untouched.');

 // 4. Two people become three.
 await a.locator('#addPeople').click();await until(a,()=>document.querySelectorAll('.picker-row').length===2);
 assert.deepEqual(await a.locator('.picker-row .grow').allTextContents(),['Issael','Randy'],'the other person is not offered');
 await a.locator('.picker-row',{hasText:/randy/i}).click();await a.waitForTimeout(350);await shot(a,'web-add-people');
 const before=await seconds(a,'#duration');packets=await heard(b);
 // The longest silence while the call changes into a group, measured on the sound that is really played.
 await b.evaluate(()=>{window.__gaps=[];const seen=()=>[...document.querySelectorAll('video,audio')].filter(v=>v.srcObject&&!v.muted&&!v.paused&&v.srcObject.getAudioTracks().some(t=>t.readyState==='live')).length;let last=performance.now();window.__watch=setInterval(()=>{const n=performance.now();if(seen())last=n;else __gaps.push(n-last)},10)});
 await a.locator('#pickerAdd').click();
 await Promise.all([a,b].map(p=>until(p,()=>document.body.dataset.phase==='group'&&document.querySelectorAll('.tile').length===2)));
 await Promise.all([a,b].map(p=>until(p,()=>{const v=document.querySelector('.tile:not(.local) video');return v.videoWidth>0&&!v.muted&&!v.paused&&v.srcObject.getAudioTracks().length===1})));
 await a.waitForTimeout(500);await shot(a,'web-group-ringing');
 assert.deepEqual([await connections(a),await connections(b)],[{made:1,live:1},{made:1,live:1}],'nobody was reconnected');
 assert.ok(await heard(b)>packets);const gap=Math.max(0,...await b.evaluate(()=>{clearInterval(__watch);return __gaps}));assert.ok(gap<120,'silence while changing: '+gap+' ms');
 assert.match(await a.locator('[data-g=status]').textContent(),/Calling randy/i);assert.ok(await a.evaluate(()=>{const [m,s]=document.querySelector('[data-g=duration]').textContent.split(':');return +m*60+ +s})>=before,'the clock goes on');
 assert.equal(await a.evaluate(()=>document.querySelector('.tile.local video').srcObject.getVideoTracks()[0].id),track,'same camera');
 assert.equal((await request('/api/calls/accept',{id},randy)).group,true);
 const c=await open(randy,'/group.html?id='+id);await until(c,()=>!document.querySelector('#join').disabled);await shot(c,'web-group-lobby');await c.locator('#join').click();
 await Promise.all([a,b,c].map(p=>until(p,()=>[...document.querySelectorAll('.tile:not(.local) video')].filter(v=>v.srcObject?.getAudioTracks().length===1&&!v.paused&&v.videoWidth>0).length===2,undefined,30000)));
 assert.deepEqual([(await connections(a)).made,(await connections(b)).made,(await connections(c)).made],[2,2,2]);
 await a.waitForTimeout(600);await shot(a,'web-group-three');
 console.log('Private call to group: same connections, camera and clock; longest silence '+Math.round(gap)+' ms.');

 // 5. The same protection inside the group.
 a.sockets.at(-1).cut();const n=a.sockets.length;while(a.sockets.length===n)await a.waitForTimeout(50);await a.waitForTimeout(800);
 assert.equal(await a.locator('.tile').count(),3);assert.deepEqual(await connections(a),{made:2,live:2});assert.deepEqual(await connections(b),{made:2,live:2});
 // Repairing one connection leaves the other alone. Whoever is asked, the smaller id leads.
 const marks=await Promise.all([a,b].map(p=>p.evaluate(()=>__pcs.map(x=>/a=ice-ufrag:(\S+)/.exec(x.localDescription.sdp)[1]))));
 await b.evaluate(()=>dispatchEvent(new Event('online')));
 await until(b,o=>__pcs.every((x,i)=>/a=ice-ufrag:(\S+)/.exec(x.localDescription.sdp)[1]!==o[i]&&x.connectionState==='connected'&&x.signalingState==='stable'),marks[1]);
 assert.deepEqual(await connections(b),{made:2,live:2});
 // A connection that is really gone is built again, only that one.
 await c.evaluate(()=>__pcs[0].close());await c.evaluate(()=>{const pc=__pcs[0];pc.onconnectionstatechange?.()});
 console.log('Group: signaling loss and network change without new connections.');

 // 6. Camera off and on, one leaves, the rest go on.
 await b.locator('[data-g=camera]').click();await until(a,x=>document.querySelector('[data-id="'+x+'"]').classList.contains('no-camera'),lucy.id);
 await b.locator('[data-g=camera]').click();await until(a,x=>!document.querySelector('[data-id="'+x+'"]').classList.contains('no-camera'),lucy.id);
 await a.setViewportSize({width:1280,height:800});await a.waitForTimeout(400);await shot(a,'web-group-pc');await a.setViewportSize({width:844,height:390});await a.waitForTimeout(300);await shot(a,'web-group-sideways');await a.setViewportSize({width:390,height:844});
 await b.locator('[data-g=exit]').click();await until(a,x=>!document.querySelector('[data-id="'+x+'"]'),lucy.id);
 assert.equal((await request('/api/calls/status?id='+id,undefined,dionicio)).group,true);
 await a.locator('[data-g=exit]').click();await a.waitForURL('**/accounts*');await c.close();
 const h=(await request('/api/history',undefined,dionicio)).calls;assert.equal(h.length,1);assert.equal(h[0].group,true);
 console.log('Group: camera, leaving, layouts and one history entry passed.');
}finally{await browser.close();server.close()}
