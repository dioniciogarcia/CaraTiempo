export const VIDEO_PROFILES={
 '480p30':{width:640,height:480,fps:30,bitrate:1000000},
 '720p30':{width:1280,height:720,fps:30,bitrate:4000000},
 '720p60':{width:1280,height:720,fps:60,bitrate:8000000},
 '1080p30':{width:1920,height:1080,fps:30,bitrate:12000000},
 '1080p60':{width:1920,height:1080,fps:60,bitrate:25000000},
 '1080p60smooth':{width:1920,height:1080,fps:60,bitrate:12000000},
 '4k30':{width:3840,height:2160,fps:30,bitrate:40000000},
 '4k60':{width:3840,height:2160,fps:60,bitrate:80000000}
};
export function opusSDP(desc,{bitrate=256000,stereo=false,lowLatency=false}={}){
 if(!desc?.sdp)return desc;
 const lines=desc.sdp.split(/\r?\n/);let section=false,ids=new Set(), seen=new Set();
 for(const line of lines){
  if(line.startsWith('m=')){if(section)break;section=line.startsWith('m=audio ')}
  if(section){const match=line.match(/^a=rtpmap:(\d+) opus\/48000\/2/i);if(match)ids.add(match[1])}
 }
 if(!ids.size)return desc;
 // Merge negotiated fmtp keys for Opus only (no changes to ICE or media descriptions).
 const options={maxaveragebitrate:String(Math.max(6000,Math.min(510000,bitrate))),maxplaybackrate:'48000',stereo:stereo?'1':'0','sprop-stereo':stereo?'1':'0',usedtx:'0'};
 const out=[];section=false;
 function finish(){
  if(!section)return;
  for(const id of ids)if(!seen.has(id))out.push('a=fmtp:'+id+' '+Object.entries(options).map(([k,v])=>k+'='+v).join(';'));
  if(lowLatency&&!out.some(x=>x==='a=ptime:10'))out.push('a=ptime:10');
 }
 for(const line of lines){
  if(!line)continue;
  if(line.startsWith('m=')){finish();section=line.startsWith('m=audio ')}
  if(section){
   const match=line.match(/^a=fmtp:(\d+)\s+(.*)$/);
   if(match&&ids.has(match[1])){
    const params=new Map(match[2].split(';').map(x=>x.trim()).filter(Boolean).map(x=>{const i=x.indexOf('=');return i===-1?[x,'']:[x.slice(0,i),x.slice(i+1)]}));
    for(const [k,v] of Object.entries(options))params.set(k,v);
    out.push('a=fmtp:'+match[1]+' '+[...params].map(([k,v])=>v?k+'='+v:k).join(';'));seen.add(match[1]);continue;
   }
   if(lowLatency&&line.startsWith('a=ptime:'))continue;
  }
  out.push(line)
 }
 finish();return {type:desc.type,sdp:out.join('\r\n')+'\r\n'};
}
export function preferCodec(tr,kind,preferred){
 try {
  const caps=RTCRtpReceiver.getCapabilities(kind)?.codecs;if(!caps?.length)return;
  const normalized=preferred.toLowerCase();
  const priority=c=>c.mimeType.toLowerCase()===kind+'/'+normalized?1:0;
  tr.setCodecPreferences([...caps].sort((a,b)=>priority(b)-priority(a)))
 }catch{}
}
export async function capSender(sender,maxBitrate,maxFramerate,priority='maintain-framerate'){
 try{
  const params=sender.getParameters();if(!params.encodings?.length)return false;
  for(const e of params.encodings){e.maxBitrate=maxBitrate;if(maxFramerate)e.maxFramerate=maxFramerate;}
  if(maxFramerate)params.degradationPreference=priority;
  try{await sender.setParameters(params);return true}
  catch{
   // Some browsers reject the preference even though bitrate/framerate caps are supported.
   const retry=sender.getParameters();if(!retry.encodings?.length)return false;
   for(const e of retry.encodings){e.maxBitrate=maxBitrate;if(maxFramerate)e.maxFramerate=maxFramerate}
   await sender.setParameters(retry);return true
  }
 }catch{return false}
}
export function cameraConstraints(profile,facing){
 return {width:{ideal:profile.width},height:{ideal:profile.height},frameRate:{ideal:profile.fps,max:profile.fps},facingMode:{ideal:facing}};
}
export function bitrateDelta(previous,current){
 const diff=current?.timestamp-previous?.timestamp,bytes=current?.bytes-previous?.bytes;
 return Number.isFinite(diff)&&diff>0&&Number.isFinite(bytes)&&bytes>=0?Math.round(bytes*8/diff):null;
}

export async function tuneCamera(track,profile,facing){
 const snapshot=method=>{try{return track[method]?.()||{}}catch{return {}}};
 const settings=snapshot('getSettings'),caps=snapshot('getCapabilities');
 if(profile.fps>=50&&Number.isFinite(caps.frameRate?.max)&&caps.frameRate.max>=50&&(settings.frameRate||0)<50){
  try{
   // Preserve the requested resolution as an ideal but ask the camera for
   // a genuinely high frame rate if its reported capabilities permit it.
   await track.applyConstraints({...cameraConstraints(profile,facing),frameRate:{min:50,ideal:profile.fps,max:profile.fps}});
  }catch{} // Some cameras can't deliver this resolution/FPS combination.
 }
 return {settings:snapshot('getSettings'),caps:snapshot('getCapabilities')};
}
export function speakerMicId(devices){
 const mic=devices.find(d=>d.kind==='audioinput'&&d.deviceId&&d.deviceId!=='default'&&/speaker\s*phone|loudspeaker|altavoz|parlante/i.test(d.label||'')&&!/bluetooth|headset|headphone|buds|airpods/i.test(d.label||''));
 return mic?.deviceId||'';
}
