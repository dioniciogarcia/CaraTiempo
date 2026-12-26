// Opus and camera tracks belong to one receiver stream. Track changes don't recreate it.
export function attachRemoteTrack(stream,track){
 for(const old of stream.getTracks())if(old.kind===track.kind&&old!==track)stream.removeTrack(old);
 if(!stream.getTracks().includes(track))stream.addTrack(track);
}
export function remotePlayout({opus,pcm,video,mode}){
 const hasTracks=opus?.getTracks().length>0;
 if(mode==='pcm'&&pcm&&!video)return {video:false,stream:pcm};
 return {video:!!video,stream:hasTracks?opus:null};
}
// Let the browser dynamically choose a common buffer for synchronized media.
export function configureReceiverBuffer(pc,video,voicePreference){
 for(const receiver of pc?.getReceivers?.()||[]){
  if(!('jitterBufferTarget' in receiver))continue;
  try{receiver.jitterBufferTarget=video||voicePreference==='auto'||receiver.track?.kind!=='audio'?null:Number(voicePreference)}catch{}
 }
}
// Values are estimated media playout times (in the sender's NTP timebase), in ms.
// No estimate when either timestamp is missing; not a measured mouth-to-ear delay.
export function estimateSync(audio,video){
 const a=audio?.estimatedPlayoutTimestamp,b=video?.estimatedPlayoutTimestamp;
 if(!Number.isFinite(a)||!Number.isFinite(b)||a<=0||b<=0)return null;
 return Math.round(a-b);
}

// Require moving decoded media and three consistent samples before labeling a
// lip-sync offset. A stale RTCP extrapolation or a frozen video is not a measurement.
export class SyncTracker {
 constructor(){this.reset()}
 reset(){this.previous=null;this.values=[]}
 sample(audio,video){
  const value=estimateSync(audio,video);
  const a=audio?.jitterBufferEmittedCount??audio?.totalSamplesReceived;
  const v=video?.framesDecoded??video?.jitterBufferEmittedCount;
  if(value===null||!Number.isFinite(a)||!Number.isFinite(v)){this.reset();return null}
  const prev=this.previous;
  this.previous={a,v,aid:audio.id,vid:video.id};
  if(!prev||prev.aid!==audio.id||prev.vid!==video.id||a<=prev.a||v<=prev.v){this.values=[];return null}
  this.values.push(value);if(this.values.length>3)this.values.shift();
  if(this.values.length<3||Math.max(...this.values)-Math.min(...this.values)>250)return null;
  return [...this.values].sort((x,y)=>x-y)[1];
 }
}
// Treat selected quality as a ceiling, not a guarantee of sustainable capture.
export function syncVideoProfile(profile,safe,limited=false){
 if(!safe&&!limited)return profile;
 const width=limited?1280:1920,height=limited?720:1080,rate=limited?4000000:8000000;
 const scale=Math.min(1,width/profile.width,height/profile.height);
 return {width:Math.round(profile.width*scale),height:Math.round(profile.height*scale),fps:Math.min(profile.fps,30),bitrate:Math.min(profile.bitrate,rate)};
}
