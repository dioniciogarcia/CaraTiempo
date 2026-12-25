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
