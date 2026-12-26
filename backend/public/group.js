// Shared browser group engine (Safari, Chrome and the Android group-call surface).
const $=id=>document.getElementById(id),params=new URLSearchParams(location.search),id=params.get('id');
let token='',device='',native=false,info,local,ws,self,stopped=false,joining=false,muted=false,camera=false,timer,retry,rosterTimer,speakerTimer,attempt=0,connected=false,serial=Promise.resolve();
const peers=new Map(),names=new Map();
const speaking=new Map();
const status=x=>$('status').textContent=x;
const valid=x=>typeof x==='string'&&/^[0-9a-f-]{36}$/i.test(x);
const label=p=>p.displayName||p.username||'Participant';
const auth=()=>({token,deviceId:device});
async function api(path,body,keepalive=false){
 const r=await fetch('/api/'+path,{method:body===undefined?'GET':'POST',headers:{Authorization:'Bearer '+token,...(body===undefined?{}:{'Content-Type':'application/json'})},...(body===undefined?{}:{body:JSON.stringify(body)}),keepalive,cache:'no-store'});
 const v=await r.json();if(!r.ok)throw Error(v.error||'Group unavailable');return v;
}
async function init(config){
 if(token||!valid(id))return;
 token=config.token;device=config.deviceId;native=!!config.native;
 if(!token||!valid(device)){status('Sign in to join this call');$('join').disabled=true;return}
 try{info=await api('groups/info?id='+id);if(stopped)return;$('title').textContent=info.video?'Group video call':'Group voice call';$('camera').hidden=!info.video;$('intro').textContent=info.video?'Join with your microphone and camera.':'Join with your microphone.';roster(info)}
 catch(e){status(e.message);$('join').disabled=true}
}
window.ctGroupStart=init;
if(params.get('native')!=='1'){
 try{void init({token:localStorage.getItem('ct.token')||'',deviceId:JSON.parse(localStorage.getItem('vr2.browserId')||'null')})}catch{status('Sign in again')}
}
function roster(v){info=v;$('roster').textContent=v.members.map(p=>label(p)+' · '+({invited:'ringing',accepted:'joining',joined:'in call',left:'left',declined:'declined',missed:'no answer',cancelled:'cancelled'}[p.status]||p.status)).join('  •  ')}
function send(m){if(ws?.readyState===WebSocket.OPEN)ws.send(JSON.stringify(m))}
function tile(p,stream,isLocal=false){
 const e=document.createElement('article');e.className='tile no-camera'+(isLocal?' local':'');e.dataset.id=p.id;
 const initials=document.createElement('strong');initials.textContent=label(p).split(/\s+/).map(x=>x[0]).slice(0,2).join('').toUpperCase();
 const v=document.createElement('video');v.autoplay=true;v.playsInline=true;v.muted=isLocal;v.srcObject=stream;
 const n=document.createElement('span');n.textContent=label(p)+(isLocal?' (you)':'');e.append(initials,v,n);$('tiles').append(e);return {e,v,n};
}
function play(v){v.play().catch(()=>{$('sound').hidden=false})}
function closePeer(id){const p=peers.get(id);if(!p)return;peers.delete(id);speaking.delete(id);p.pc.onconnectionstatechange=null;p.pc.close();p.view.v.srcObject=null;p.view.e.remove()}
// RTP audioLevel is measured locally from decoded media, never sent to the server.
async function updateSpeaker(){
 const snapshot=[...peers.entries()];
 await Promise.all(snapshot.map(async ([key,p])=>{
  try{
   const stats=await p.pc.getStats();if(peers.get(key)!==p)return;
   for(const r of stats.values()){
    if(r.type==='inbound-rtp'&&(r.kind==='audio'||r.mediaType==='audio')){
     let level=r.audioLevel;
     if(typeof level!=='number'&&typeof r.totalAudioEnergy==='number'&&typeof r.totalSamplesDuration==='number'){
      const prev=p.energy;p.energy=[r.totalAudioEnergy,r.totalSamplesDuration];
      if(prev&&r.totalSamplesDuration>prev[1])level=Math.sqrt(Math.max(0,(r.totalAudioEnergy-prev[0])/(r.totalSamplesDuration-prev[1])));
     }
     speaking.set(key,Number.isFinite(level)?level:0);
    }
    if(r.type==='media-source'&&r.kind==='audio'&&self&&typeof r.audioLevel==='number')speaking.set(self.id,muted?0:r.audioLevel);
   }
  }catch{}
 }));
 if(stopped)return;
 let loudest='',level=.015;
 for(const [key,value] of speaking)if(value>level){level=value;loudest=key}
 for(const e of $('tiles').children)e.classList.toggle('speaking',e.dataset.id===loudest);
}
function resetPeers(){for(const key of peers.keys())closePeer(key);names.clear()}
async function newPeer(profile,offer){
 if(stopped||profile.id===self?.id||peers.has(profile.id))return;
 names.set(profile.id,profile);
 const pc=new RTCPeerConnection({iceServers:[{urls:['stun:stun.cloudflare.com:3478']}]});
 const remote=new MediaStream(),view=tile(profile,remote),p={pc,view,candidates:[],remote};
 peers.set(profile.id,p);
 for(const track of local.getTracks()){
  const sender=pc.addTrack(track,local);
  if(track.kind==='video')try{const q=sender.getParameters();if(q.encodings?.length){q.encodings[0].maxBitrate=2_500_000;q.encodings[0].maxFramerate=30;await sender.setParameters(q)}}catch{}
 }
 pc.onicecandidate=e=>{if(e.candidate)send({type:'ice',to:profile.id,candidate:e.candidate.toJSON()})};
 pc.ontrack=e=>{if(!remote.getTracks().includes(e.track))remote.addTrack(e.track);if(e.track.kind==='video'){view.e.classList.remove('no-camera');e.track.onmute=()=>view.e.classList.add('no-camera');e.track.onunmute=()=>view.e.classList.remove('no-camera')}play(view.v)};
 pc.onconnectionstatechange=()=>{
  if(peers.get(profile.id)!==p)return;
  view.e.dataset.state=pc.connectionState;
  if(pc.connectionState==='connected'){connected=true;attempt=0;send({type:'connected',...auth()});send({type:'media',to:profile.id,camera});status('Connected · '+peers.size+' remote participant(s)')}
  if(pc.connectionState==='failed')scheduleReconnect();
  if(pc.connectionState==='disconnected')setTimeout(()=>{if(peers.get(profile.id)===p&&pc.connectionState==='disconnected')scheduleReconnect()},8000);
 };
 if(offer){await pc.setLocalDescription(await pc.createOffer());send({type:'offer',to:profile.id,sdp:pc.localDescription.toJSON()})}
}
async function receive(m){
 if(stopped)return;
 if(m.type==='error'){status('Call unavailable: '+m.code);await finish(false);return}
 if(m.type==='joined'){
  self=m.self;status('Waiting for participants…');
  const localTile=$('tiles').querySelector('.local')||tile(self,local,true).e;localTile.classList.toggle('no-camera',!camera);
  for(const profile of m.peers)await newPeer(profile,true);
 }else if(m.type==='peer'){await newPeer(m.peer,false)}
 else if(m.type==='left'){closePeer(m.id);status(peers.size?'Participant left':'Waiting for participants…')}
 else if(m.type==='profile'){const p=peers.get(m.peer.id);if(p)p.view.n.textContent=label(m.peer)}
 else if(['offer','answer','ice','media'].includes(m.type)){
  const p=peers.get(m.from);if(!p)return;
  if(m.type==='media'){p.view.e.classList.toggle('no-camera',!m.camera);return}
  if(m.type==='ice'){if(p.pc.remoteDescription)await p.pc.addIceCandidate(m.candidate).catch(()=>{});else p.candidates.push(m.candidate);return}
  await p.pc.setRemoteDescription(m.sdp);for(const candidate of p.candidates.splice(0))await p.pc.addIceCandidate(candidate).catch(()=>{});
  if(m.type==='offer'){await p.pc.setLocalDescription(await p.pc.createAnswer());send({type:'answer',to:m.from,sdp:p.pc.localDescription.toJSON()})}
 }
}
function scheduleReconnect(){
 if(stopped||retry)return;status('Reconnecting…');
 if(++attempt>6){status('Connection lost. Leave and start a new call.');return}
 retry=setTimeout(()=>{retry=null;connect()},Math.min(1000*2**(attempt-1),10000));
}
function connect(){
 if(stopped)return;
 if(ws){ws.onclose=null;ws.close()}resetPeers();serial=Promise.resolve();
 const socket=ws=new WebSocket(location.origin.replace(/^http/,'ws')+'/group-socket/'+id);
 socket.onopen=()=>{if(ws===socket)send({type:'join',...auth()})};
 socket.onmessage=e=>{serial=serial.then(async()=>{if(ws===socket)await receive(JSON.parse(e.data))}).catch(()=>{if(ws===socket)scheduleReconnect()})};
 socket.onclose=()=>{if(ws===socket)scheduleReconnect()};
 clearInterval(timer);timer=setInterval(()=>send({type:'ping',...auth()}),15000);
}
$('join').onclick=async()=>{
 if(joining||stopped||!info)return;joining=true;$('join').disabled=true;
 try{
  // A single capture feeds up to three peer connections. Opus handles voice and video.
  local=await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true},video:info.video?{width:{ideal:1280},height:{ideal:720},frameRate:{ideal:30,max:30},facingMode:'user'}:false}).catch(async e=>{if(!info.video)throw e;return navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true},video:false})});
  if(stopped){local.getTracks().forEach(t=>t.stop());return}
  camera=!!local.getVideoTracks().length;$('camera').disabled=!camera;$('camera').textContent=camera?'Camera off':'Camera unavailable';$('lobby').hidden=true;$('controls').hidden=false;status('Connecting…');connect();
  speakerTimer=setInterval(()=>void updateSpeaker(),700);
  rosterTimer=setInterval(async()=>{try{roster(await api('groups/info?id='+id))}catch{}},12000);
 }catch(e){status('Microphone unavailable. Check permissions and try again.');$('join').disabled=false;joining=false}
};
$('mute').onclick=()=>{muted=!muted;local.getAudioTracks().forEach(t=>t.enabled=!muted);$('mute').textContent=muted?'Unmute':'Mute';$('mute').setAttribute('aria-pressed',String(muted))};
$('camera').onclick=()=>{camera=!camera;local.getVideoTracks().forEach(t=>t.enabled=camera);$('camera').textContent=camera?'Camera off':'Camera on';$('tiles').querySelector('.local')?.classList.toggle('no-camera',!camera);for(const to of peers.keys())send({type:'media',to,camera})};
$('sound').onclick=()=>{for(const p of peers.values())play(p.view.v);$('sound').hidden=true};
$('invite').onclick=async()=>{try{
 const v=await api('groups/info?id='+id);roster(v);const room=4-v.members.length;
 if(room<=0){status('Group limit is four people');return}
 const friends=(await api('friends')).friends.filter(p=>p.status==='accepted'&&!v.members.some(m=>m.id===p.id));
 $('choices').replaceChildren();$('inviteStatus').textContent='';
 for(const p of friends){const l=document.createElement('label'),c=document.createElement('input');c.type='checkbox';c.value=p.id;c.onchange=()=>{if($('choices').querySelectorAll(':checked').length>room)c.checked=false};l.append(c,document.createTextNode(label(p)));$('choices').append(l)}
 if(!friends.length)$('choices').textContent='No other contacts available';
 $('inviteDialog').showModal();
 }catch(e){status(e.message)}};
