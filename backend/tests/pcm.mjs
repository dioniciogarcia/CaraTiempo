import assert from 'node:assert/strict';
import {encodePCM,decodePCM,packetInfo,FRAMES} from '../public/pcm-format.js';
import {RawAudio} from '../public/pcm.js';
for(const channels of [1,2])for(const depth of [16,24]){
 const src=Array.from({length:channels},(_,ch)=>Float32Array.from({length:FRAMES},(_,i)=>Math.sin(i/20+ch)*.95));
 src[0][0]=-1;src[0][1]=1;
 const packet=encodePCM(42,channels,depth,src);
 assert.equal(packet.byteLength,8+FRAMES*channels*depth/8);
 assert.deepEqual(packetInfo(packet),{seq:42,channels,depth,frames:FRAMES});
 const decoded=decodePCM(packet);
 const error=Math.max(...src.flatMap((plane,ch)=>Array.from(plane,(v,i)=>Math.abs(v-decoded.planes[ch][i]))));
 assert.ok(error<(depth===24?2e-7:2e-5));
}
assert.equal(packetInfo(new ArrayBuffer(4)),null);assert.equal(packetInfo(new ArrayBuffer(800)),null);
// Test the actual worklet processor with a minimal AudioWorkletGlobalScope shim.
let Worklet;
globalThis.sampleRate=48000;globalThis.currentTime=0;
globalThis.AudioWorkletProcessor=class {constructor(){this.posted=[];this.port={postMessage:m=>this.posted.push(m),onmessage:null}}};
globalThis.registerProcessor=(name,ctor)=>{assert.equal(name,'voice-pcm');Worklet=ctor};
await import('../public/pcm-worklet.js');
const w=new Worklet({processorOptions:{channels:1,depth:24,bufferMs:20}});
function message(type,rest={}){w.port.onmessage({data:{type,...rest}})}
message('start');
const samples=[new Float32Array(FRAMES).fill(.25)];
message('packet',{packet:encodePCM(2,1,24,samples)});message('packet',{packet:encodePCM(1,1,24,samples)});message('packet',{packet:encodePCM(0,1,24,samples)});
let output=[new Float32Array(128),new Float32Array(128)];
for(let i=0;i<20;i++)w.process([[new Float32Array(128).fill(.5)]],[output]);
assert.equal(w.posted.filter(m=>m.type==='packet').length,Math.floor(20*128/FRAMES));
assert.equal(w.posted.find(m=>m.type==='packet').packet.byteLength,8+FRAMES*3);
assert.ok(w.underruns>0);assert.ok(w.rebuffers>0);assert.ok(w.target>w.minTarget);assert.ok(w.queue.size<=48);
message('mute',{value:true});for(let i=0;i<8;i++)w.process([[new Float32Array(128).fill(.7)]],[output]);
const last=decodePCM(w.posted.filter(m=>m.type==='packet').at(-1).packet);assert.ok(last.planes[0].every(x=>x===0));
message('stop');w.process([[new Float32Array(128).fill(.9)]],[output]);assert.ok(output[0].every(x=>x===0));
// Verify raw-mode handshake/fallback with mocked data channels, no live browser.
class Channel{
 constructor(label){this.label=label;this.readyState='connecting';this.bufferedAmount=0}
 send(x){if(this.readyState!=='open')throw Error('closed');const value=typeof x==='string'?x:x.slice(0);queueMicrotask(()=>this.other.onmessage?.({data:value}))}
 close(){this.readyState='closed'}
}
const makeRaw=mode=>{
 const modes=[];const engine=new RawAudio({onMode:(m)=>modes.push(m)});
 engine.config={engine:mode,channels:1,depth:24,buffer:20};engine.available=true;engine.context={state:'running'};
 engine.destination={stream:{id:'pcm'}};engine.node={port:{postMessage(){}}};return {engine,modes}
};
const a=makeRaw('pcm'),b=makeRaw('pcm');let onData;const channels=[];
const answerPC={addEventListener:(name,fn)=>onData=fn};
const offerPC={createDataChannel:label=>{const x=new Channel(label),y=new Channel(label);x.other=y;y.other=x;channels.push(x,y);onData({channel:y});return x}};
b.engine.bind(answerPC,false);a.engine.bind(offerPC,true);
channels.forEach(c=>c.readyState='open');channels.forEach(c=>c.onopen?.());
await new Promise(r=>setTimeout(r,0));assert.ok(a.engine.started&&b.engine.started);
a.engine.fromWorklet({type:'packet',packet:encodePCM(0,1,24,samples)});b.engine.fromWorklet({type:'packet',packet:encodePCM(0,1,24,samples)});
await new Promise(r=>setTimeout(r,0));assert.equal(a.modes.at(-1),'pcm');assert.equal(b.modes.at(-1),'pcm');
a.engine.fallback('pcmFailed');await new Promise(r=>setTimeout(r,0));assert.equal(b.engine.mode,'opus');assert.ok(b.engine.failed);
console.log('PCM packet depth/channel tests, worklet capture/mute/underflow and two-sided mode negotiation/fallback passed.');

// A receiver with sustained playback starvation must switch back to Opus,
// even if some packets still arrive.
const unstable=makeRaw('pcm').engine;unstable.resetPair();unstable.mode='pcm';unstable.started=true;
unstable.connectedAt=performance.now()-6000;unstable.lastRx=unstable.lastTx=performance.now();
unstable.stats={played:100,starved:0};unstable.tick(true);
for(let i=1;i<=3;i++){unstable.stats={played:100+i*80,starved:i*25};unstable.tick(true)}
assert.equal(unstable.mode,'opus');assert.ok(unstable.failed);

// Video activates Opus on both endpoints and the lock survives a new ICE pair.
const v1=makeRaw('pcm'),v2=makeRaw('pcm');
const videoChannels=[];let videoData;
const va={addEventListener:(name,fn)=>videoData=fn};
const vo={createDataChannel:label=>{const x=new Channel(label),y=new Channel(label);x.other=y;y.other=x;videoChannels.push(x,y);videoData({channel:y});return x}};
v2.engine.bind(va,false);v1.engine.bind(vo,true);
videoChannels.forEach(c=>c.readyState='open');videoChannels.forEach(c=>c.onopen?.());
await new Promise(r=>setTimeout(r,0));assert.ok(v1.engine.started&&v2.engine.started);
v1.engine.forceOpus();await new Promise(r=>setTimeout(r,0));
assert.ok(v1.engine.videoLocked&&v2.engine.videoLocked);
assert.equal(v1.modes.at(-1),'opusVideo');assert.equal(v2.modes.at(-1),'opusVideo');
v1.engine.resetPair();v2.engine.resetPair();
assert.ok(v1.engine.videoLocked&&v2.engine.videoLocked);
v1.engine.maybeStart();assert.equal(v1.engine.started,false);
console.log('Video Opus lock and reconnect tests passed.');
