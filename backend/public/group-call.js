// A group call: up to four people, each connected directly to the others. No server carries media.
//
// It opens in two ways: from an invitation (group.js), or in the middle of a private call (app.js). In the
// second case it adopts the connection the two people already have, so nobody hears an interruption.
//
// Every connection between two people has a session id. Losing the signaling socket never closes a
// connection: both sides say which session they still hold when they come back, and carry on with it.
import {Recovery,signalDelay} from './recovery.js?v=100';
import {capSender,preferCodec} from './media.js?v=31';
import {createPhotos} from './photos.js?v=110';
import {createPicker} from './people-picker.js?v=100';

const TEXT={
 en:{voice:'Group voice call',video:'Group video call',ready:'Ready to join',introVideo:'Join with your microphone and camera.',introVoice:'Join with your microphone.',join:'Join group',signIn:'Sign in to join this call',connecting:'Connecting…',connected:'Connected',reconnecting:'Reconnecting…',restored:'Connection restored',lost:'Connection lost',waiting:'Waiting for the others…',ringing:'Calling',everyoneLeft:'Everyone has left the call',you:'you',camera:'Camera',mute:'Mute',unmute:'Unmute',add:'Add',addTitle:'Add people',end:'Leave',sound:'Sound',play:'Tap to hear audio',flip:'Flip camera',mic:'Microphone unavailable. Check permissions and try again.',cameraFail:'Camera unavailable or permission denied.',full:'Group calls have room for four people.',declined:'declined',missed:'did not answer',left:'left',joining:'Joining…',unavailable:'Group unavailable',people:'people'},
 es:{voice:'Llamada grupal de voz',video:'Videollamada grupal',ready:'Listo para entrar',introVideo:'Entra con tu micrófono y tu cámara.',introVoice:'Entra con tu micrófono.',join:'Entrar al grupo',signIn:'Inicia sesión para entrar a esta llamada',connecting:'Conectando…',connected:'Conectados',reconnecting:'Reconectando…',restored:'Conexión restablecida',lost:'Se perdió la conexión',waiting:'Esperando a los demás…',ringing:'Llamando a',everyoneLeft:'Todos salieron de la llamada',you:'tú',camera:'Cámara',mute:'Silenciar',unmute:'Activar',add:'Añadir',addTitle:'Añadir personas',end:'Salir',sound:'Sonido',play:'Toca para escuchar',flip:'Girar cámara',mic:'Micrófono no disponible. Revisa los permisos e intenta de nuevo.',cameraFail:'Cámara no disponible o permiso denegado.',full:'Las llamadas grupales son de hasta cuatro personas.',declined:'rechazó la llamada',missed:'no contestó',left:'salió',joining:'Entrando…',unavailable:'Grupo no disponible',people:'personas'}
};
const MARKUP=`<div class="g-top"><div class="g-who"><h1 data-g="title"></h1><p><span data-g="status" role="status" aria-live="polite"></span><span data-g="duration" role="timer" hidden></span></p></div></div>
<section data-g="lobby" class="g-lobby" hidden><p data-g="intro"></p><button type="button" class="pill wide" data-g="join" disabled></button></section>
<section data-g="tiles" class="g-tiles"></section>
<button type="button" class="pill small light i-sound" data-g="sound" hidden></button>
<div class="g-controls" data-g="controls" hidden><button type="button" class="control g-sound" data-g="output" aria-haspopup="dialog" hidden></button><button type="button" class="control g-camera" data-g="camera" aria-pressed="false"></button><button type="button" class="control g-mic" data-g="mute" aria-pressed="false"></button><button type="button" class="control g-add" data-g="invite" aria-haspopup="dialog"></button><button type="button" class="control g-end" data-g="exit"></button></div>`;
const LIMIT=4,WAITING=['invited','accepted'],ICE=[{urls:['stun:stun.cloudflare.com:3478']}];
const ALONE_MS=15000,LOST_MS=60000,NOTE_MS=2500;
export const nameOf=p=>p?.displayName||(p?.username||'').replace(/^./,c=>c.toUpperCase());

