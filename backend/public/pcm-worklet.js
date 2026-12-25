import {FRAMES,PACKET_MS,encodePCM,decodePCM} from './pcm-format.js?v=31';
class VoicePCM extends AudioWorkletProcessor {
 constructor(options){
  super();const cfg=options.processorOptions||{};
  this.channels=cfg.channels===2?2:1;this.depth=cfg.depth===16?16:24;
  this.minTarget=Math.max(2,Math.min(24,Math.ceil((cfg.bufferMs||60)/PACKET_MS)));this.maxTarget=Math.max(this.minTarget,24);
  this.planes=Array.from({length:this.channels},()=>new Float32Array(FRAMES));this.enabled=false;this.muted=false;this.pos=0;this.seq=0;this.frames=0;this.reset();
  this.port.onmessage=e=>{
   const m=e.data;
   if(m.type==='start'){this.enabled=true;this.pos=0;this.seq=0;this.reset()}
   else if(m.type==='stop'){this.enabled=false;this.pos=0;this.reset()}
   else if(m.type==='mute')this.muted=!!m.value;
   else if(m.type==='packet'&&this.enabled){
    const p=decodePCM(m.packet);if(!p)return;
    if(this.expected!==null&&p.seq<this.expected){this.late++;return}
    if(this.queue.has(p.seq))return;
    // Bounded queue: retain most recent audio rather than accumulate seconds of lag.
    if(this.queue.size>=48){const oldest=Math.min(...this.queue.keys());if(p.seq<=oldest)return;this.queue.delete(oldest);this.skipped++}
    this.queue.set(p.seq,p)
   }
  };
 }
 reset(){this.queue=new Map();this.expected=null;this.play=null;this.playPos=FRAMES;this.target=this.minTarget;this.underruns=0;this.skipped=0;this.late=0;this.rebuffers=0;this.level=0;this.started=false;this.stable=0;this.missing=0;this.played=0;this.starved=0;this.previous=[0,0];this.lastWasGap=true}
 increase(){this.target=Math.min(this.maxTarget,this.target+4);this.stable=0}
 next(){
  if(this.expected===null){
   // Require a contiguous run, not merely a count of sparse packets.
   const keys=[...this.queue.keys()].sort((a,b)=>a-b);let run=0,start=null,prev=null;
   for(const k of keys){if(prev===null||k!==prev+1){run=1;start=k}else run++;prev=k;if(run>=this.target)break}
   // If packets are sparse but sufficient time is buffered, start at earliest
   // of the recent packet window rather than get stuck waiting forever.
   if(run<this.target){
    if(keys.length<this.target+2)return null;
    start=keys[Math.max(0,keys.length-this.target)]
   }
   if(start===null)return null;
   for(const k of keys)if(k<start){this.queue.delete(k);this.skipped++}
   this.expected=start;this.started=true;this.missing=0;
  }
  // Recover from overload/clock drift without an unbounded delay.
  if(this.queue.size>this.target+10){
   const keys=[...this.queue.keys()].sort((a,b)=>a-b);
   const next=keys[Math.max(0,keys.length-this.target-2)];
   for(const k of keys)if(k<next)this.queue.delete(k);
   if(next>this.expected){this.skipped+=next-this.expected;this.expected=next}
  }
  const packet=this.queue.get(this.expected);this.queue.delete(this.expected++);
  if(packet){
   this.missing=0;this.stable++;
   // Let the queue target decay only after sustained good delivery.
   if(this.stable>=Math.round(12000/PACKET_MS)&&this.target>this.minTarget){this.target--;this.stable=0}
   this.played++;return packet
  }
  this.underruns++;this.missing++;this.stable=0;
  // A short missing packet gets concealment. Consecutive gaps trigger rebuffer
  // instead of racing ahead of packets in flight.
  if(this.missing>=2){this.increase();this.rebuffers++;this.expected=null;this.missing=0}
  return null
 }
 process(inputs,outputs){
  const input=inputs[0]||[],output=outputs[0]||[],len=output[0]?.length||128;
  for(const out of output)out.fill(0);
  if(!this.enabled)return true;
  let peak=0;
  for(let i=0;i<len;i++){
   for(let ch=0;ch<this.channels;ch++)this.planes[ch][this.pos]=this.muted?0:(input[ch]?.[i]??input[0]?.[i]??0);
   if(++this.pos===FRAMES){const packet=encodePCM(this.seq++,this.channels,this.depth,this.planes);this.port.postMessage({type:'packet',packet,capturedAt:currentTime},[packet]);this.pos=0}
   if(this.playPos>=FRAMES){
    this.lastWasGap=!this.play;this.play=this.next();this.playPos=0;
    if(!this.play&&this.started)this.starved++;
   }
   // Brief ramp at discontinuities to prevent clicks; no processing of ordinary PCM samples.
   for(let ch=0;ch<output.length;ch++){
    let v=0;
    if(this.play){v=this.play.planes[ch]?.[this.playPos]??this.play.planes[0][this.playPos]??0;if(this.lastWasGap)v*=Math.min(1,this.playPos/32);this.previous[ch]=v}
    else if(this.playPos<32)v=(this.previous[ch]||0)*(1-this.playPos/32);
    else this.previous[ch]=0;
    output[ch][i]=v;peak=Math.max(peak,Math.abs(v))
   }
   this.playPos++;
  }
  this.level=Math.max(peak,this.level*.92);
  this.frames+=len;
  if(this.frames>=sampleRate/4){this.frames=0;this.port.postMessage({type:'stats',queueMs:Math.round(this.queue.size*PACKET_MS),targetMs:Math.round(this.target*PACKET_MS),underruns:this.underruns,skipped:this.skipped,late:this.late,rebuffers:this.rebuffers,played:this.played,starved:this.starved,level:this.level})}
  return true
 }
}
registerProcessor('voice-pcm',VoicePCM);
