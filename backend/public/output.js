// Audio output selection only; never change capture or the WebRTC connection.
export function outputOptions(devices){
 return devices.filter(d=>d.kind==='audiooutput'&&d.deviceId&&d.deviceId!=='default').map(d=>({id:d.deviceId,label:d.label||'',speaker:/\b(speaker(?:phone|s)?|loudspeaker)\b|altavoz|altavoces|parlante|haut-parleur/i.test(d.label||'')&&!/bluetooth|headset|headphone|earphone|earpiece|airpods|buds|auricular/i.test(d.label||'')}));
}
export async function setOutput(element,id){
 if(typeof element.setSinkId!=='function')return {ok:false,reason:'unsupported'};
 try{await element.setSinkId(id);return {ok:true,id:element.sinkId??id}}catch(e){return {ok:false,reason:e?.name||'error'}}
}
