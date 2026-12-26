// Optional development smoke test. Requires Playwright and Chromium.
import {createRequire} from 'node:module';
const {chromium}=createRequire(process.env.PLAYWRIGHT_FROM||import.meta.url)('playwright');
import {Room} from '../worker.js';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';
const server=createServer(async(req,res)=>{
 try{const path=new URL(req.url,'http://localhost').pathname;
 const data=await readFile(new URL('../public'+(path==='/'?'/index.html':path),import.meta.url));
 const mime=path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':path.endsWith('.svg')?'image/svg+xml':path.endsWith('.png')?'image/png':path.endsWith('.json')?'application/json':'text/html';
 res.writeHead(200,{'Content-Type':mime});res.end(data)}
 catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const base='http://127.0.0.1:'+server.address().port;
const sockets=new Set(),room=new Room({getWebSockets:()=>[...sockets]},{ROOM_PASSWORD:'test-only'});
const browser=await chromium.launch({...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{}),headless:true,args:['--no-sandbox','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']});
async function page(ios=false){
 const context=await browser.newContext({permissions:['microphone','camera'],locale:'en-US',viewport:{width:390,height:844},...(ios?{userAgent:'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Safari/604.1'}:{})});
 const p=await context.newPage();p.on('pageerror',e=>console.error('PAGE ERROR',e));
 await p.routeWebSocket('**/socket',route=>{
  let a={state:'new',ip:'127.0.0.1'};
  const s={readyState:1,serializeAttachment:x=>a=x,deserializeAttachment:()=>a,send:m=>route.send(m),close:(code,reason)=>{if(s.readyState!==1)return;s.readyState=3;sockets.delete(s);route.close({code,reason})}};
  sockets.add(s);route.onMessage(m=>room.webSocketMessage(s,m).catch(console.error));
  route.onClose(()=>{s.readyState=3;sockets.delete(s);room.webSocketClose(s)});
 });
 await p.goto(base+'/?room=1');return p
}
async function join(p,password='test-only'){
 await p.locator('#password').fill(password);await p.locator('#join').click();
}
async function state(p,s){await p.waitForFunction(v=>document.querySelector('#dot').dataset.state===v,s,{timeout:25000})}
try{
 const p1=await page(),p2=await page(true);
 await join(p1);await state(p1,'waiting');await join(p2);await Promise.all([state(p1,'connected'),state(p2,'connected')]);
 await p1.waitForFunction(()=>document.querySelector('#rtt').textContent!=='—');
 await p1.waitForFunction(()=>document.querySelector('#engineBadge').textContent==='PCM active',{},{timeout:15000});
 await p2.waitForFunction(()=>document.querySelector('#engineBadge').textContent==='PCM active',{},{timeout:15000});
 await p1.locator('#camera').evaluate(el=>el.click());
 await p2.waitForFunction(()=>document.body.dataset.remote==='true',{},{timeout:15000});
 await p2.waitForFunction(()=>document.querySelector('#remoteVideo').videoWidth>0,{},{timeout:15000});
 await Promise.all([p1,p2].map(p=>p.waitForFunction(()=>document.querySelector('#engineBadge').textContent==='Opus',{},{timeout:15000})));
 await p2.waitForFunction(()=>{const v=document.querySelector('#remoteVideo'),a=document.querySelector('#remote');return v.srcObject?.getAudioTracks().length===1&&v.srcObject?.getVideoTracks().length===1&&!v.muted&&a.srcObject===null},{},{timeout:15000});
 await p1.waitForFunction(()=>{const settings=document.querySelector('#localVideo').srcObject?.getVideoTracks()[0]?.getSettings();return settings?.frameRate>0&&settings.frameRate<=30},{},{timeout:15000});
 console.log('PCM-to-video switch: one unmuted A/V stream, Opus and iPhone-compatible capture ceiling.');
 await p1.locator('#camera').evaluate(el=>el.click());
 await p2.waitForFunction(()=>document.body.dataset.remote==='false'&&document.querySelector('#remote').srcObject?.getAudioTracks().length===1&&document.querySelector('#remoteVideo').srcObject===null,{},{timeout:15000});
 assert.equal(await p2.locator('#engineBadge').textContent(),'Opus');
 console.log('Camera off: Opus remains active, audio-only playback restored.');
 console.log('Two-peer WebRTC connected:',await p1.locator('#rtt').textContent(),await p1.locator('#route').textContent());
 await p2.locator('#camera').evaluate(el=>el.click());
 await p1.waitForFunction(()=>{const v=document.querySelector('#remoteVideo');return v.videoWidth>0&&v.srcObject?.getAudioTracks().length===1&&v.srcObject?.getVideoTracks().length===1&&!v.muted},{},{timeout:15000});
 assert.equal(await p1.locator('#engineBadge').textContent(),'Opus');
 await p2.locator('#camera').evaluate(el=>el.click());
 await p1.waitForFunction(()=>document.body.dataset.remote==='false'&&document.querySelector('#remote').srcObject?.getAudioTracks().length===1,{},{timeout:15000});
 console.log('Video from both peers and audio-only restoration passed.');
 await p1.locator('#leave').evaluate(el=>el.click());await p2.locator('#leave').evaluate(el=>el.click());
}finally{await browser.close();server.close()}