export function createGroupCall(root,{id,token,deviceId,lang='en',ids=false,photos=createPhotos(()=>token),onSound=null,sinkId='',onEnd=()=>{}}){
 const text=TEXT[lang]||TEXT.en,t=k=>text[k]||k;
 root.innerHTML=MARKUP;
 const part=Object.fromEntries([...root.querySelectorAll('[data-g]')].map(e=>[e.dataset.g,e]));
 if(ids)for(const [k,e] of Object.entries(part))e.id=k;
 for(const [k,label] of [['join','join'],['sound','play'],['output','sound'],['camera','camera'],['mute','mute'],['invite','add'],['exit','end']])part[k].textContent=t(label);
 part.tiles.setAttribute('aria-label',t('people'));part.output.hidden=!onSound;
 let info=null,self=null,members=[],audio=null,videoTrack=null,facing='user',muted=false,busyCamera=false,photoOf={};
 let ws=null,ready=false,stopped=false,running=false,retry=0,attempt=0,lastPong=0,pingAt=0,probe=0,reported=false,started=0,serial=Promise.resolve();
 let note='',noteUntil=0,aloneSince=0,lostSince=0,clock=0,orphan=null;
 const peers=new Map(),speaking=new Map();
 const auth=()=>({token,deviceId});
 const send=m=>{if(ws?.readyState===1)try{ws.send(JSON.stringify(m))}catch{}};
 async function api(path,body,keepalive=false){
  const r=await fetch('/api/'+path,{method:body===undefined?'GET':'POST',headers:{Authorization:'Bearer '+token,...(body===undefined?{}:{'Content-Type':'application/json'})},...(body===undefined?{}:{body:JSON.stringify(body)}),keepalive,cache:'no-store'});
  const v=await r.json();if(!r.ok)throw Error(v.error||t('unavailable'));return v;
 }
 const picker=createPicker({parent:root,photos,lang,friends:async()=>(await api('friends')).friends});

 // --- What is on screen
 function say(key,ms=0){note=key;noteUntil=ms?Date.now()+ms:0;paint()}
 function paint(){
  const now=Date.now();if(noteUntil&&now>noteUntil){note='';noteUntil=0}
  const list=[...peers.values()],waiting=members.filter(m=>WAITING.includes(m.status)&&m.id!==self?.id&&!peers.has(m.id));
  const broken=running&&started&&(list.some(p=>p.wasUp&&!p.up)||(!ready&&!list.some(p=>p.up)));
  const line=broken?t('reconnecting'):note?(t(note)):!running?(info?t('ready'):''):list.some(p=>p.up)?(waiting.length?t('ringing')+' '+waiting.map(nameOf).join(', ')+'…':t('connected')):waiting.length?t('ringing')+' '+waiting.map(nameOf).join(', ')+'…':list.length?t('connecting'):t('waiting');
  if(part.status.textContent!==line)part.status.textContent=line;
  root.dataset.link=broken?'reconnecting':note==='restored'?'restored':'';
  part.duration.hidden=!started;
  if(started){const s=Math.floor((now-started)/1000);part.duration.textContent=(s>=3600?String(Math.floor(s/3600)).padStart(2,'0')+':':'')+String(Math.floor(s/60)%60).padStart(2,'0')+':'+String(s%60).padStart(2,'0')}
  for(const p of list){const state=p.up?'':p.wasUp?t('reconnecting'):t('joining');if(p.view.s.textContent!==state)p.view.s.textContent=state;p.view.e.classList.toggle('waiting',!p.up)}
  part.invite.disabled=taken()>=LIMIT;
 }
 const taken=()=>Math.max(peers.size+1,members.filter(m=>m.status==='joined'||WAITING.includes(m.status)).length);
 function layout(){part.tiles.dataset.count=String(part.tiles.childElementCount)}
 function tile(p,stream,mine=false){
  const e=document.createElement('article');e.className='tile no-camera'+(mine?' local':'');e.dataset.id=p.id;
  const face=document.createElement('strong');face.className='avatar';face.setAttribute('aria-hidden','true');face.textContent=nameOf(p).charAt(0).toUpperCase()||'?';
  const v=document.createElement('video');v.autoplay=true;v.playsInline=true;v.muted=mine;v.srcObject=stream;
  const n=document.createElement('span');n.className='g-name';n.textContent=nameOf(p)+(mine?' ('+t('you')+')':'');
  const s=document.createElement('em');s.className='g-state';
  e.append(face,v,n,s);part.tiles.append(e);
  if(photoOf[p.id])photos.cover(face,p.id,photoOf[p.id]);
  if(sinkId&&!mine)v.setSinkId?.(sinkId).catch(()=>{});
  layout();return {e,v,n,s,face};
 }
 function play(v){return v.play().catch(()=>{part.sound.hidden=false})}
 function localTile(){
  const existing=part.tiles.querySelector('.local');
  const e=existing||tile(self,null,true).e,v=e.querySelector('video');
  if(!existing&&navigator.mediaDevices&&matchMedia('(pointer:coarse)').matches){const b=document.createElement('button');b.type='button';b.className='round glass i-flip';b.setAttribute('aria-label',t('flip'));b.onclick=()=>void setCamera(true,true);e.append(b)}
  e.classList.toggle('no-camera',!videoTrack);e.classList.toggle('mirror',facing==='user');
  const shown=v.srcObject?.getVideoTracks()[0]||null;
  if(shown!==videoTrack){v.srcObject=videoTrack?new MediaStream([videoTrack]):null;if(videoTrack)void play(v)}
 }
 function setMembers(list){
  if(!Array.isArray(list))return;
  // Say once when somebody declined or did not answer.
  for(const m of list){const old=members.find(x=>x.id===m.id);if(old&&WAITING.includes(old.status)&&['declined','missed'].includes(m.status))say(nameOf(m)+' '+t(m.status),4000)}
  members=list;paint();
 }

 // --- One connection per person
 const elected=p=>self&&self.id<p.id;
 const negotiated=p=>!!p.pc&&p.pc.signalingState!=='closed'&&!!p.pc.currentRemoteDescription;
 function ensure(profile){
  let p=peers.get(profile.id);
  if(!p){p={id:profile.id,pc:null,session:undefined,candidates:[],video:null,recovery:new Recovery(),up:false,wasUp:false,away:false,restartAt:0,view:tile(profile,null)};peers.set(p.id,p)}
  p.profile=profile;p.v=profile.v||1;p.view.n.textContent=nameOf(profile);aloneSince=0;return p;
 }
 function release(pc){if(!pc)return;pc.onicecandidate=pc.ontrack=pc.onconnectionstatechange=pc.oniceconnectionstatechange=null;pc.close()}
 function remove(key){const p=peers.get(key);if(!p)return;peers.delete(key);speaking.delete(key);release(p.pc);p.pc=null;p.view.v.srcObject=null;p.view.e.remove();layout();paint()}
 function showCamera(p,on){p.camera=on;p.view.e.classList.toggle('no-camera',!on)}
 function wire(p){
  const pc=p.pc,remote=p.remote,mine=()=>!stopped&&p.pc===pc&&peers.get(p.id)===p;
  pc.onicecandidate=e=>{if(e.candidate&&mine())send({type:'ice',to:p.id,session:p.session,candidate:e.candidate.toJSON()})};
  pc.ontrack=e=>{
   if(!mine())return;const track=e.track;
   for(const old of remote.getTracks())if(old.kind===track.kind&&old!==track)remote.removeTrack(old);
   if(!remote.getTracks().includes(track))remote.addTrack(track);
   if(track.kind==='video'){
    // Older apps never say that their camera is off, so the picture itself decides for them.
    const follow=()=>{if(mine()&&(track.muted?p.camera!==true:p.camera!==false))p.view.e.classList.toggle('no-camera',track.muted)};
    track.onmute=()=>{if(mine()&&p.up)p.view.e.classList.add('no-camera')};track.onunmute=follow;follow();
   }
   void play(p.view.v);
  };
  const check=()=>{
   if(!mine())return;const s=pc.connectionState,ice=pc.iceConnectionState;
   if(s==='connected'||(!s&&['connected','completed'].includes(ice))){
    const back=!p.up&&p.wasUp;p.up=true;p.recovery.healthy();
    if(back&&![...peers.values()].some(x=>x.wasUp&&!x.up))say('restored',NOTE_MS);
    p.wasUp=true;started||=Date.now();lostSince=0;report();send({type:'media',to:p.id,camera:!!videoTrack});tuneSenders();
   }else if(s==='failed'||ice==='failed'){p.up=false;p.recovery.broken(Date.now(),true);queueMicrotask(step)}
   else if(s==='disconnected'||ice==='disconnected'){p.up=false;p.recovery.broken(Date.now())}
   paint();
  };
  pc.onconnectionstatechange=pc.oniceconnectionstatechange=check;check();
 }
 function open(p,session){
  release(p.pc);p.candidates=[];p.video=null;p.up=false;p.session=session;p.remote=new MediaStream();p.view.v.srcObject=p.remote;
  p.pc=new RTCPeerConnection({iceServers:ICE});
  for(const track of audio.getAudioTracks())p.pc.addTrack(track,audio);
  p.recovery.begin(Date.now());wire(p);
 }
 async function offer(p,fresh){
  if(fresh){
   open(p,p.v===2?crypto.randomUUID():undefined);
   // A picture line from the start lets anyone turn on the camera later without negotiating again.
   if(p.v===2||info?.video||videoTrack){p.video=p.pc.addTransceiver('video',{direction:'sendrecv',streams:[audio]});preferCodec(p.video,'video','H264');if(videoTrack)await p.video.sender.replaceTrack(videoTrack).catch(()=>{})}
  }
  const pc=p.pc,d=await pc.createOffer(fresh?{}:{iceRestart:true});if(p.pc!==pc)return;
  await pc.setLocalDescription(d);if(p.pc!==pc)return;
  p.offeredOn=ws;send({type:'offer',to:p.id,session:p.session,sdp:pc.localDescription.toJSON()});
 }
 function tuneSenders(){
  // Everyone sends one copy to each other person, so each copy gets smaller as the group grows.
  const rate=[2_500_000,2_500_000,1_800_000,1_200_000][Math.min(3,peers.size)];
  for(const p of peers.values()){
   if(p.video&&videoTrack)void capSender(p.video.sender,rate,30,'balanced');
   const sound=p.pc?.getSenders().find(s=>s.track?.kind==='audio');if(sound&&p.rate!==96000){p.rate=96000;void capSender(sound,96000)}
  }
 }
 async function restart(p){if(Date.now()-p.restartAt<3000)return;p.restartAt=Date.now();await offer(p,false)}
 const rebuild=p=>elected(p)?offer(p,true):send({type:'renew',to:p.id,session:p.session||crypto.randomUUID()});
 function step(){
  if(stopped||!running)return;const now=Date.now();
  for(const p of [...peers.values()]){
   const s=p.recovery.step(now,ready&&!p.away);
   if(s==='wait')continue;
   if(s==='lost'){remove(p.id);say('lost',4000);continue}
   // An older app only knows how to start over, which it does when we join again.
   const work=p.v!==2?rejoin():s==='restart'&&negotiated(p)?(elected(p)?restart(p):send({type:'restart',to:p.id,session:p.session})):rebuild(p);
   Promise.resolve(work).catch(()=>{});
  }
  const waiting=members.some(m=>WAITING.includes(m.status)&&m.id!==self?.id);
  if(self&&ready&&!peers.size&&!waiting){aloneSince||=now;if(now-aloneSince>ALONE_MS)return finish('callEnded')}else aloneSince=0;
  if(!ready&&![...peers.values()].some(p=>p.up)){lostSince||=now;if(now-lostSince>LOST_MS)return finish('connectionLost')}else lostSince=0;
  if(ws?.readyState===1&&ready){
   if(now-lastPong>65000&&document.visibilityState==='visible')return dropped(ws);
   if(now-pingAt>25000){pingAt=now;send({type:'ping',...auth()})}
  }
  paint();
 }

 // --- Signaling
 function report(){if(!reported&&ready&&started){reported=true;send({type:'connected',...auth()})}}
 async function receive(m){
  if(stopped)return;
  if(m.type==='pong'){lastPong=Date.now();return}
  if(m.type==='error'){
   if(m.code==='expired'){dropped(ws);return}
   finish(({replaced:'replaced',transferred:'replaced',deviceBusy:'deviceBusy',full:'full',ended:'callEnded'})[m.code]||'accountInvalid',false);return;
  }
  if(m.type==='joined'){
   self=m.self;ready=true;attempt=0;reported=false;lastPong=pingAt=Date.now();info=info||{video:!!m.video};if(!part.title.textContent)title(!!m.video);
   setMembers(m.members);localTile();
   if(orphan){
    // The private call became a group while we were reconnecting: the other person is whoever was in it too.
    const other=(m.members||[]).find(x=>x.origin&&x.id!==self.id);if(other)adoptPeer(other,orphan);else release(orphan.pc);orphan=null;
   }
   const here=new Set(m.peers.map(p=>p.id));
   for(const profile of m.peers){
    const known=peers.get(profile.id),p=ensure(profile);p.away=false;
    if(p.v===2&&known&&negotiated(p)){send({type:'resume',to:p.id,session:p.session});if(!p.up)p.recovery.networkChanged(Date.now())}
    else await offer(p,true);
   }
   for(const p of [...peers.values()])if(!here.has(p.id)){if(p.v===2)p.away=true;else remove(p.id)}
   report();paint();return;
  }
  if(m.type==='roster'){setMembers(m.members);return}
  if(m.type==='peer'){
   const known=peers.get(m.peer.id),keep=known&&known.v===2&&m.peer.v===2&&negotiated(known),p=ensure(m.peer);p.away=false;
   // They send the offer, or say which connection they still have.
   if(!keep){release(p.pc);p.pc=null;p.session=undefined;p.up=false;p.recovery.begin(Date.now())}
   paint();return;
  }
  if(m.type==='left'){const p=peers.get(m.id);if(p){remove(m.id);say(nameOf(p.profile)+' '+t('left'),3000)}return}
  if(m.type==='away'){const p=peers.get(m.id);if(p)p.away=true;return}
  if(m.type==='profile'){const p=peers.get(m.peer.id);if(p){p.profile={...p.profile,...m.peer};p.view.n.textContent=nameOf(m.peer)}return}
  const p=peers.get(m.from);if(!p)return;p.away=false;
  if(m.type==='media'){showCamera(p,!!m.camera);return}
  if(m.type==='resume'){if(p.pc&&p.session===m.session){if(!p.up)p.recovery.networkChanged(Date.now())}else send({type:'renew',to:p.id,session:m.session});return}
  if(m.type==='renew'){await offer(p,true);return}
  if(m.type==='restart'){if(p.session===m.session&&negotiated(p))await restart(p);else await offer(p,true);return}
  const same=!!p.pc&&(p.v!==2||p.session===m.session);
  if(m.type==='ice'){if(!same)return;if(p.pc.remoteDescription)await p.pc.addIceCandidate(m.candidate).catch(()=>{});else p.candidates.push(m.candidate);return}
  if(m.type==='answer'){if(!same||p.pc.signalingState!=='have-local-offer')return;await p.pc.setRemoteDescription(m.sdp);await settle(p);return}
  if(m.type==='offer'){
   // Both offered at once: the one with the smaller id leads, unless our offer never reached the server.
   const collision=p.pc?.signalingState==='have-local-offer';
   if(collision&&elected(p)&&p.offeredOn===ws)return;
   if(p.v!==2||!same||!p.pc)open(p,m.session);
   else if(collision)await p.pc.setLocalDescription({type:'rollback'});
   const pc=p.pc;await pc.setRemoteDescription(m.sdp);if(p.pc!==pc)return;
   p.video=pc.getTransceivers().find(x=>x.receiver.track.kind==='video'&&x.mid!==null)||null;
   if(p.video){p.video.direction='sendrecv';try{p.video.sender.setStreams(audio)}catch{}if(videoTrack&&p.video.sender.track!==videoTrack)await p.video.sender.replaceTrack(videoTrack).catch(()=>{})}
   await settle(p);await pc.setLocalDescription(await pc.createAnswer());if(p.pc!==pc)return;
   send({type:'answer',to:p.id,session:p.session,sdp:pc.localDescription.toJSON()});
  }
 }
 async function settle(p){for(const c of p.candidates.splice(0))await p.pc.addIceCandidate(c).catch(()=>{})}
 function connect(){
  if(stopped||(ws&&ws.readyState<=1))return;clearTimeout(retry);serial=Promise.resolve();
  const socket=ws=new WebSocket(location.origin.replace(/^http/,'ws')+'/group-socket/'+id),late=setTimeout(()=>{if(ws===socket&&!ready)dropped(socket)},12000);
  socket.onopen=()=>{if(ws===socket)send({type:'join',...auth(),v:2})};
  socket.onmessage=e=>{serial=serial.then(async()=>{if(ws===socket)await receive(JSON.parse(e.data))}).catch(()=>{/* one bad step is repaired by the recovery rules */})};
  socket.onclose=()=>{clearTimeout(late);dropped(socket)};
 }
 // Only this socket is gone. The connections between people stay as they are.
 function dropped(socket){
  if(stopped||ws!==socket)return;ws=null;ready=false;socket.onclose=socket.onmessage=null;try{socket.close()}catch{}
  clearTimeout(retry);retry=setTimeout(connect,signalDelay(attempt++));paint();
 }
 function rejoin(){if(ws&&ready)dropped(ws)}
 function networkChanged(){
  if(stopped||!running)return;const now=Date.now();for(const p of peers.values())p.recovery.networkChanged(now);attempt=0;
  if(!ws){clearTimeout(retry);connect();return}
  if(ws.readyState!==1)return;
  // The old socket often looks open after a change of network; ask it.
  const socket=ws,asked=now;send({type:'ping',...auth()});clearTimeout(probe);
  probe=setTimeout(()=>{if(ws===socket&&lastPong<asked)dropped(socket)},3000);
 }
 const online=()=>networkChanged(),seen=()=>{if(document.visibilityState==='visible'){if(!ws)networkChanged();else if(running)send({type:'ping',...auth()});paint()}};
 const link=navigator.connection;let linkType=link?.type;const linkChange=()=>{if(link.type!==linkType){linkType=link.type;if(linkType!=='none')networkChanged()}};

 // --- Your own microphone and camera
 async function setCamera(on,flip=false){
  if(busyCamera||stopped)return;busyCamera=true;part.camera.disabled=true;
  try{
   const old=videoTrack;
   if(!on||flip){videoTrack=null;old?.stop();if(flip)facing=facing==='user'?'environment':'user'}
   if(on){
    const capture=await navigator.mediaDevices.getUserMedia({audio:false,video:camera()}),track=capture.getVideoTracks()[0];
    if(stopped){track?.stop();return}adoptCamera(track);
   }
  }catch{say('cameraFail',4000)}
  finally{
   for(const p of peers.values())if(p.video)await p.video.sender.replaceTrack(videoTrack).catch(()=>{});
   busyCamera=false;if(!stopped){showControls();localTile();tuneSenders();for(const to of peers.keys())send({type:'media',to,camera:!!videoTrack})}
  }
 }
 const camera=()=>({width:{ideal:1280},height:{ideal:720},frameRate:{ideal:30,max:30},facingMode:facing});
 function adoptCamera(track){videoTrack=track||null;if(track){try{track.contentHint='motion'}catch{}track.addEventListener('ended',()=>{if(videoTrack===track)void setCamera(false)})}}
 function showControls(){
  part.camera.disabled=busyCamera;part.camera.setAttribute('aria-pressed',String(!!videoTrack));
  part.mute.textContent=t(muted?'unmute':'mute');part.mute.setAttribute('aria-pressed',String(muted));
 }
 part.mute.onclick=()=>{muted=!muted;audio?.getAudioTracks().forEach(x=>x.enabled=!muted);showControls()};
 part.camera.onclick=()=>void setCamera(!videoTrack);
 part.sound.onclick=()=>{part.sound.hidden=true;for(const p of peers.values())void play(p.view.v)};
 part.output.onclick=()=>onSound?.();
 part.invite.onclick=()=>{
  const free=LIMIT-taken();if(free<=0){say('full',3000);return}
  picker.open({max:free,exclude:[self?.id,...members.filter(m=>m.status==='joined'||WAITING.includes(m.status)).map(m=>m.id)],send:async list=>{await api('groups/invite',{id,ids:list})}});
 };
 part.exit.onclick=()=>finish('left');

 // Who is talking is measured here from decoded sound and never sent anywhere.
 async function listen(){
  if(document.visibilityState!=='visible'||!peers.size)return;
  await Promise.all([...peers.entries()].map(async([key,p])=>{
   if(!p.up)return;const stats=await p.pc.getStats().catch(()=>null);if(!stats||peers.get(key)!==p)return;
   for(const r of stats.values()){
    if(r.type==='inbound-rtp'&&(r.kind==='audio'||r.mediaType==='audio')){
     let level=r.audioLevel;
     if(typeof level!=='number'&&typeof r.totalAudioEnergy==='number'){const prev=p.energy;p.energy=[r.totalAudioEnergy,r.totalSamplesDuration];if(prev&&r.totalSamplesDuration>prev[1])level=Math.sqrt(Math.max(0,(r.totalAudioEnergy-prev[0])/(r.totalSamplesDuration-prev[1])))}
     speaking.set(key,Number.isFinite(level)?level:0);
    }
    if(r.type==='media-source'&&r.kind==='audio'&&self&&typeof r.audioLevel==='number')speaking.set(self.id,muted?0:r.audioLevel);
   }
  }));
  if(stopped)return;let loudest='',level=.015;
  for(const [key,value] of speaking)if(value>level){level=value;loudest=key}
  for(const e of part.tiles.children)e.classList.toggle('speaking',e.dataset.id===loudest);
 }
 let beat=0;
 // A headset that is unplugged takes its microphone with it: carry on with the one that is left.
 function watchMic(track){track?.addEventListener('ended',async()=>{
  if(stopped||!audio?.getTracks().includes(track))return;
  try{
   const next=(await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true},video:false})).getAudioTracks()[0];
   if(stopped){next.stop();return}
   next.enabled=!muted;audio.removeTrack(track);audio.addTrack(next);watchMic(next);
   for(const p of peers.values())for(const s of p.pc?.getSenders()||[])if(s.track===track)await s.replaceTrack(next).catch(()=>{});
  }catch{finish('micLost')}
 })}
 function run(){
  running=true;watchMic(audio.getAudioTracks()[0]);part.lobby.hidden=true;part.controls.hidden=false;showControls();paint();
  clock=setInterval(()=>{step();if(!stopped&&++beat%2)void listen()},1000);connect();
  addEventListener('online',online);document.addEventListener('visibilitychange',seen);link?.addEventListener?.('change',linkChange);
  api('friends').then(r=>{for(const f of r.friends)if(f.photo){photoOf[f.id]=f.photo;const p=peers.get(f.id);if(p)photos.cover(p.view.face,f.id,f.photo)}}).catch(()=>{});
 }
 function title(video){part.title.textContent=t(video?'video':'voice')}
 function adoptPeer(profile,a){
  const p=ensure({...profile,v:2});p.pc=a.pc;p.session=a.session;p.remote=a.remote;p.wasUp=true;p.up=['connected','completed'].includes(a.pc.iceConnectionState);p.view.v.srcObject=a.remote;
  p.video=a.pc.getTransceivers().find(x=>x.receiver.track.kind==='video'&&x.mid!==null)||null;
  showCamera(p,!!a.camera);p.camera=!!a.camera;if(!p.up)p.recovery.broken(Date.now());
  wire(p);return play(p.view.v);
 }
 async function finish(reason='left',notify=true){
  if(stopped)return;stopped=true;clearTimeout(retry);clearTimeout(probe);clearInterval(clock);
  removeEventListener('online',online);document.removeEventListener('visibilitychange',seen);link?.removeEventListener?.('change',linkChange);
  if(notify){send({type:'leave',...auth()});if(running)void api('calls/end',{id},true).catch(()=>{})}
  const socket=ws;ws=null;if(socket){socket.onclose=socket.onmessage=null;socket.close()}
  picker.close();for(const key of [...peers.keys()])remove(key);release(orphan?.pc);orphan=null;
  audio?.getTracks().forEach(x=>x.stop());videoTrack?.stop();videoTrack=null;part.tiles.replaceChildren();part.controls.hidden=true;part.lobby.hidden=true;
  onEnd(reason);
 }
 return {
  finish,setOutput:async sink=>{sinkId=sink;for(const p of peers.values())await p.view.v.setSinkId?.(sink).catch(()=>{})},
  get active(){return running&&!stopped},
  // From an invitation: show what kind of call it is and wait for the person to join.
  async lobby(){
   part.lobby.hidden=false;
   try{info=await api('groups/info?id='+id);if(stopped)return;title(info.video);part.intro.textContent=t(info.video?'introVideo':'introVoice');members=info.members;part.join.disabled=false;paint()}
   catch(e){title(false);part.status.textContent=e.message;return}
   part.join.onclick=async()=>{
    part.join.disabled=true;const sound={echoCancellation:true,noiseSuppression:true,autoGainControl:true};
    try{
     const all=await navigator.mediaDevices.getUserMedia({audio:sound,video:info.video?camera():false}).catch(async e=>{if(!info.video)throw e;return navigator.mediaDevices.getUserMedia({audio:sound,video:false})});
     if(stopped){all.getTracks().forEach(x=>x.stop());return}
     audio=new MediaStream(all.getAudioTracks());adoptCamera(all.getVideoTracks()[0]);run();
    }catch{say('mic');part.join.disabled=false}
   };
  },
  // From a private call: keep its connection, microphone, camera, route and clock.
  adopt(a){
   info={video:!!a.videoCall};title(info.video);audio=a.audio;muted=a.muted;started=a.started||0;facing=a.facing||'user';adoptCamera(a.videoTrack);
   if(a.videoTrack)void a.videoTrack.applyConstraints({width:{ideal:1280},height:{ideal:720},frameRate:{ideal:30,max:30}}).catch(()=>{});
   let playing=Promise.resolve();
   if(a.pc&&a.self&&a.peer){self=a.self;playing=adoptPeer(a.peer,a);localTile()}
   else if(a.pc)orphan=a;
   run();return playing;
  }
 };
}
