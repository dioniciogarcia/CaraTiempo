import {createPointer} from './pointer.js?v=1';
import {createAccountCallLifecycle} from './account-call.js?v=53';
import {RawAudio} from './pcm.js?v=92';
import {Recovery,signalDelay} from './recovery.js?v=100';
import {attachRemoteTrack,remotePlayout,configureReceiverBuffer,SyncTracker,syncVideoProfile} from './av-sync.js?v=92';
import {VIDEO_PROFILES,opusSDP,preferCodec,capSender,cameraConstraints,bitrateDelta,tuneCamera,speakerMicId} from './media.js?v=31';
import {outputOptions,setOutput} from './output.js';
const $=id=>document.getElementById(id);
const pointerButton=document.createElement('button');pointerButton.id='ctPointer';pointerButton.type='button';pointerButton.textContent='Pointer';pointerButton.hidden=true;document.body.append(pointerButton);
const pointer=createPointer($('remoteVideo'),$('localVideo'),pointerButton);
let dialingContext=null,dialingTimer=0,dialing=false,dialSounds=[];
function stopDialing(){
 dialing=false;clearInterval(dialingTimer);dialingTimer=0;
 for(const s of dialSounds)try{s.stop()}catch{}dialSounds=[];if(dialingContext)dialingContext.suspend().catch(()=>{});
}
function startDialing(){
 if(dialing)return;dialing=true;
 try{const AC=window.AudioContext||window.webkitAudioContext;if(!AC)return;dialingContext ||= new AC();
  const pulse=()=>{if(!dialing||dialingContext.state!=='running')return;const now=dialingContext.currentTime;
   for(const freq of [440,480]){const osc=dialingContext.createOscillator(),gain=dialingContext.createGain();gain.gain.value=.045;osc.frequency.value=freq;osc.connect(gain).connect(dialingContext.destination);dialSounds.push(osc);osc.onended=()=>{dialSounds=dialSounds.filter(s=>s!==osc);osc.disconnect();gain.disconnect()};osc.start(now);osc.stop(now+1.8)}
  };
  dialingContext.resume().then(()=>{if(dialing){pulse();dialingTimer=setInterval(pulse,4500)}}).catch(()=>{});
 }catch{}
}
const strings={
 en:{room:'Private room',password:'Room password',show:'Show',hide:'Hide',remember:'Remember on this device',rememberHint:'Only on a device you trust; stored in this browser.',join:'Join',you:'You',peer:'Other person',mute:'Mute',unmute:'Unmute',leave:'Leave',enableAudio:'Tap to hear audio',jitter:'Jitter',loss:'Lost packets',avg:'Average',settings:'Audio, video and connection',mode:'Connection mode',auto:'Automatic',direct:'Direct only',relay:'Relay only',preset:'Opus quality',balanced:'Balanced',latency:'Low latency (experimental)',high:'High quality',presetHint:'Presets are best-effort; browser support varies.',device:'Microphone',default:'System default',echo:'Echo cancellation',noise:'Noise suppression',gain:'Automatic gain control',wake:'Keep screen on',next:'Audio and connection changes apply on your next join.',private:'Encrypted media · No recordings',idle:'Ready to join',idleMsg:'Join whenever you’re ready to talk.',waiting:'In room',waitingMsg:'Waiting for the other person…',connecting:'Connecting',connectingMsg:'Establishing your voice connection…',connected:'Connected',connectedMsg:'You can hear each other now.',reconnect:'Reconnecting',reconnectMsg:'Connection interrupted. Trying again…',left:'You left the room.',passwordError:'Incorrect room password.',full:'Two sessions are occupying the room. Close other tabs or reset the room if needed.',resetJoin:'Reset room and join',resetConfirm:'Disconnect everyone already in this room and start a new session?',replaced:'This session was replaced by another connection or a room reset.',expired:'Your previous connection expired. Join again.',rate:'Too many attempts. Try again in a minute.',relayError:'TURN relay is unavailable. Try Automatic or Direct only.',micError:'Microphone unavailable. Check permissions and try again.',micLost:'Microphone disconnected. Please join again.',micOn:'Mic on',micOff:'Muted',online:'Connected',offline:'Waiting',localRoute:'Direct · likely local',internetRoute:'Direct · internet',directRoute:'Direct P2P',relayRoute:'Cloudflare relay',unknownRoute:'Finding route…',good:'Good',fair:'Fair',poor:'Poor',statsNote:'RTT is network round-trip, not total voice delay.',localNote:'Local path inferred from ICE candidates.',wakeUnsupported:'Screen wake lock is unavailable in this browser.',wakeFailed:'Could not keep screen awake.',wakeOn:'Screen will stay awake while visible.',joinError:'Could not connect. Retrying…',micStarting:'Requesting microphone…',relayUnavailable:'Relay is not active on this deployment.',conflict:'Connection modes conflict. Use Automatic on both devices.',output:'Audio output',systemOutput:'System default',speaker:'Speakerphone',pickOutput:'Choose device',outputUnsupported:'This browser does not expose audio output switching. Use your phone or computer audio controls, if available.',outputNoSpeaker:'No separate loudspeaker is exposed. Use the system audio route or choose a listed output.',outputHint:'Select a speaker or headset. Actual routing depends on your device.',outputSelected:'Output requested successfully. Verify the sound comes from that device.',outputFailed:'The browser could not switch outputs. Try the system audio controls.',outputGone:'Selected output disconnected. Switched back to the system default.',outputUnknown:'Available output',outputSystem:'System controlled',engine:'Audio engine',pcmPreferred:'Uncompressed PCM (preferred)',opusOnly:'Opus only',pcmHint:'Both devices need PCM support; otherwise Opus stays active.',depth:'PCM bit depth',channels:'Audio channels',mono:'Mono',stereo:'Stereo (if microphone supports it)',buffer:'PCM buffer',videoProfile:'Video quality',videoCodec:'Video codec',videoHint:'Resolution, FPS and codec are targets; actual performance depends on both devices.',pcmNegotiating:'Negotiating PCM; Opus is available.',pcmUnavailable:'PCM unavailable or not selected on both devices. Using Opus.',pcmFailed:'PCM interrupted. Using Opus.',pcm:'PCM active',opus:'Opus',cameraOn:'Camera',cameraOff:'Camera',flipCamera:'Flip camera',hidePreview:'Hide my picture',showPreview:'Show my picture',remoteCameraOff:'Other camera is off',fullscreen:'Full screen',videoUnavailable:'Video is not negotiated yet. Join with the latest version on both devices.',videoDenied:'Camera unavailable or permission denied. Voice is still connected.',videoBusy:'Opening camera…',videoLimited:'Camera is below the requested resolution or frame rate.',fullscreenUnavailable:'Full screen is unavailable here. You can rotate your phone.',bufferActual:'Audio buffer',audioRate:'Audio bitrate RX',videoTx:'Video sent',videoRx:'Video received',pcmUnstable:'PCM remained intermittent. Using Opus for stability.',adaptiveHint:'PCM grows its buffer when packets arrive late.',opusBuffer:'Opus buffer',speakerMic:'Use speakerphone mic on next join',speakerMicSelected:'Speakerphone microphone selected. Leave and rejoin to apply.',speakerMicHint:'On some Android phones, selecting the speakerphone microphone can also change the output. Verify by listening.',discoverMics:'Detect microphones',micFound:'Microphones detected. Choose your preferred input.',micPermission:'Microphone permission is needed to detect devices.',videoPriority:'When it is slow, keep',fpsPriority:'Smooth motion',resolutionPriority:'Sharp picture',bufferTarget:'Buffer target / min',pcmHealth:'PCM gaps / late',capture:'Camera capture',limitation:'Video limitation',encoder:'Encoder / encode time',availableRate:'Available send rate',qualityNone:'None reported',qualityCPU:'CPU / encoder',qualityBandwidth:'Bandwidth / congestion',qualityOther:'Other',qualityUnknown:'Not reported',cameraMax:'max FPS'},
 es:{room:'Sala privada',password:'Contraseña de la sala',show:'Ver',hide:'Ocultar',remember:'Recordar en este dispositivo',rememberHint:'Solo en un dispositivo de confianza; se guarda en este navegador.',join:'Entrar',you:'Tú',peer:'Otra persona',mute:'Silenciar',unmute:'Activar',leave:'Salir',enableAudio:'Toca para escuchar',jitter:'Variación',loss:'Paquetes perdidos',avg:'Promedio',settings:'Audio, video y conexión',mode:'Modo de conexión',auto:'Automático',direct:'Solo directa',relay:'Solo relay',preset:'Calidad de Opus',balanced:'Equilibrado',latency:'Baja latencia (experimental)',high:'Alta calidad',presetHint:'Los perfiles dependen del navegador.',device:'Micrófono',default:'Predeterminado',echo:'Cancelación de eco',noise:'Reducción de ruido',gain:'Control automático de ganancia',wake:'Mantener pantalla encendida',next:'Los cambios se aplican al volver a entrar.',private:'Audio y video cifrados · Sin grabaciones',idle:'Listo para entrar',idleMsg:'Entra cuando quieras hablar.',waiting:'En la sala',waitingMsg:'Esperando a la otra persona…',connecting:'Conectando',connectingMsg:'Estableciendo la conexión de voz…',connected:'Conectados',connectedMsg:'Ya pueden escucharse.',reconnect:'Reconectando',reconnectMsg:'Conexión interrumpida. Reintentando…',left:'Saliste de la sala.',passwordError:'Contraseña incorrecta.',full:'Dos sesiones ocupan la sala. Cierra otras pestañas o reinicia la sala.',resetJoin:'Reiniciar sala y entrar',resetConfirm:'¿Desconectar a todos y entrar en una sesión nueva?',replaced:'Otra conexión o un reinicio reemplazó esta sesión.',expired:'Tu conexión anterior expiró. Vuelve a entrar.',rate:'Demasiados intentos. Espera un minuto.',relayError:'Relay TURN no disponible. Prueba Automático o Solo directa.',micError:'Micrófono no disponible. Revisa los permisos e intenta de nuevo.',micLost:'Micrófono desconectado. Vuelve a entrar.',micOn:'Mic. activo',micOff:'Silenciado',online:'Conectado',offline:'Esperando',localRoute:'Directa · probable local',internetRoute:'Directa · internet',directRoute:'Directa P2P',relayRoute:'Relay Cloudflare',unknownRoute:'Buscando ruta…',good:'Buena',fair:'Regular',poor:'Mala',statsNote:'RTT es ida y vuelta de red, no el retraso total de voz.',localNote:'Ruta local inferida con candidatos ICE.',wakeUnsupported:'El navegador no permite mantener la pantalla encendida.',wakeFailed:'No se pudo mantener la pantalla encendida.',wakeOn:'La pantalla seguirá encendida mientras esté visible.',joinError:'No se pudo conectar. Reintentando…',micStarting:'Solicitando micrófono…',relayUnavailable:'El relay no está activo en esta instalación.',conflict:'Los modos no coinciden. Usa Automático en ambos dispositivos.',output:'Salida de audio',systemOutput:'Predeterminada del sistema',speaker:'Altavoz',pickOutput:'Elegir dispositivo',outputUnsupported:'El navegador no permite cambiar la salida de audio. Usa los controles de audio del dispositivo, si están disponibles.',outputNoSpeaker:'No hay un altavoz separado disponible. Usa la salida del sistema o elige un dispositivo de la lista.',outputHint:'Elige un altavoz o auriculares. La salida real depende de tu dispositivo.',outputSelected:'Salida solicitada correctamente. Verifica por dónde se escucha el audio.',outputFailed:'No se pudo cambiar la salida. Prueba los controles del sistema.',outputGone:'Salida desconectada. Se volvió a la salida predeterminada.',outputUnknown:'Salida disponible',outputSystem:'Control del sistema',engine:'Motor de audio',pcmPreferred:'PCM sin comprimir (preferido)',opusOnly:'Solo Opus',pcmHint:'Ambos dispositivos deben permitir PCM; si no, se utiliza Opus.',depth:'Profundidad PCM',channels:'Canales de audio',mono:'Mono',stereo:'Estéreo (si el micrófono lo permite)',buffer:'Búfer de PCM',videoProfile:'Calidad de video',videoCodec:'Códec de video',videoHint:'Resolución, FPS y códec son objetivos; dependen de ambos dispositivos.',pcmNegotiating:'Negociando PCM; Opus está disponible.',pcmUnavailable:'PCM no disponible en ambos dispositivos. Usando Opus.',pcmFailed:'PCM interrumpido. Usando Opus.',pcm:'PCM activo',opus:'Opus',cameraOn:'Cámara',cameraOff:'Cámara',flipCamera:'Girar cámara',hidePreview:'Ocultar mi imagen',showPreview:'Mostrar mi imagen',remoteCameraOff:'La otra cámara está apagada',fullscreen:'Pantalla completa',videoUnavailable:'Video aún no negociado. Entra con la versión actual en ambos dispositivos.',videoDenied:'Cámara no disponible o permiso denegado. La voz sigue conectada.',videoBusy:'Abriendo cámara…',videoLimited:'Cámara por debajo de la resolución o FPS solicitados.',fullscreenUnavailable:'Pantalla completa no disponible. Puedes girar el teléfono.',bufferActual:'Búfer de audio',audioRate:'Bitrate de audio RX',videoTx:'Video enviado',videoRx:'Video recibido',pcmUnstable:'PCM siguió entrecortado. Usando Opus por estabilidad.',adaptiveHint:'PCM aumenta el búfer cuando los paquetes llegan tarde.',opusBuffer:'Búfer de Opus',speakerMic:'Usar micrófono de altavoz al volver',speakerMicSelected:'Micrófono de altavoz seleccionado. Sal y vuelve a entrar.',speakerMicHint:'En algunos Android, elegir el micrófono de altavoz cambia la salida. Verifica escuchando.',discoverMics:'Detectar micrófonos',micFound:'Micrófonos detectados. Elige tu entrada.',micPermission:'Se necesita permiso para detectar micrófonos.',videoPriority:'Si va lento, mantener',fpsPriority:'Fluidez',resolutionPriority:'Nitidez',bufferTarget:'Búfer objetivo / mínimo',pcmHealth:'Huecos PCM / tardíos',capture:'Captura de cámara',limitation:'Límite de video',encoder:'Codificador / tiempo',availableRate:'Ancho de banda de envío',qualityNone:'Ninguno reportado',qualityCPU:'CPU / codificador',qualityBandwidth:'Ancho de banda / congestión',qualityOther:'Otro',qualityUnknown:'No reportado',cameraMax:'FPS máx.'}
};
strings.en.reply_work=strings.es.reply_work='No puedo responder ahora, estoy trabajando.';
strings.en.reply_later=strings.es.reply_later='Te llamo más tarde.';
strings.en.reply_busy=strings.es.reply_busy='Estoy ocupada/o en este momento.';
strings.en.reply_driving=strings.es.reply_driving='Estoy conduciendo. Te llamo después.';
function read(k,f){try{return JSON.parse(localStorage.getItem('vr2.'+k))??f}catch{return f}}
function save(k,v){try{if(v===null)localStorage.removeItem('vr2.'+k);else localStorage.setItem('vr2.'+k,JSON.stringify(v))}catch{}}
let deviceId=read('browserId',null);if(typeof deviceId!=='string'||!/^([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$/i.test(deviceId)){deviceId=crypto.randomUUID();save('browserId',deviceId)}
let resetOnJoin=false;
let invite='';
const roomParam=new URLSearchParams(location.search).get('call')||'';
const accountRoom=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(roomParam)?roomParam:'';
// Inside Contacts (shell.js) the call starts by itself and closes back into it; opened directly it works as before.
let shell=null;try{if(window.parent!==window)shell=window.parent.ctShell||null}catch{}
let accountToken='';if(accountRoom)try{accountToken=localStorage.getItem('ct.token')||sessionStorage.getItem('ct.token')||''}catch{}
const accountCall=!!accountRoom,autoJoin=accountCall&&!!shell;
const callLifecycle=createAccountCallLifecycle({roomId:accountRoom,token:accountToken,navigate:url=>shell?shell.close():location.replace(url),storeMessage:msg=>{try{sessionStorage.setItem('ct.callResult',msg)}catch{}}});
if(accountCall&&!accountToken){if(shell)shell.close();else location.replace('/accounts')}
let callContext=null;try{const c=JSON.parse(sessionStorage.getItem('ct.callContext'));if(c?.id===accountRoom&&typeof c.name==='string'&&c.name.length<=80)callContext=c}catch{}
try{
 const fromLink=new URLSearchParams(location.hash.slice(1)).get('invite');
 if(!accountCall&&fromLink&&/^[a-f0-9]{64}$/.test(fromLink)){invite=fromLink;sessionStorage.setItem('vr.invite',invite);const url=new URL(location.href);url.searchParams.set('room','1');url.hash='';history.replaceState(null,'',url.pathname+url.search)}
 else invite=accountCall?'':sessionStorage.getItem('vr.invite')||'';
}catch{}

let lang=read('lang',navigator.language?.startsWith('es')?'es':'en');if(!strings[lang])lang='en';
strings.en.inviteHint=accountCall?'Contact call':'Private invitation · No password needed';strings.es.inviteHint=accountCall?'Llamada de contacto':'Invitación privada · Sin contraseña';
strings.en.inviteInvalid='This invitation has expired or is already used. Ask for a new link.';strings.es.inviteInvalid='La invitación venció o ya fue utilizada. Solicita otro enlace.';
strings.en.accountInvalid='Call unavailable or account expired. Return to Contacts.';strings.es.accountInvalid='Llamada no disponible. Regresa a Contactos.';
if(accountCall){strings.en.room='Contact call';strings.es.room='Llamada de contacto';strings.en.join='Join';strings.es.join='Entrar';strings.en.leave='End';strings.es.leave='Finalizar';}
strings.en.callEnded='Call ended.';strings.es.callEnded='Llamada finalizada.';
Object.assign(strings.en,{callDeclined:'Call declined.',noAnswer:'No answer.',callFailed:'The call could not connect.'});Object.assign(strings.es,{callDeclined:'Llamada rechazada.',noAnswer:'Sin respuesta.',callFailed:'La llamada no se pudo conectar.'});
strings.en.deviceBusy='Answered on another device.';strings.es.deviceBusy='Contestada en otro dispositivo.';
Object.assign(strings.en,{floating:'Small floating window',showContacts:'Show contacts',hideContacts:'Hide contacts',micTestLink:'Test your microphone',back:'Back to Contacts',close:'Close',settingsShort:'Settings',details:'Call details',sound:'Sound',fit:'Show the whole video',fill:'Fill the screen',cameraPrompt:'Turn on camera',theme:'Appearance',themeSystem:'Same as phone',themeLight:'Light',themeDark:'Dark',language:'Language',videoTitle:'Video',audioTitle:'Audio',micTitle:'Microphone',connectionTitle:'Connection',minimum:'Lowest',maximum:'Highest',invited:'You’re invited',cancel:'Cancel',voiceCall:'CaraTiempo voice call',videoCall:'CaraTiempo video call'});
Object.assign(strings.es,{floating:'Ventana flotante pequeña',showContacts:'Mostrar contactos',hideContacts:'Ocultar contactos',micTestLink:'Prueba tu micrófono',back:'Volver a Contactos',close:'Cerrar',settingsShort:'Ajustes',details:'Detalles de la llamada',sound:'Sonido',fit:'Ver el video completo',fill:'Llenar la pantalla',cameraPrompt:'Activar cámara',theme:'Apariencia',themeSystem:'Igual que el teléfono',themeLight:'Claro',themeDark:'Oscuro',language:'Idioma',videoTitle:'Video',audioTitle:'Audio',micTitle:'Micrófono',connectionTitle:'Conexión',minimum:'Mínimo',maximum:'Máximo',invited:'Te invitaron',cancel:'Cancelar',voiceCall:'Llamada de voz de CaraTiempo',videoCall:'Videollamada de CaraTiempo'});
if(accountCall){
 // The one who placed the call hears it ringing; the one who answered is just connecting.
 strings.en.waitingMsg=callContext?.outgoing?'Calling…':'Connecting…';strings.es.waitingMsg=callContext?.outgoing?'Llamando…':'Conectando…';
 strings.en.connectingMsg='Connecting…';strings.es.connectingMsg='Conectando…';
 strings.en.idleMsg=strings.en[callContext?.video?'videoCall':'voiceCall'];strings.es.idleMsg=strings.es[callContext?.video?'videoCall':'voiceCall'];
}
Object.assign(strings.en,{opusVideo:'Opus · synchronized video audio',pcmPreferred:'Uncompressed PCM (voice only)',pcmHint:'PCM is available for voice-only calls when both devices support it. Video uses Opus.',avSync:'A/V sync estimate',audioAhead:'Audio ahead',videoAhead:'Video ahead',inSync:'Near sync',syncUnsupported:'Waiting for reliable timing',syncProfile:'iPhone compatibility · up to 1080p/30',syncReduced:'Video reduced for stability · up to 720p/30'});
Object.assign(strings.es,{opusVideo:'Opus · audio sincronizado con video',pcmPreferred:'PCM sin comprimir (solo voz)',pcmHint:'PCM está disponible para llamadas de voz cuando ambos dispositivos lo admiten. El video usa Opus.',avSync:'Estimación de sincronía A/V',audioAhead:'Audio adelantado',videoAhead:'Video adelantado',inSync:'Casi sincronizado',syncUnsupported:'Esperando una medición fiable',syncProfile:'Compatibilidad con iPhone · hasta 1080p/30',syncReduced:'Video reducido para mayor estabilidad · hasta 720p/30'});
Object.assign(strings.en,{reconnect:'Reconnecting…',restored:'Connection restored',connectionLost:'Connection lost.',addPeople:'Add people',addUnavailable:'The other person needs the latest CaraTiempo app or website. Watches and TVs can only do one-to-one calls.',addFailed:'Could not add people. Try again.'});
Object.assign(strings.es,{reconnect:'Reconectando…',restored:'Conexión restablecida',connectionLost:'Se perdió la conexión.',addPeople:'Añadir personas',addUnavailable:'La otra persona necesita la app o el sitio más recientes de CaraTiempo. En relojes y televisores solo hay llamadas de dos.',addFailed:'No se pudo añadir. Intenta de nuevo.'});
const t=k=>strings[lang][k]||k;
let state='idle',message='idleMsg',route='unknownRoute',grade='',wakeMsg='',relayAvailable=false;
let active=false,joining=false,ws=null,pc=null,stream=null,pair=null,servers=[],config=null,pass='',muted=false,started=0,connected=false;
// Repairs of the connection (recovery.js), and adding people to the call (group-call.js).
const recovery=new Recovery();
let roomReady=false,peerAway=false,interrupted=false,restoredUntil=0,flowing=true,probeTimer;
let upgrade=null,peerUser='',group=null,groupModule=null,picker=null,promoting=null,noteTimer;
// Offer and answer have been exchanged, so this connection can be repaired and resumed.
const negotiated=()=>!!pc&&!!pair&&!!pc.currentRemoteDescription;
let raw=null,audioMode='opus',opusRemote=null,pcmRemote=null,videoLocked=false,videoTrack=null,remoteVideoTrack=null,receivedVideoTrack=null,remoteCameraOn=null,videoTransceiver=null,videoBusy=false,videoNote='',previewHidden=false,facing='user',mediaEpoch=0;
let lastMedia={},rawLast=null,cameraUsed=false;
const iosVideo=/iPhone|iPad|iPod/i.test(navigator.userAgent)||(/Macintosh/i.test(navigator.userAgent)&&navigator.maxTouchPoints>1);
const syncTracker=new SyncTracker();
let peerSyncSafe=false,videoReduced=false,pressureSamples=0;
function selectedVideoProfile(){return syncVideoProfile(VIDEO_PROFILES[config?.videoProfile]||VIDEO_PROFILES['1080p60'],iosVideo||peerSyncSafe,videoReduced)}
async function applySyncProfile(){
 const track=videoTrack;if(!track)return;
 const profile=selectedVideoProfile();
 try{await track.applyConstraints(cameraConstraints(profile,facing))}catch{}
 if(track===videoTrack){await configureVideoSender();renderMedia()}
}

let retryTimer,joinTimer,pingAt=0,lastPong=0,attempt=0,queued=[],chain=Promise.resolve(),wakeLock=null,wakeBusy=false,statsBusy=false;
let measures={min:Infinity,max:0,sum:0,n:0},lastIn=null;
const configIds=['mode','preset','device','echo','noise','gain','wake','engine','depth','channels','buffer','opusBuffer','videoProfile','videoCodec','videoPriority'];
for(const id of configIds){const v=read(id==='preset'?'preset3':id==='buffer'?'buffer31':id,null);if(v!==null&&id!=='device'){if($(id).type==='checkbox')$(id).checked=!!v;else if([...$(id).options].some(o=>o.value===v))$(id).value=v}}
const remembered=(invite||accountCall)?'':read('password','');if(typeof remembered==='string'&&remembered){$('password').value=remembered;$('remember').checked=true}
if(invite||accountCall){
 $('passwordFields').hidden=true;$('password').required=false;$('resetJoin').hidden=true;
 $('inviteHint').hidden=false;
}
$('remember').onchange=()=>{if(!$('remember').checked)save('password',null)};
$('theme').value=window.ctTheme.get();
$('theme').onchange=()=>window.ctTheme.set($('theme').value);
let savedOutput=read('output',''),outputs=[],outputId='',outputStatus='',outputBusy=false,micSpeaker='',micStatus='',speakerMicStatus='';
const canRoute=()=>typeof $('remote').setSinkId==='function'&&typeof $('remoteVideo').setSinkId==='function';
async function routeOutput(id){
 const a=await setOutput($('remote'),id);if(!a.ok)return a;
 const v=await setOutput($('remoteVideo'),id);if(!v.ok){await setOutput($('remote'),outputId);return v}
 await group?.setOutput(id);
 return a
}
function renderOutput(){
 const selected=outputs.find(x=>x.id===outputId);
 $('outputSummary').textContent=canRoute()?(selected?.label|| (outputId?t('outputUnknown'):t('systemOutput'))):t('outputSystem');
 $('outputDevice').disabled=!canRoute()||outputBusy;
 $('speaker').hidden=!canRoute()||!outputs.some(o=>o.speaker);$('speaker').disabled=outputBusy;
 $('pickOutput').hidden=!canRoute()||typeof navigator.mediaDevices?.selectAudioOutput!=='function';$('pickOutput').disabled=outputBusy;
 $('speakerMic').hidden=!micSpeaker||canRoute()&&outputs.some(o=>o.speaker);$('speakerMicNote').hidden=!micSpeaker;$('speakerMicNote').textContent=t(speakerMicStatus||'speakerMicHint');$('micHint').textContent=micStatus?t(micStatus):(micSpeaker?t('speakerMicHint'):'');
 $('outputNote').textContent=t(outputStatus||(!canRoute()?'outputUnsupported':outputs.some(o=>o.speaker)?'outputHint':'outputNoSpeaker'));
}
function renderMedia(){
 const pcmActive=audioMode==='pcm';
 $('engineBadge').textContent=pcmActive?t('pcm'):'Opus';
 $('engineNote').textContent=['pcmUnavailable','pcmFailed','pcmNegotiating','pcmUnstable','opusVideo'].includes(audioMode)?t(audioMode):'';
 $('audioFormat').textContent=pcmActive&&raw?.peerFormat?'48 kHz · '+raw.peerFormat.depth+'-bit · '+(raw.peerFormat.channels===2?t('stereo').split(' (')[0]:t('mono')):'';
 $('camera').textContent=t(videoTrack?'cameraOff':'cameraOn');$('camera').setAttribute('aria-pressed',String(!!videoTrack));
 $('camera').disabled=videoBusy||(!connected&&!videoTrack);$('flip').hidden=!videoTrack;$('flip').disabled=videoBusy;
 $('preview').hidden=!videoTrack;$('preview').textContent=t(previewHidden?'showPreview':'hidePreview');
 $('localVideo').hidden=!videoTrack||previewHidden;
 $('videoStage').hidden=!videoTrack&&!remoteVideoTrack;pointer.show(!!remoteVideoTrack&&connected&&!group);
 $('videoPlaceholder').hidden=!!remoteVideoTrack&&!remoteVideoTrack.muted&&remoteVideoTrack.readyState==='live';
 $('videoStats').hidden=!videoTrack&&!remoteVideoTrack;
 // A slightly smaller picture is a detail, not something to interrupt a call with.
 $('videoNote').textContent=videoNote&&videoNote!=='videoLimited'?t(videoNote):'';$('videoDetail').textContent=[videoNote==='videoLimited'?t(videoNote):'',videoTrack&&(iosVideo||peerSyncSafe)?t(videoReduced?'syncReduced':'syncProfile'):''].filter(Boolean).join(' · ');
 syncView();
}
// Tells the stylesheet what is on screen. Display only: nothing here affects the call.
function syncView(){
 const d=document.body.dataset;
 if(group)return;
 d.phase=active?'active':joining?'joining':'idle';d.state=state;d.kind=accountCall?'contact':invite?'invite':'room';
 d.auto=String(autoJoin);d.connected=String(connected||started>0);
 // A short interruption keeps the clock and the picture; only this line says what is happening.
 d.link=active&&started&&!connected?'reconnecting':active&&connected&&Date.now()<restoredUntil?'restored':'';
 const link=d.link==='reconnecting'?t('reconnect'):d.link?t('restored'):'';if($('linkNote').textContent!==link)$('linkNote').textContent=link;
 $('addPeople').hidden=!(accountCall&&connected&&upgrade!==null);d.muted=String(muted);d.wants=callContext?.video?'video':'voice';
 d.remote=String(active&&!!remoteVideoTrack);d.local=String(!!videoTrack&&!previewHidden);
 d.problem=String(!active&&!joining&&!['idleMsg','left','callEnded','callDeclined','noAnswer','connectionLost'].includes(message));
 $('cameraPrompt').hidden=!(accountCall&&callContext?.video&&connected&&!videoTrack&&!videoBusy&&!cameraUsed);
 $('orbLetter').textContent=accountCall&&callContext?callContext.name.charAt(0).toUpperCase():'';
}
function syncRemotePlayout(){
 const mode=remotePlayout({opus:opusRemote,pcm:pcmRemote,video:!!remoteVideoTrack,mode:audioMode});
 const audio=$('remote'),video=$('remoteVideo');
 const playing=mode.video?video:audio,other=mode.video?audio:video;
 // Keep only one audible element. In video mode, audio and picture share the same stream.
 other.muted=true;if(other.srcObject){other.pause();other.srcObject=null}
 playing.muted=false;
 if(playing.srcObject!==mode.stream){playing.srcObject=mode.stream;if(mode.stream)playRemote()}
}
function switchAudio(mode,media){
 audioMode=mode;pcmRemote=mode==='pcm'?media:null;
 if(mode==='opusVideo'){videoLocked=true;configureReceiverBuffer(pc,true,config?.opusBuffer)}
 syncRemotePlayout();renderMedia()
}
function lockVideoAudio(){
 videoLocked=true;
 configureReceiverBuffer(pc,true,config?.opusBuffer);
 raw?.forceOpus();
 if(audioMode!=='opusVideo')switchAudio('opusVideo',null);
}
function render(){
 document.documentElement.lang=lang;
 for(const e of document.querySelectorAll('[data-t]'))e.textContent=t(e.dataset.t);
 if(accountCall){$('callHeading').textContent=callContext?callContext.name.charAt(0).toUpperCase()+callContext.name.slice(1):t('room');$('cancelAccountCall').hidden=active||(joining&&!autoJoin);$('cancelAccountCall').textContent=t('cancel')}
 else if(invite&&!active&&!joining)$('callHeading').textContent=t('invited');
 $('language').value=lang;
 for(const e of document.querySelectorAll('[data-l]'))e.setAttribute('aria-label',t(e.dataset.l));
 $('state').textContent=t(state);$('dot').dataset.state=state;
 $('status').textContent=t(message);$('resetJoin').hidden=!!invite||accountCall||active||joining||message!=='full';$('localStatus').textContent=t(muted?'micOff':'micOn');
 $('remoteStatus').textContent=t(connected?'online':'offline');
 $('mute').textContent=t(muted?'unmute':'mute');$('mute').setAttribute('aria-pressed',String(muted));{const hidden=$('password').type==='password';$('show').className='round '+(hidden?'i-eye':'i-eye-off');$('show').setAttribute('aria-label',t(hidden?'show':'hide'))}
 $('route').textContent=t(route);$('quality').textContent=grade?t(grade):'—';$('quality').className='qbadge '+grade;
 $('routeNote').textContent=t('statsNote')+(route==='localRoute'?' '+t('localNote'):'')+(active&&!relayAvailable&&config?.mode==='auto'?' '+t('relayUnavailable'):'');
 $('wakeNote').textContent=wakeMsg?t(wakeMsg):'';renderOutput();renderMedia();
}
function setState(s,m){state=s;message=m;if(s==='waiting'&&accountCall&&callContext?.outgoing&&!started)startDialing();else stopDialing();render()}
$('language').onchange=()=>{lang=$('language').value;save('lang',lang);render()};
$('show').onclick=()=>{$('password').type=$('password').type==='password'?'text':'password';render()};
render();
async function enumerate(){
 try{
 const list=await navigator.mediaDevices.enumerateDevices(), selected=$('device').value||read('device','');
 micSpeaker=speakerMicId(list);
 const first=document.createElement('option');first.value='';first.dataset.t='default';first.textContent=t('default');$('device').replaceChildren(first);
 let i=0;for(const d of list.filter(d=>d.kind==='audioinput'&&d.deviceId&&d.deviceId!=='default')){const o=document.createElement('option');o.value=d.deviceId;o.textContent=d.label||('Mic '+(++i));$('device').append(o)}
 if([...$('device').options].some(o=>o.value===selected))$('device').value=selected;renderOutput();
 }catch{}
}
async function refreshOutputs(){
 if(!canRoute()){renderOutput();return}
 try {
 const list=await navigator.mediaDevices.enumerateDevices();outputs=outputOptions(list);
 const select=$('outputDevice');const first=document.createElement('option');first.value='';first.dataset.t='systemOutput';first.textContent=t('systemOutput');select.replaceChildren(first);
 outputs.forEach((o,i)=>{const opt=document.createElement('option');opt.value=o.id;opt.textContent=o.label||(t('outputUnknown')+' '+(i+1));select.append(opt)});
 if(outputId&&!outputs.some(o=>o.id===outputId)){
  const result=await routeOutput('');if(result.ok){outputId=result.id;outputStatus='outputGone'}else outputStatus='outputFailed';
 }
 // Use the speakers chosen last time, once, if they are connected.
 if(savedOutput&&!outputId){const id=savedOutput;if(outputs.some(o=>o.id===id)){savedOutput='';const result=await routeOutput(id);if(result.ok)outputId=result.id}}
 select.value=outputId;renderOutput()
 }catch{renderOutput()}
}
async function chooseOutput(id){
 if(outputBusy)return;outputBusy=true;renderOutput();
 try{
 const result=await routeOutput(id);
 if(result.ok){outputId=result.id;savedOutput='';save('output',outputId);outputStatus='outputSelected';await refreshOutputs()}else outputStatus=result.reason==='unsupported'?'outputUnsupported':'outputFailed';
 }finally{outputBusy=false;$('outputDevice').value=outputId;renderOutput()}
}
$('outputToggle').onclick=()=>{$('outputPanel').showModal();refreshOutputs()};
$('outputDevice').onchange=()=>chooseOutput($('outputDevice').value);
$('speaker').onclick=()=>{const speaker=outputs.find(x=>x.speaker);if(speaker)chooseOutput(speaker.id)};
$('pickOutput').onclick=async()=>{
 if(outputBusy||!canRoute()||typeof navigator.mediaDevices?.selectAudioOutput!=='function')return;
 outputBusy=true;renderOutput();
 try{const device=await navigator.mediaDevices.selectAudioOutput();const result=await routeOutput(device.deviceId);if(result.ok){outputId=result.id;savedOutput='';save('output',outputId);outputStatus='outputSelected';await refreshOutputs()}else outputStatus='outputFailed'}catch{outputStatus='outputFailed'}finally{outputBusy=false;renderOutput()}
};
$('speakerMic').onclick=()=>{if(micSpeaker){$('device').value=micSpeaker;save('device',micSpeaker);speakerMicStatus='speakerMicSelected';renderOutput()}};
$('discoverMics').onclick=async()=>{let temp;try{temp=await navigator.mediaDevices.getUserMedia({audio:true,video:false});await enumerate();micStatus='micFound'}catch{micStatus='micPermission'}finally{temp?.getTracks().forEach(x=>x.stop());renderOutput()}};
enumerate();refreshOutputs();navigator.mediaDevices?.addEventListener?.('devicechange',()=>{enumerate();refreshOutputs()});
for(const id of configIds)$(id).addEventListener('change',()=>save(id==='preset'?'preset3':id==='buffer'?'buffer31':id,$(id).type==='checkbox'?$(id).checked:$(id).value));
async function updateWake(){
 if(wakeBusy)return;
 const talking=()=>active||!!group;
 if(!talking()||!$('wake').checked||document.visibilityState!=='visible'){
  const old=wakeLock;wakeLock=null;wakeMsg='';if(old)try{await old.release()}catch{}render();return;
 }
 if(wakeLock&&!wakeLock.released)return;
 if(!navigator.wakeLock){wakeMsg='wakeUnsupported';render();return}
 wakeBusy=true;try{const lock=await navigator.wakeLock.request('screen');if(!talking()||!$('wake').checked||document.visibilityState!=='visible'){await lock.release();return}wakeLock=lock;wakeMsg='wakeOn';lock.addEventListener('release',()=>{if(wakeLock===lock){wakeLock=null;wakeMsg='';render()}})}catch{wakeMsg='wakeFailed'}finally{wakeBusy=false;render()}
}
$('wake').addEventListener('change',updateWake);
document.addEventListener('visibilitychange',()=>{updateWake();if(document.visibilityState==='visible'&&active){if(ws)probe();else{attempt=0;scheduleRetry(0)}}});
window.addEventListener('pagehide',()=>{if(group)group.finish();else if(active||joining)leave('left',false)});
window.addEventListener('pageshow',e=>{if(e.persisted&&accountCall)checkAccountRoom()});
// Another network, or the same one again: look for new paths at once instead of waiting for the call to break.
function networkChanged(){
 if(!active)return;if(pc)recovery.networkChanged(Date.now());attempt=0;
 if(ws)probe();else scheduleRetry(0);
}
// After a change of network the old socket often looks open for a minute. Ask it, and replace it if it is silent.
function probe(){
 const socket=ws;if(socket?.readyState!==1)return;
 const asked=Date.now();send({type:'ping'});clearTimeout(probeTimer);
 probeTimer=setTimeout(()=>{if(active&&ws===socket&&lastPong<asked)socketGone(socket)},3000);
}
window.addEventListener('online',networkChanged);
{const link=navigator.connection;let type=link?.type;link?.addEventListener?.('change',()=>{if(link.type!==type){type=link.type;if(type!=='none')networkChanged()}})}
function send(m){if(ws?.readyState===1)ws.send(JSON.stringify(m))}
function videoSender(){return videoTransceiver?.sender}
function sendCamera(on){if(pair)send({type:'media',pair,camera:!!on,syncSafe:iosVideo})}
function stopCamera(){
 mediaEpoch++;videoBusy=false;
 const track=videoTrack;videoTrack=null;track?.stop();
 $('localVideo').srcObject=null;
 try{videoSender()?.replaceTrack(null).catch(()=>{})}catch{}
 sendCamera(false)
 renderMedia()
}
async function configureVideoSender(){
 const sender=videoSender();if(!sender||!videoTrack||!config)return;
 const profile=selectedVideoProfile();
 await capSender(sender,profile.bitrate,profile.fps,(iosVideo||peerSyncSafe)?'balanced':config.videoPriority);
}
async function openCamera(flip=false){
 if(videoBusy||!active)return;
 if(videoTrack&&!flip){stopCamera();videoNote='';renderMedia();return}
 if(!videoTransceiver||!connected){videoNote='videoUnavailable';renderMedia();return}
 const epoch=++mediaEpoch;videoBusy=true;videoNote='videoBusy';renderMedia();
 if(flip){
  facing=facing==='user'?'environment':'user';
  const old=videoTrack;videoTrack=null;old?.stop();sendCamera(false);$('localVideo').srcObject=null;
  try{await videoSender()?.replaceTrack(null)}catch{}
 }
 const profile=selectedVideoProfile();
 let capture,track;
 try{
  capture=await navigator.mediaDevices.getUserMedia({audio:false,video:cameraConstraints(profile,facing)});
  track=capture.getVideoTracks()[0];if(!track)throw Error('camera');
  if(epoch!==mediaEpoch||!active||!videoTransceiver||!connected){track.stop();return}
  try{track.contentHint='motion'}catch{}
  lockVideoAudio();
  await videoSender().replaceTrack(track);
  if(epoch!==mediaEpoch||!active){track.stop();return}
  videoTrack=track;previewHidden=false;sendCamera(true);
  $('localVideo').srcObject=new MediaStream([track]);$('localVideo').play().catch(()=>{});
  track.addEventListener('ended',()=>{if(videoTrack===track){stopCamera();videoNote='videoDenied';renderMedia()}});
  const {settings}=await tuneCamera(track,profile,facing);
  videoNote=((settings.width&&settings.height&&Math.min(settings.width,settings.height)<Math.min(profile.width,profile.height))||(settings.frameRate&&settings.frameRate<profile.fps*.9))?'videoLimited':'';
  await configureVideoSender();
 }catch{capture?.getTracks().forEach(x=>x.stop());videoNote='videoDenied'}
 finally{if(epoch===mediaEpoch){videoBusy=false;renderMedia()}}
}
$('camera').onclick=()=>{cameraUsed=true;openCamera()};$('cameraPrompt').onclick=()=>$('camera').click();$('flip').onclick=()=>openCamera(true);
$('preview').onclick=()=>{previewHidden=!previewHidden;renderMedia()};
$('fullscreen').onclick=async()=>{try{if(document.fullscreenElement)await document.exitFullscreen();else if(document.documentElement.requestFullscreen)await document.documentElement.requestFullscreen();else if($('remoteVideo').webkitEnterFullscreen&&remoteVideoTrack)$('remoteVideo').webkitEnterFullscreen();else throw Error()}catch{videoNote='fullscreenUnavailable';renderMedia()}};
function resetStats(){syncTracker.reset();pressureSamples=0;measures={min:Infinity,max:0,sum:0,n:0};lastIn=null;lastMedia={};rawLast=null;for(const id of ['rtt','jitter','loss','min','avg','max','audioBuffer','audioRateActual','videoTx','videoRx','bufferTargetActual','pcmHealthActual','cameraActual','qualityReason','encoderActual','availableRateActual','avSyncActual'])$(id).textContent='—';route='unknownRoute';grade='';$('remoteLevel').style.width='0%';$('localLevel').style.width='0%';$('orb').classList.remove('speaking')}
function closePeer(){pointer.reset();flowing=true;raw?.resetPair();audioMode=videoLocked?'opusVideo':'opus';opusRemote=null;pcmRemote=null;remoteVideoTrack=null;receivedVideoTrack=null;remoteCameraOn=null;videoTransceiver=null;$('remoteVideo').srcObject=null;renderMedia();const p=pc;pc=null;pair=null;queued=[];connected=false;if(p){p.onconnectionstatechange=null;p.oniceconnectionstatechange=null;p.close()}$('remote').srcObject=null;$('enableAudio').hidden=true;resetStats()}
// Contact calls are one-shot rooms, unlike the reusable password room.
async function checkAccountRoom(){
 if(!accountCall||group)return;const call=await callLifecycle.check();if(group)return;
 // The other person added people while this device was away: follow them.
 if(call.active&&call.group){if(active&&!roomReady)void becomeGroup({id:accountRoom});return}
 if(!call.active)leave(call.reply||'callEnded');
}
function leave(msg='left',navigate=true){
 stopDialing();
 if(group){group.finish(msg);return}
 if(msg==='left'&&invite){try{sessionStorage.removeItem('vr.invite')}catch{}invite='';$('passwordFields').hidden=false;$('password').required=true;$('inviteHint').hidden=true;}
 // If the socket is already gone, still finish a deliberate account hang-up.
 if(accountCall&&['left','connectionLost','callFailed'].includes(msg)&&ws?.readyState!==1){
  callLifecycle.finishWithoutSocket();
 }
 active=false;joining=false;resetOnJoin=false;clearTimeout(retryTimer);clearTimeout(joinTimer);clearTimeout(probeTimer);recovery.reset();roomReady=false;peerAway=false;interrupted=false;upgrade=null;picker?.close();promoting?.no(Error(t('callEnded')));const socket=ws;if(socket?.readyState===1)try{socket.send(JSON.stringify({type:'leave'}))}catch{}ws=null;socket?.close();
 stopCamera();raw?.close();raw=null;videoLocked=false;peerSyncSafe=false;videoReduced=false;closePeer();videoNote='';renderMedia();stream?.getTracks().forEach(track=>track.stop());stream=null;pass='';started=0;attempt=0;muted=false;
 $('duration').textContent='00:00';$('setup').hidden=false;$('call').hidden=true;$('join').disabled=false;$('config').disabled=false;
 updateWake();setState('idle',msg);
 if(navigate&&accountCall)callLifecycle.returnToContacts(msg);
}
async function playRemote(){const element=remoteVideoTrack&&audioMode!=='pcm'?$('remoteVideo'):$('remote');if(!element.srcObject)return;try{await element.play();$('enableAudio').hidden=true}catch{$('enableAudio').hidden=false}}
$('enableAudio').onclick=playRemote;
// Asked once a second, and at once when something changes. New paths for the same connection come first.
function repair(){
 if(!active||!pc)return;
 const step=recovery.step(Date.now(),ws?.readyState===1&&roomReady&&!peerAway&&!!pair);
 if(step==='restart'&&negotiated())send({type:'restart',pair,ice:true});
 else if(step==='restart'||step==='rebuild')send({type:'restart',pair});
 else if(step==='lost'){
  if(accountCall){leave(started?'connectionLost':'callFailed');return}
  // The private room stays open: start over and wait there.
  closePeer();started=0;$('duration').textContent='00:00';interrupted=false;recovery.reset();setState('reconnect','reconnectMsg');if(ws)socketGone(ws);
 }
}
async function makePeer(m){
 closePeer();pair=m.pair;
 const ice=m.direct?servers.map(s=>({...s,urls:[s.urls].flat().filter(u=>typeof u==='string'&&u.startsWith('stun:'))})).filter(s=>s.urls.length):servers;
 const p=pc=new RTCPeerConnection({iceServers:ice,iceTransportPolicy:config.mode==='relay'?'relay':'all'});
 const currentPair=pair;const isCurrent=()=>active&&pc===p&&pair===currentPair;
 opusRemote=new MediaStream();
 stream.getAudioTracks().forEach(track=>p.addTrack(track,stream));
 for(const tr of p.getTransceivers())preferCodec(tr,'audio','opus');
 // Add the video m-line from the offerer. Answerer enables sending after the offer.
 if(m.offer){
  videoTransceiver=p.addTransceiver('video',{direction:'sendrecv',streams:[stream]});
  preferCodec(videoTransceiver,'video',config.videoCodec);
  if(videoTrack)try{await videoTransceiver.sender.replaceTrack(videoTrack)}catch{}
 }
 pointer.bind(p,m.offer);
 try{raw?.bind(p,m.offer)}catch{switchAudio(videoLocked?'opusVideo':'pcmUnavailable',null)}
 if(!isCurrent())return;
 p.onicecandidate=e=>{if(isCurrent()&&e.candidate)send({type:'ice',pair:currentPair,candidate:e.candidate.toJSON()})};
 recovery.begin(Date.now());
 p.ontrack=e=>{
  if(!isCurrent())return;
  if(e.track.kind==='audio'){
   attachRemoteTrack(opusRemote,e.track);configureReceiverBuffer(p,videoLocked,config.opusBuffer);syncRemotePlayout();
  }else if(e.track.kind==='video'){
   const track=e.track;receivedVideoTrack=track;attachRemoteTrack(opusRemote,track);
   // Browsers may call an empty video line "live" before the other side says whether its camera is on.
   const show=()=>{if(!isCurrent()||remoteCameraOn!==true)return;lockVideoAudio();remoteVideoTrack=track;syncRemotePlayout();renderMedia()};
   const hide=()=>{if(!isCurrent()||remoteVideoTrack!==track||!connected)return;remoteVideoTrack=null;syncRemotePlayout();renderMedia()};
   track.addEventListener('unmute',show);track.addEventListener('mute',hide);track.addEventListener('ended',hide);
   if(!track.muted)show()
  }
 };
 const check=()=>{
  if(!isCurrent())return;
  const s=p.connectionState,ice=p.iceConnectionState;
  if(s==='failed'||ice==='failed'){broken(true);return}
  if(s==='connected'||(!s&&['connected','completed'].includes(ice))){recovery.healthy();connected=true;started ||= Date.now();if(interrupted){interrupted=false;restoredUntil=Date.now()+2500;setTimeout(render,2600)}setState('connected','connectedMsg');sendCamera(!!videoTrack);configureVideoSender();for(const sender of p.getSenders())if(sender.track?.kind==='audio')capSender(sender,config.opusRate);if(autoJoin&&callContext?.video&&!cameraUsed){cameraUsed=true;openCamera()}return}
  if(s==='disconnected'||ice==='disconnected')broken(false);
 };
 const broken=failed=>{connected=false;if(started)interrupted=true;recovery.broken(Date.now(),failed);setState('reconnect','reconnectMsg');repair()};
 p.onconnectionstatechange=check;p.oniceconnectionstatechange=check;
 setState(interrupted?'reconnect':'connecting',interrupted?'reconnectMsg':'connectingMsg');
 if(m.offer){await setLocalPreferred(p,await p.createOffer());if(isCurrent())send({type:'offer',pair:currentPair,sdp:p.localDescription})}
}
async function setLocalPreferred(p,desc){try{await p.setLocalDescription(opusSDP(desc,opusOptions()))}catch{await p.setLocalDescription(desc)}}
function opusOptions(){return {bitrate:config.opusRate,stereo:config.channels===2,lowLatency:!videoLocked&&config.preset==='latency'}}
async function handle(m){
 // A phone that slept for a while comes back by itself.
 if(m.type==='error'&&m.code==='expired'&&negotiated()){socketGone(ws);return}
 if(m.type==='error'){if(['invite','inviteEnded'].includes(m.code)){try{sessionStorage.removeItem('vr.invite')}catch{}invite='';$('passwordFields').hidden=false;$('password').required=true;$('inviteHint').hidden=true;}leave(({password:'passwordError',full:'full',rate:'rate',relay:'relayError',conflict:'conflict',replaced:'replaced',expired:'expired',invite:'inviteInvalid',inviteEnded:'inviteInvalid',account:'accountInvalid',ended:({declined:'callDeclined',missed:'noAnswer',failed:'callFailed',reply_work:'reply_work',reply_later:'reply_later',reply_busy:'reply_busy',reply_driving:'reply_driving'})[m.reason]||'callEnded',deviceBusy:'deviceBusy'})[m.code]||'joinError');return}
 if(m.type==='pong'){lastPong=Date.now();return}
 if(m.type==='joined'){
 clearTimeout(joinTimer);attempt=0;roomReady=true;lastPong=pingAt=Date.now();servers=[m.iceServers].flat();relayAvailable=!!m.relay;
 if(config.mode==='direct')servers=servers.map(s=>({...s,urls:[s.urls].flat().filter(u=>typeof u==='string'&&u.startsWith('stun:'))})).filter(s=>s.urls.length);
 if(!invite&&!accountCall){if($('remember').checked)save('password',pass);else save('password',null);}
 if(!negotiated())setState('waiting','waitingMsg');return
 }
 if(m.type==='ready'||m.type==='resumed'){
  peerAway=false;peerUser=m.peer||'';upgrade=!!m.upgrade;if(upgrade)loadGroup().catch(()=>{});
  if(m.type==='ready'){await makePeer(m);return}
  if(!negotiated()||pair!==m.pair){pair=m.pair;send({type:'restart',pair});return}
  if(!connected)recovery.networkChanged(Date.now());else sendCamera(!!videoTrack);
  render();repair();return
 }
 if(m.type==='promoted'){promoting?.ok();await becomeGroup(m);return}
 if(m.type==='promoteError'){promoting?.no(Error(m.error));return}
 // The other person lost their signaling, not necessarily the call.
 if(m.type==='away'&&pair===m.pair){peerAway=true;return}
 if(m.type==='left'&&pair===m.pair){stopCamera();closePeer();started=0;interrupted=false;recovery.reset();$('duration').textContent='00:00';setState('waiting','waitingMsg');return}
 const p=pc;if(!p||pair!==m.pair)return;
 if(m.type==='media'&&typeof m.camera==='boolean'){
  if(remoteCameraOn!==m.camera)syncTracker.reset();
  remoteCameraOn=m.camera;
  if(m.syncSafe===true&&!peerSyncSafe){peerSyncSafe=true;void applySyncProfile()}
  if(!m.camera){remoteVideoTrack=null}
  else{lockVideoAudio();if(receivedVideoTrack&&!receivedVideoTrack.muted)remoteVideoTrack=receivedVideoTrack}
  syncRemotePlayout();renderMedia();return
 }
 if(m.type==='restart'){
  if(!m.offer){recovery.underway(Date.now());return}
  await setLocalPreferred(p,await p.createOffer({iceRestart:true}));if(p===pc)send({type:'offer',pair,sdp:p.localDescription});return
 }
 if(m.type==='offer'){
  if(p.signalingState==='have-local-offer')await p.setLocalDescription({type:'rollback'});
  await p.setRemoteDescription(m.sdp);if(p!==pc)return;
  videoTransceiver=p.getTransceivers().find(tr=>tr.receiver.track.kind==='video'&&tr.mid!==null)||null;
  if(videoTransceiver){videoTransceiver.direction='sendrecv';try{videoTransceiver.sender.setStreams(stream)}catch{};preferCodec(videoTransceiver,'video',config.videoCodec);if(videoTrack&&videoTransceiver.sender.track!==videoTrack)try{await videoTransceiver.sender.replaceTrack(videoTrack)}catch{}}
  for(const c of queued)await p.addIceCandidate(c);queued=[];await setLocalPreferred(p,await p.createAnswer());if(p===pc)send({type:'answer',pair,sdp:p.localDescription})
 }
 if(m.type==='answer'){if(p.signalingState!=='have-local-offer')return;await p.setRemoteDescription(m.sdp);if(p!==pc)return;if(videoTransceiver&&(!videoTransceiver.currentDirection||videoTransceiver.currentDirection==='inactive'||videoTransceiver.currentDirection==='recvonly')){stopCamera();videoTransceiver=null}for(const c of queued)await p.addIceCandidate(c);queued=[]}
 if(m.type==='ice'){if(p.remoteDescription)await p.addIceCandidate(m.candidate);else queued.push(m.candidate)}
}
function scheduleRetry(ms){clearTimeout(retryTimer);retryTimer=setTimeout(connect,ms)}
// Adding people turns this call into a group. Its connection, microphone, camera and sound move over as they are.
const loadGroup=()=>groupModule||=import('./group-call.js?v=100').catch(e=>{groupModule=null;throw e});
async function becomeGroup(m){
 if(group||!active)return;
 const socket=ws;ws=null;roomReady=false;clearTimeout(retryTimer);clearTimeout(joinTimer);clearTimeout(probeTimer);
 if(socket){socket.onclose=socket.onmessage=null;try{socket.close()}catch{}}
 // Groups use Opus, which has been running beside PCM all along.
 raw?.forceOpus();
 let module;try{module=await loadGroup()}catch{try{module=await loadGroup()}catch{leave('joinError');return}}
 if(!active||group)return;
 const keep=negotiated()?{pc,session:pair,remote:opusRemote,camera:!!remoteVideoTrack}:{};if(!keep.pc)closePeer();
 const engine=raw,root=$('groupCall'),was={audio:stream,videoTrack,muted,started,facing};
 for(const id of ['details','outputPanel'])if($(id).open)$(id).close();picker?.close();
 active=false;raw=null;pc=null;pair=null;stream=null;videoTrack=null;connected=false;recovery.reset();
 group=module.createGroupCall(root,{id:accountRoom,token:accountToken,deviceId,lang,sinkId:outputId,onSound:()=>{$('outputPanel').showModal();refreshOutputs()},onEnd:reason=>{updateWake();document.body.dataset.phase='idle';callLifecycle.returnToContacts(reason)}});
 root.hidden=false;const d=document.body.dataset;d.phase='group';d.remote=d.local='false';d.link='';$('linkNote').textContent='';
 await group.adopt({...keep,...was,self:m.self,peer:m.peer,videoCall:m.video===undefined?!!was.videoTrack:!!m.video});
 // Only now, when the group already plays the same sound, let go of the old players.
 for(const id of ['remote','remoteVideo','localVideo']){$(id).pause();$(id).srcObject=null}
 setTimeout(()=>engine?.close(),1500);
}
function brief(key){videoNote=key;renderMedia();clearTimeout(noteTimer);noteTimer=setTimeout(()=>{if(videoNote===key){videoNote='';renderMedia()}},6000)}
$('addPeople').onclick=async()=>{
 if(!connected)return;if(!upgrade){brief('addUnavailable');return}
 try{
  if(!picker){
   const [{createPicker},{createPhotos}]=await Promise.all([import('./people-picker.js?v=100'),import('./photos.js?v=110')]);
   picker=createPicker({parent:document.body,photos:createPhotos(()=>accountToken),lang,friends:async()=>{const r=await fetch('/api/friends',{headers:{Authorization:'Bearer '+accountToken},cache:'no-store'});if(!r.ok)throw Error();return (await r.json()).friends}});
  }
  picker.open({max:2,exclude:[peerUser],send:ids=>new Promise((ok,no)=>{
   if(ws?.readyState!==1||!roomReady){no(Error(t('addFailed')));return}
   const late=setTimeout(()=>promoting?.no(Error(t('addFailed'))),15000),end=f=>x=>{clearTimeout(late);promoting=null;f(x)};
   promoting={ok:end(ok),no:end(no)};send({type:'promote',ids,video:!!(videoTrack||remoteVideoTrack)});
  })});
 }catch{brief('addFailed')}
};
// Only the signaling is gone. The two people keep talking while it comes back.
function socketGone(socket){
 if(socket!==ws||!active)return;
 clearTimeout(joinTimer);clearTimeout(probeTimer);ws=null;roomReady=false;socket.onclose=socket.onmessage=null;try{socket.close()}catch{}
 if(!negotiated()){closePeer();setState('reconnect','reconnectMsg')}
 if(attempt<2||attempt%4===0)void checkAccountRoom();
 scheduleRetry(signalDelay(attempt++));
}
function connect(){
 if(!active)return;
 clearTimeout(joinTimer);clearTimeout(retryTimer);
 if(ws&&[0,1].includes(ws.readyState))return;
 const socket=ws=new WebSocket(`${location.protocol==='https:'?'wss':'ws'}://${location.host}/socket${accountCall?'/'+accountRoom:''}`);
 chain=Promise.resolve();lastPong=0;pingAt=0;joinTimer=setTimeout(()=>{if(socket===ws)socketGone(socket)},12000);
 socket.onopen=()=>{if(socket===ws&&active){const reset=resetOnJoin;resetOnJoin=false;send({type:'join',...(accountCall?{accountToken}:invite?{invite}:{password:pass,reset}),mode:config.mode,deviceId,v:2,groups:accountCall,...(negotiated()?{pair}:{})})}};
 socket.onmessage=e=>{chain=chain.then(()=>socket===ws&&active?handle(JSON.parse(e.data)):null).catch(()=>{
  // One step of a negotiation failed: build this connection again, keep everything else.
  if(socket===ws&&active&&pair)send({type:'restart',pair});
 })};
 socket.onclose=e=>{
  if(socket!==ws||!active)return;
  if(e.code===4001||(e.code===4002&&e.reason!=='expired')||e.code===1008){leave(e.code===4001?'replaced':'expired');return}
  socketGone(socket);
 };
 socket.onerror=()=>{};
}
$('setup').onsubmit=async e=>{
 e.preventDefault();if(active||joining||(!invite&&!accountCall&&!$('password').value))return;
 resetOnJoin=e.submitter===$('resetJoin');if(resetOnJoin&&!window.confirm(t('resetConfirm'))){resetOnJoin=false;return}
 joining=true;$('join').disabled=true;pass=$('password').value;
 config={mode:$('mode').value,preset:$('preset').value,device:$('device').value,echo:$('echo').checked,noise:$('noise').checked,gain:$('gain').checked,engine:callContext?.video?'opus':$('engine').value,depth:Number($('depth').value),channels:Number($('channels').value),buffer:Number($('buffer').value),opusBuffer:$('opusBuffer').value,videoProfile:$('videoProfile').value,videoCodec:$('videoCodec').value,videoPriority:$('videoPriority').value};
 config.opusRate=({balanced:40000,latency:48000,quality:128000,ultra:256000,max:510000})[config.preset]||256000;
 raw=new RawAudio({onMode:switchAudio});raw.begin(config);videoLocked=!!callContext?.video;if(videoLocked)raw.forceOpus();
 setState('connecting','micStarting');
 const audio={echoCancellation:config.echo,noiseSuppression:config.noise,autoGainControl:config.gain,channelCount:{ideal:config.channels},sampleRate:{ideal:48000}};
 if(config.device)audio.deviceId={exact:config.device};if(config.preset==='latency')audio.latency={ideal:.01};
 try{
 const acquired=await navigator.mediaDevices.getUserMedia({audio,video:false});
 if(!joining){acquired.getTracks().forEach(x=>x.stop());return}
 stream=acquired;const engine=raw;await engine.prepare(stream);if(!joining||raw!==engine)return;
 }catch{leave('micError');return}
 joining=false;active=true;muted=false;started=0;pingAt=0;recovery.reset();
 // A headset that is unplugged takes its microphone with it: carry on with the one that is left.
 const watchMic=track=>track.addEventListener('ended',async()=>{
  if(!active||!stream?.getTracks().includes(track))return;
  try{
   const {deviceId:_,...rest}=audio,next=(await navigator.mediaDevices.getUserMedia({audio:rest,video:false})).getAudioTracks()[0];
   if(!active||!stream){next.stop();return}
   next.enabled=!muted;stream.removeTrack(track);stream.addTrack(next);watchMic(next);
   for(const s of pc?.getSenders()||[])if(s.track===track)await s.replaceTrack(next);raw?.replaceInput(stream);
  }catch{if(active)leave('micLost')}
 });
 stream.getAudioTracks().forEach(watchMic);
 $('password').type='password';$('setup').hidden=true;$('call').hidden=false;$('config').disabled=true;
 setState('connecting','connectingMsg');enumerate();refreshOutputs();updateWake();connect()
};
$('leave').onclick=()=>leave();
$('cancelAccountCall').onclick=()=>leave();
$('mute').onclick=()=>{muted=!muted;stream?.getAudioTracks().forEach(x=>x.enabled=!muted);raw?.mute(muted);render()};
function ms(v){return Number.isFinite(v)?Math.round(v*1000)+' ms':'—'}
function mediaRate(key,stat,bytes,report){
 if(!stat)return '—';
 const previous=lastMedia[key];const current={id:stat.id,bytes,timestamp:stat.timestamp};const rate=previous?.id===current.id?bitrateDelta(previous,current):null;lastMedia[key]=current;
 const codec=report.get(stat.codecId)?.mimeType?.split('/')[1];
 return [rate===null?'—':rate>=1000?(rate/1000).toFixed(1)+' Mbps':rate+' Kbps',codec].filter(Boolean).join(' · ')
}
function describeVideo(key,stat,bytes,report){
 if(!stat)return '—';
 const previous=lastMedia[key+'Frames'];const frames=stat.framesDecoded??stat.framesSent??stat.framesEncoded;
 const delta=stat.timestamp-previous?.timestamp;
 const estimated=previous?.id===stat.id&&delta>0&&Number.isFinite(frames-previous.frames)?Math.round((frames-previous.frames)*1000/delta):null;
 lastMedia[key+'Frames']={id:stat.id,timestamp:stat.timestamp,frames};
 const fps=stat.framesPerSecond??estimated;
 return [stat.frameWidth&&stat.frameHeight?stat.frameWidth+'×'+stat.frameHeight:null,Number.isFinite(fps)?Math.round(fps)+' FPS':null,mediaRate(key,stat,bytes,report)].filter(Boolean).join(' · ');
}
function statsRoute(local,remote){
 if(!local||!remote)return 'unknownRoute';
 if(local.candidateType==='relay'||remote.candidateType==='relay')return 'relayRoute';
 if(local.candidateType==='host'&&remote.candidateType==='host'){
  return 'localRoute'; // host-host may also be IPv6 across internet: explicitly heuristic
 }
 if(['srflx','prflx'].includes(local.candidateType)||['srflx','prflx'].includes(remote.candidateType))return 'internetRoute';
 return 'directRoute';
}
setInterval(async()=>{
 if(!active)return;
 const now=Date.now();
 repair();if(!active)return;
 if(ws?.readyState===1&&roomReady&&now-pingAt>20000){
  if(lastPong&&now-lastPong>50000&&document.visibilityState==='visible'){socketGone(ws);return}
  pingAt=now;send({type:'ping'})
 }
 if(started){const sec=Math.floor((now-started)/1000);$('duration').textContent=(sec>=3600?String(Math.floor(sec/3600)).padStart(2,'0')+':':'')+String(Math.floor(sec/60)%60).padStart(2,'0')+':'+String(sec%60).padStart(2,'0')}
 raw?.tick(connected,flowing);
 const p=pc;if(!p||!connected||statsBusy)return;
 statsBusy=true;
 try{
 const r=await p.getStats();if(p!==pc)return;let selected,inbound,source,videoIn,videoOut,videoSource;
 for(const s of r.values()){
 if(s.type==='transport'&&s.selectedCandidatePairId)selected=r.get(s.selectedCandidatePairId);
 if(s.type==='inbound-rtp'&&(s.kind==='audio'||s.mediaType==='audio'))inbound=s;
 if(s.type==='media-source'&&s.kind==='audio')source=s;
 if(s.type==='media-source'&&s.kind==='video')videoSource=s;
 if(s.type==='inbound-rtp'&&(s.kind==='video'||s.mediaType==='video'))videoIn=s;
 if(s.type==='outbound-rtp'&&(s.kind==='video'||s.mediaType==='video'))videoOut=s;
 }
 selected ||= [...r.values()].find(s=>s.type==='candidate-pair'&&s.nominated&&s.state==='succeeded');
 const rtt=selected?.currentRoundTripTime,jitter=inbound?.jitter;
 route=statsRoute(r.get(selected?.localCandidateId),r.get(selected?.remoteCandidateId));
 $('rtt').textContent=ms(rtt);$('jitter').textContent=audioMode==='pcm'?'—':ms(jitter);
 $('loss').textContent=audioMode==='pcm'?(raw?.stats?.underruns??'—'):(Number.isFinite(inbound?.packetsLost)?Math.max(0,inbound.packetsLost):'—');
 $('loss').previousElementSibling.textContent=audioMode==='pcm'?(lang==='es'?'Huecos PCM':'PCM gaps'):t('loss');
 if(audioMode==='pcm'){
  $('audioBuffer').textContent=raw?.stats?raw.stats.queueMs+' ms'+(lang==='es'?' (cola)':' (queue)'):'—';
  $('bufferTargetActual').textContent=raw?.stats?raw.stats.targetMs+' ms':'—';$('pcmHealthActual').textContent=raw?.stats?raw.stats.starved+' / '+raw.stats.late:'—';
  const sample={bytes:raw?.receivedBytes,timestamp:now};const rate=bitrateDelta(rawLast,sample);rawLast=sample;$('audioRateActual').textContent=rate===null?'—':rate+' Kbps · PCM';
 }else{
  const count=inbound?.jitterBufferEmittedCount,delay=inbound?.jitterBufferDelay;
  let buffer=count>0?delay/count:NaN;
  if(lastMedia.buffer&&lastMedia.buffer.id===inbound?.id){const d=count-lastMedia.buffer.count;if(d>0)buffer=(delay-lastMedia.buffer.delay)/d}
  const target=inbound?.jitterBufferTargetDelay,minimum=inbound?.jitterBufferMinimumDelay;
  let targetAvg=count>0?target/count:NaN,minAvg=count>0?minimum/count:NaN;
  if(lastMedia.buffer&&lastMedia.buffer.id===inbound?.id&&count>lastMedia.buffer.count){
   const n=count-lastMedia.buffer.count;
   targetAvg=(target-lastMedia.buffer.target)/n;minAvg=(minimum-lastMedia.buffer.minimum)/n;
  }
  lastMedia.buffer={id:inbound?.id,count,delay,target,minimum};$('audioBuffer').textContent=ms(buffer);
  $('bufferTargetActual').textContent=ms(targetAvg)+' / '+ms(minAvg);$('pcmHealthActual').textContent=raw?.stats?raw.stats.starved+' / '+raw.stats.late:'—';
  $('audioRateActual').textContent=mediaRate('audio',inbound,inbound?.bytesReceived,r);
 }
 const delta=remoteVideoTrack&&audioMode!=='pcm'?syncTracker.sample(inbound,videoIn):(syncTracker.reset(),null);
 $('avSyncActual').textContent=delta===null?t('syncUnsupported'):Math.abs(delta)<30?t('inSync')+' · '+Math.abs(delta)+' ms':t(delta>0?'audioAhead':'videoAhead')+' '+Math.abs(delta)+' ms';
 $('videoTx').textContent=describeVideo('tx',videoOut,videoOut?.bytesSent,r);
 $('videoRx').textContent=describeVideo('rx',videoIn,videoIn?.bytesReceived,r);
 let capture,caps;try{capture=videoTrack?.getSettings?.();caps=videoTrack?.getCapabilities?.()}catch{}
 $('cameraActual').textContent=capture?[capture.width&&capture.height?capture.width+'×'+capture.height:null,Number.isFinite(videoSource?.framesPerSecond)?Math.round(videoSource.framesPerSecond)+' FPS':Number.isFinite(capture.frameRate)?Math.round(capture.frameRate)+' FPS (cfg)':null,Number.isFinite(caps?.frameRate?.max)?Math.round(caps.frameRate.max)+' '+t('cameraMax'):null].filter(Boolean).join(' · ')||'—':'—';
 $('qualityReason').textContent=videoOut?t(({none:'qualityNone',cpu:'qualityCPU',bandwidth:'qualityBandwidth',other:'qualityOther'})[videoOut.qualityLimitationReason]||'qualityUnknown'):'—';
 const encTime=videoOut?.totalEncodeTime,encFrames=videoOut?.framesEncoded,priorEnc=lastMedia.enc;
 let perFrame=encFrames>0?encTime/encFrames:NaN;
 if(priorEnc&&priorEnc.id===videoOut?.id&&encFrames>priorEnc.frames)perFrame=(encTime-priorEnc.time)/(encFrames-priorEnc.frames);
 lastMedia.enc={id:videoOut?.id,time:encTime,frames:encFrames};
 if(videoTrack&&videoOut&&!videoReduced&&(iosVideo||peerSyncSafe)){
  const slow=videoOut.qualityLimitationReason==='cpu'||videoOut.qualityLimitationReason==='bandwidth'||(Number.isFinite(perFrame)&&perFrame>0.030);
  pressureSamples=slow?pressureSamples+1:0;
  if(pressureSamples>=3){videoReduced=true;void applySyncProfile()}
 }

 $('encoderActual').textContent=videoOut?[videoOut.encoderImplementation,Number.isFinite(perFrame)?ms(perFrame)+'/frame':null].filter(Boolean).join(' · ')||'—':'—';
 $('availableRateActual').textContent=Number.isFinite(selected?.availableOutgoingBitrate)?(selected.availableOutgoingBitrate/1000000).toFixed(1)+' Mbps':'—';
 if(Number.isFinite(rtt)){measures.n++;measures.sum+=rtt;measures.min=Math.min(measures.min,rtt);measures.max=Math.max(measures.max,rtt);$('min').textContent=ms(measures.min);$('max').textContent=ms(measures.max);$('avg').textContent=ms(measures.sum/measures.n)}
 let lossRate=0;if(inbound&&lastIn?.id===inbound.id){const lost=Math.max(0,inbound.packetsLost-lastIn.lost),received=Math.max(0,inbound.packetsReceived-lastIn.received);lossRate=lost/(lost+received||1)}
 if(inbound&&lastIn?.id===inbound.id)flowing=inbound.packetsReceived>lastIn.received;
 if(inbound)lastIn={id:inbound.id,lost:inbound.packetsLost,received:inbound.packetsReceived};
 const qJitter=audioMode==='pcm'?0:(jitter??0),qLoss=audioMode==='pcm'?0:lossRate;grade=!Number.isFinite(rtt)?'':rtt>.3||qJitter>.065||qLoss>.05?'poor':rtt>.15||qJitter>.03||qLoss>.015?'fair':'good';
 const l=muted?0:source?.audioLevel||0, rr=audioMode==='pcm'?(raw?.stats?.level||0):inbound?.audioLevel||0;
 $('localLevel').style.width=Math.min(100,Math.sqrt(l)*180)+'%';$('remoteLevel').style.width=Math.min(100,Math.sqrt(rr)*180)+'%';$('orb').classList.toggle('speaking',Math.max(l,rr)>.025);render();if(audioMode==='pcm')$('loss').previousElementSibling.textContent=lang==='es'?'Huecos PCM':'PCM gaps'
 }catch{}finally{statsBusy=false}
},1000);
if('serviceWorker'in navigator)navigator.serviceWorker.register('/sw.js').catch(()=>{});

// The Back button on Contacts asks the call to hang up properly.
if(shell)window.ctLeave=()=>{if(group||active||joining||accountCall)leave()};
if(accountCall)checkAccountRoom();
if(autoJoin&&accountToken)$('setup').requestSubmit();

