import {RATE,packetInfo} from './pcm-format.js?v=31';
const CONTROL='vr3-control',RAW='vr3-pcm',PROTOCOL=4;
export class RawAudio {
 constructor({onMode,onStats}){
  this.onMode=onMode;this.onStats=onStats;this.context=null;this.available=false;this.pairGeneration=0;this.mode='opus';this.trackStream=null;this.videoLocked=false;
 }
 // Must be created from the join click before awaiting permission.
 begin(config){
  this.config=config;
  if(config.engine!=='pcm')return;
  try{
   const AC=window.AudioContext||window.webkitAudioContext;
   if(!AC||!window.AudioWorkletNode)return;
   this.context=new AC({sampleRate:RATE,latencyHint:'interactive'});
   if(this.context.sampleRate!==RATE||!this.context.audioWorklet){this.context.close().catch(()=>{});this.context=null;return}
   this.context.resume().catch(()=>{});
  }catch{this.context=null}
 }
 async prepare(stream){
  const c=this.context;if(!c)return;
  try{
   await c.audioWorklet.addModule('/pcm-worklet.js?v=31');
   if(c.state==='suspended')await Promise.race([c.resume(),new Promise(r=>setTimeout(r,1000))]);
   if(c.state!=='running'||this.context!==c)return;
   this.source=c.createMediaStreamSource(stream);
   this.node=new AudioWorkletNode(c,'voice-pcm',{numberOfInputs:1,numberOfOutputs:1,outputChannelCount:[2],channelCount:this.config.channels,channelCountMode:'explicit',processorOptions:{channels:this.config.channels,depth:this.config.depth,bufferMs:this.config.buffer}});
   this.destination=c.createMediaStreamDestination();this.destination.channelCount=2;
   this.source.connect(this.node);this.node.connect(this.destination);
   // Zero-gain branch keeps the worklet processing before the remote element is switched.
   this.silent=c.createGain();this.silent.gain.value=0;this.node.connect(this.silent);this.silent.connect(c.destination);
   this.node.port.onmessage=e=>this.fromWorklet(e.data);
   this.node.onprocessorerror=()=>{this.available=false;this.fallback('pcmFailed')};
   this.available=true;
  }catch{this.available=false}
 }
 bind(p,offer){
  this.resetPair();
  this.pairGeneration++;const generation=this.pairGeneration;
  const attach=ch=>{
   if(generation!==this.pairGeneration){ch.close();return}
   if(ch.label===CONTROL){
    this.control=ch;ch.onopen=()=>this.hello();ch.onmessage=e=>this.controlMessage(e.data);ch.onclose=()=>this.fallback('pcmFailed',false);ch.onerror=()=>this.fallback('pcmFailed',false);
    if(ch.readyState==='open')this.hello()
   }else if(ch.label===RAW){
    this.raw=ch;ch.binaryType='arraybuffer';ch.onopen=()=>this.maybeStart();ch.onmessage=e=>this.receive(e.data);ch.onclose=()=>this.fallback('pcmFailed');ch.onerror=()=>this.fallback('pcmFailed');
    if(ch.readyState==='open')this.maybeStart()
   }else ch.close()
  };
  // The offerer creates both channels, the answerer receives them.
  if(offer){attach(p.createDataChannel(CONTROL));attach(p.createDataChannel(RAW,{ordered:false,maxPacketLifeTime:80}))}
  else p.addEventListener('datachannel',e=>attach(e.channel));
  this.onMode(this.videoLocked?'opusVideo':this.config.engine==='pcm'?'pcmNegotiating':'opus',null);
 }
 hello(){
  this.sendControl({type:'hello',protocol:PROTOCOL,pcm:!this.videoLocked&&this.config.engine==='pcm'&&this.available&&this.context?.state==='running',channels:this.config.channels,depth:this.config.depth});
  this.maybeStart()
 }
 sendControl(msg){try{if(this.control?.readyState==='open')this.control.send(JSON.stringify(msg))}catch{}}
 controlMessage(raw){
  if(typeof raw!=='string'||raw.length>1024)return;
  let m;try{m=JSON.parse(raw)}catch{return}
  if(m?.type==='hello'){
   this.peerHello=true;this.peerPCM=m.protocol===PROTOCOL&&m.pcm===true&&[1,2].includes(m.channels)&&[16,24].includes(m.depth);
   if(this.peerPCM)this.peerFormat={channels:m.channels,depth:m.depth};
   if(this.videoLocked){this.forceOpus(false);return}
   if(!this.peerPCM||this.config.engine!=='pcm'||!this.available){this.fallback('pcmUnavailable');return}
   this.maybeStart();
  }else if(m?.type==='fallback'){if(m.reason==='video')this.forceOpus(false);else this.fallback('pcmFailed',false)};
 }
 maybeStart(){
  if(this.videoLocked||this.started||this.failed||!this.peerPCM||!this.available||this.context?.state!=='running'||this.control?.readyState!=='open'||this.raw?.readyState!=='open')return;
  this.started=true;this.lastRx=performance.now();this.lastTx=performance.now();this.node.port.postMessage({type:'start'});
 }
 fromWorklet(m){
  if(m.type==='stats'){this.stats=m;this.onStats?.(m);return}
  if(m.type!=='packet'||!this.started||this.failed||this.raw?.readyState!=='open')return;
  // Drop backlogged real-time frames instead of growing a latency queue.
  if(Number.isFinite(m.capturedAt)&&this.context.currentTime-m.capturedAt>.12){this.txDrops++;return}
  if(this.raw.bufferedAmount>Math.max(8192,m.packet.byteLength*6)){this.txDrops++;return}
  try{this.raw.send(m.packet);this.lastTx=performance.now();this.sentBytes+=m.packet.byteLength}catch{this.fallback('pcmFailed')}
 }
 receive(packet){
  if(!this.started||this.failed)return;
  const info=packetInfo(packet);if(!info||info.channels!==this.peerFormat?.channels||info.depth!==this.peerFormat?.depth)return;
  this.lastRx=performance.now();this.receivedBytes+=packet.byteLength;
  this.node.port.postMessage({type:'packet',packet},[packet]);
  if(this.mode!=='pcm'){this.mode='pcm';this.onMode('pcm',this.destination.stream)}
 }
 mute(value){this.node?.port.postMessage({type:'mute',value})}
 // After an interruption the counters start over, so the gap itself is not taken for a broken engine.
 resume(){this.lastRx=this.lastTx=performance.now();this.badSeconds=0;this.lastHealth=null}
 // The microphone was replaced (a headset was unplugged).
 replaceInput(stream){
  if(!this.context||!this.node)return;
  try{this.source?.disconnect()}catch{}
  try{this.source=this.context.createMediaStreamSource(new MediaStream(stream.getAudioTracks()));this.source.connect(this.node)}catch{this.fallback('pcmFailed')}
 }
 // `flowing` is false while nothing at all arrives: that is the network, not PCM.
 tick(connected,flowing=true){
  if(!connected||!flowing){this.paused=true;return}
  if(this.paused){this.paused=false;this.resume()}
  if(this.videoLocked||this.config.engine!=='pcm'||this.failed)return;
  const now=performance.now();
  if(!this.connectedAt)this.connectedAt=now;
  if(this.started&&(this.context?.state!=='running'||now-this.lastRx>3500||now-this.lastTx>3500)){this.fallback('pcmFailed');return}
  if(!this.started&&now-this.connectedAt>5000){this.fallback('pcmUnavailable');return}
  // Sustained starvation should never leave both parties in choppy PCM forever.
  if(this.mode==='pcm'&&this.stats){
   const played=this.stats.played||0,starved=this.stats.starved||0,drops=this.txDrops||0;
   if(this.lastHealth&&now-this.connectedAt>4000){
    const p=Math.max(0,played-this.lastHealth.played),s=Math.max(0,starved-this.lastHealth.starved),d=Math.max(0,drops-this.lastHealth.drops);
    if(s/(p+s||1)>.12||d>15)this.badSeconds++;else this.badSeconds=Math.max(0,this.badSeconds-1);
    if(this.badSeconds>=3){this.fallback('pcmUnstable');return}
   }
   this.lastHealth={played,starved,drops};
  }
 }
 // A call that has carried video remains on RTP Opus, including after reconnect.
 forceOpus(notify=true){
  if(this.videoLocked)return;
  this.videoLocked=true;
  if(this.failed){this.onMode('opusVideo',null);return}
  this.fallback('opusVideo',notify);
 }
 fallback(reason,notify=true){
  if(this.failed)return;
  this.failed=true;this.started=false;this.mode='opus';this.node?.port.postMessage({type:'stop'});
  if(notify)this.sendControl({type:'fallback',...(reason==='opusVideo'?{reason:'video'}:{})});
  this.onMode(this.videoLocked?'opusVideo':this.config?.engine==='pcm'?reason:'opus',null);
 }
 resetPair(){
  this.pairGeneration++;for(const ch of [this.control,this.raw])if(ch){ch.onopen=ch.onclose=ch.onerror=ch.onmessage=null;try{ch.close()}catch{}}
  this.control=this.raw=null;this.started=this.failed=this.peerPCM=this.peerHello=false;this.peerFormat=null;this.mode='opus';
  this.connectedAt=0;this.lastRx=this.lastTx=0;this.sentBytes=this.receivedBytes=this.txDrops=0;this.stats=null;this.badSeconds=0;this.lastHealth=null;
  this.node?.port.postMessage({type:'stop'});
 }
 close(){
  this.resetPair();this.available=false;
  for(const node of [this.source,this.node,this.destination,this.silent])try{node?.disconnect()}catch{}
  this.node=null;this.context?.close().catch(()=>{});this.context=null;
 }
}