$('cancelInvite').onclick=()=>$('inviteDialog').close();
$('sendInvite').onclick=async()=>{const ids=[...$('choices').querySelectorAll(':checked')].map(c=>c.value);if(!ids.length)return;$('sendInvite').disabled=true;try{await api('groups/invite',{id,ids});$('inviteDialog').close();roster(await api('groups/info?id='+id))}catch(e){$('inviteStatus').textContent=e.message}finally{$('sendInvite').disabled=false}};
async function finish(notify=true){
 if(stopped)return;stopped=true;clearTimeout(retry);clearInterval(timer);clearInterval(rosterTimer);clearInterval(speakerTimer);speaking.clear();
 if(notify){send({type:'leave',...auth()});void api('calls/end',{id},true).catch(()=>{})}
 if(ws){ws.onclose=null;ws.close()}resetPeers();local?.getTracks().forEach(t=>t.stop());$('tiles').replaceChildren();$('controls').hidden=true;$('lobby').hidden=true;$('exit').textContent='Close';
}
function close(){void finish();if(native)location.replace('/group-close');else if(parent!==window&&parent.ctShell)parent.ctShell.close();else location.replace('/accounts')}
$('exit').onclick=close;window.ctLeave=()=>finish();addEventListener('pagehide',()=>{void finish()});
