// Real Chromium WebRTC connections using the real group authorization and routing code.
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import {createRequire} from 'node:module';
import {DatabaseSync} from 'node:sqlite';
import {Accounts,Room} from '../worker.js';
const {chromium}=createRequire(process.env.PLAYWRIGHT_FROM||import.meta.url)('playwright');
const db=new DatabaseSync(':memory:');
const storage={sql:{exec(q,...args){const s=db.prepare(q),a=s.columns().length?s.all(...args):(s.run(...args),[]);return {toArray:()=>a}}}};
const env={ACCOUNT_PEPPER:'test-pepper-not-a-real-secret-0123456789'};
const accounts=new Accounts({storage},env);
env.ACCOUNTS={idFromName:x=>x,get:()=>({fetch:(url,opt)=>accounts.fetch(new Request(url,opt))})};
async function request(path,body,token){
 const res=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:{...(token?{Authorization:'Bearer '+token}:{})},...(body===undefined?{}:{body:JSON.stringify(body)})}));
 assert.equal(res.ok,true,await res.clone().text());return res.json();
}
const users=[];
for(const name of ['dionicio','lucy','randy','issael']){
 const device=crypto.randomUUID(),r=await request('/api/register',{username:name,password:'testPass123',deviceId:device,platform:'web'});
 users.push({device,token:r.token,id:r.user.id});
}
const owner=users[0];for(const u of users.slice(1)){await request('/api/friends/request',{id:u.id},owner.token);await request('/api/friends/respond',{id:owner.id,action:'accept'},u.token)}
const g=await request('/api/groups/create',{ids:users.slice(1).map(u=>u.id),video:true},owner.token);
for(const u of users.slice(1))await request('/api/calls/accept',{id:g.id},u.token);
const server=createServer(async(req,res)=>{
 try{
  const path=new URL(req.url,'http://localhost').pathname;
  if(path.startsWith('/api/')){
   const chunks=[];for await(const c of req)chunks.push(c);
   const r=await accounts.fetch(new Request('https://test'+req.url,{method:req.method,headers:req.headers,...(req.method==='POST'?{body:Buffer.concat(chunks)}:{})}));
   res.writeHead(r.status,Object.fromEntries(r.headers));res.end(await r.text());return;
  }
  const data=await readFile(new URL('../public'+(path==='/group'?'/group.html':path),import.meta.url));res.writeHead(200,{'Content-Type':path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':'text/html'});res.end(data);
 }catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));const base='http://127.0.0.1:'+server.address().port;
const sockets=new Set(),room=new Room({getWebSockets:()=>[...sockets]},env);
const browser=await chromium.launch({...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{}),headless:true,args:['--no-sandbox','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']});
try{
 const pages=[];
 for(const u of users){
  const context=await browser.newContext({permissions:['microphone','camera'],viewport:{width:390,height:844}});
  await context.addInitScript(({token,device})=>{localStorage.setItem('ct.token',token);localStorage.setItem('vr2.browserId',JSON.stringify(device))},u);
  const p=await context.newPage();p.on('pageerror',e=>console.error('GROUP PAGE ERROR',e));
  await p.routeWebSocket('**/group-socket/**',route=>{
   let a={state:'group-new',roomId:g.id,seen:Date.now()};
   const s={readyState:1,serializeAttachment:x=>a=x,deserializeAttachment:()=>a,send:m=>route.send(m),close:(code,reason)=>{if(s.readyState!==1)return;s.readyState=3;sockets.delete(s);route.close({code,reason})}};
   sockets.add(s);route.onMessage(m=>room.webSocketMessage(s,m).catch(console.error));
   route.onClose(()=>{s.readyState=3;sockets.delete(s);room.webSocketClose(s)});
  });
  await p.goto(base+'/group.html?id='+g.id);await p.waitForFunction(()=>document.querySelector('#title').textContent==='Group video call');
  await p.locator('#join').click();await p.waitForFunction(()=>document.querySelector('#tiles .local'));pages.push(p);
 }
 await Promise.all(pages.map(p=>p.waitForFunction(()=>[...document.querySelectorAll('.tile:not(.local) video')].filter(v=>v.srcObject?.getAudioTracks().length===1&&v.srcObject?.getVideoTracks().length===1&&v.videoWidth>0&&!v.muted).length===3,{}, {timeout:60000})));
 await pages[0].locator('#mute').click();assert.equal(await pages[0].locator('#mute').getAttribute('aria-pressed'),'true');
 await pages[0].locator('#camera').click();
 await pages[1].waitForFunction(id=>document.querySelector('[data-id="'+id+'"]').classList.contains('no-camera'),owner.id);
 await pages[3].locator('#exit').click();
 await Promise.all(pages.slice(0,3).map(p=>p.waitForFunction(()=>document.querySelectorAll('.tile').length===3)));
 console.log('Four browser group mesh: 12 remote A/V streams, mute, camera status, one participant leaving without ending group passed.');
}finally{await browser.close();server.close()}
