const $=id=>document.getElementById(id);
let lang='en';try{lang=JSON.parse(localStorage.getItem('vr2.lang'))||(navigator.language?.startsWith('es')?'es':'en')}catch{}
const es=lang==='es';
const t=(en,sp)=>es?sp:en;
document.documentElement.lang=es?'es':'en';
for(const [id,en,sp] of [
 ['title','Microphone test','Prueba de micrófono'],['back','Back','Volver'],
 ['status','Press Record and speak normally.','Presiona Grabar y habla normalmente.'],
 ['input','Microphone: Not tested','Micrófono: sin probar'],['sourceLabel','Microphone input','Entrada de micrófono'],
 ['record','Record 5 sec','Grabar 5 s'],['stop','Stop','Detener'],
 ['privacy','Private · audio stays in this tab and is discarded when you leave.','Privado · el audio permanece en esta pestaña y se elimina al salir.']
])$(id).textContent=t(en,sp);
$('source').options[0].textContent=t('System default','Predeterminado');
const status=(en,sp)=>{$('status').textContent=t(en,sp)};
let generation=0,stream,ctx,recorder,timer,raf,url,busy=false;
function release(){
 clearTimeout(timer);cancelAnimationFrame(raf);
 stream?.getTracks().forEach(tr=>tr.stop());stream=null;
 if(ctx){ctx.close().catch(()=>{});ctx=null}
 recorder=null;busy=false;$('record').disabled=false;$('stop').disabled=true;$('source').disabled=false;
}
function discard(){
 ++generation;
 if(recorder?.state==='recording')try{recorder.stop()}catch{}
 release();
 $('sample').pause();$('sample').removeAttribute('src');$('sample').load();$('sample').hidden=true;
 if(url)URL.revokeObjectURL(url);url=null;$('level').value=0;
}
async function devices(){
 const list=await navigator.mediaDevices.enumerateDevices();
 const previous=$('source').value;
 $('source').replaceChildren(new Option(t('System default','Predeterminado'),''));
 for(const d of list.filter(d=>d.kind==='audioinput'&&d.deviceId&&d.label))$('source').append(new Option(d.label,d.deviceId));
 if([...$('source').options].some(o=>o.value===previous))$('source').value=previous;
}
$('record').onclick=async()=>{
 if(busy)return;
 discard();const id=generation;busy=true;$('record').disabled=true;$('stop').disabled=false;$('source').disabled=true;
 status('Opening microphone…','Abriendo micrófono…');
 try{
  if(!navigator.mediaDevices?.getUserMedia||!window.MediaRecorder)throw new Error(t('This browser does not support local recording.','Este navegador no permite grabar localmente.'));
  const AudioCtx=window.AudioContext||window.webkitAudioContext;
  if(!AudioCtx)throw new Error(t('Audio meter unavailable.','Medidor de audio no disponible.'));
  ctx=new AudioCtx();await ctx.resume();
  if(id!==generation)return;
  const chosen=$('source').value;
  const acquired=await navigator.mediaDevices.getUserMedia({audio:chosen?{deviceId:{exact:chosen}}:true,video:false});
  if(id!==generation){acquired.getTracks().forEach(tr=>tr.stop());return}
  stream=acquired;
  const input=stream.getAudioTracks()[0];$('input').textContent=t('Microphone: ','Micrófono: ')+(input.label||t('Not reported by browser','No identificado por el navegador'));
  devices().catch(()=>{});
  const analyser=ctx.createAnalyser();analyser.fftSize=1024;ctx.createMediaStreamSource(stream).connect(analyser);
  const data=new Float32Array(analyser.fftSize);let peak=0;
  const meter=()=>{if(id!==generation||!busy)return;analyser.getFloatTimeDomainData(data);let sum=0;for(const v of data)sum+=v*v;const rms=Math.sqrt(sum/data.length);const value=rms?Math.max(0,Math.min(1,(20*Math.log10(rms)+60)/60)):0;peak=Math.max(peak,value);$('level').value=value;raf=requestAnimationFrame(meter)};
  const chunks=[];recorder=new MediaRecorder(stream);
  recorder.ondataavailable=e=>{if(e.data.size)chunks.push(e.data)};
  recorder.onstop=()=>{
   if(id!==generation)return;
   const blob=new Blob(chunks,{type:recorder.mimeType||chunks[0]?.type||'audio/mp4'});
   release();$('level').value=peak;
   if(!blob.size){status('No audio captured. Check microphone access.','No se capturó audio. Revisa el acceso al micrófono.');return}
   url=URL.createObjectURL(blob);$('sample').src=url;$('sample').hidden=false;
   if(peak>=.25)status('Signal detected. Play your recording below.','Se detectó señal. Reproduce tu grabación abajo.');
   else status('Very low or no signal. Check your microphone.','Señal muy baja o ausente. Revisa tu micrófono.');
  };
  recorder.onerror=()=>{if(id!==generation)return;discard();status('Recording failed.','Error al grabar.')};
  recorder.start();status('Speak now — recording 5 seconds.','Habla ahora — grabando 5 segundos.');meter();
  timer=setTimeout(()=>{if(id===generation&&recorder?.state==='recording')recorder.stop()},5000);
 }catch(e){if(id!==generation)return;discard();status('Microphone test failed: '+e.message,'Error en la prueba: '+e.message)}
};
$('stop').onclick=()=>{discard();status('Test stopped.','Prueba detenida.')};
$('source').onchange=()=>{discard();status('Press Record to test the selected microphone.','Presiona Grabar para probar el micrófono seleccionado.')};
document.addEventListener('visibilitychange',()=>{if(document.hidden){discard();status('Test cleared when the tab was hidden.','Prueba eliminada al ocultar la pestaña.')}});
window.addEventListener('pagehide',discard);
