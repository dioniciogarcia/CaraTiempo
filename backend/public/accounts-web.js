import {openSheet,closeSheet,closeAll} from './sheets.js?v=90';
import {openFrame,closeFrame,frameOpen,callOpen} from './shell.js?v=90';
import {startRinging,stopRinging} from './ringer.js?v=80';
import {notifyState,turnOn,turnOff,keepOn,clearShown,startWorker,forgetNotifications} from './notify.js?v=91';
import {desk,deviceChoice,showSection} from './desk.js?v=110';
import {createRecents,recentsText} from './recents.js?v=110';
import {createHome,homeText} from './home.js?v=110';
import {createPhotos,reducePhoto} from './photos.js?v=110';
const $=id=>document.getElementById(id);
const strings={
 en:{secAccount:'Account and devices',secMic:'Microphone and sound',secConnection:'Connection',secLook:'Appearance and language',videoCallShort:'Video call',voiceCallShort:'Voice call',microphone:'Microphone',speakers:'Speakers',deviceDefault:'System default',deviceShow:'Show my devices…',welcome:'Add a contact to start calling',addPC:'Add a contact by username',themeSystemPC:'Same as computer',keepOpenPC:"Keep CaraTiempo open to receive calls. Calls can't reach this computer while it's closed.",notifyHintOnPC:'You get a notification for each call while your browser is running. Do Not Disturb can hide it.',notifyAskPC:'This computer will notify you when a contact calls.',testSentPC:'Minimize the browser now. The test arrives in about 5 seconds.',micTest:'Microphone test',signInSub:'Sign in to call your contacts',createSub:'Create your account',username:'Username',password:'Password',newPassword:'New password (8 or more characters)',passwordHint:"A lost password can't be recovered yet.",showPassword:'Show password',hidePassword:'Hide password',signIn:'Sign in',create:'Create account',toCreate:'Create an account',toSignIn:'I already have an account',room:'Private room',add:'Add contact',addIntro:'Type their exact CaraTiempo username.',keepOpen:"Keep CaraTiempo open to receive calls. Calls can't reach this phone while Safari is closed or asleep.",voice:'Voice',video:'Video',removeContact:'Remove contact',cancel:'Cancel',settings:'Settings',signOut:'Sign out',logoutLocal:'Signed out on this device. The server could not confirm revocation.',theme:'Appearance',themeSystem:'Same as phone',themeLight:'Light',themeDark:'Dark',language:'Language',media:'Audio, video and connection',devices:'Your devices',reloadDevices:'Reload list',settingsAccount:'Settings and your account',refresh:'Refresh contacts',close:'Close',search:'Search',contacts:'Contacts',requests:'Requests',empty:"Add a friend by username. You can call each other once they accept.",requestSent:'Request sent',wants:'Wants to connect',accept:'Accept',decline:'Decline',answer:'Accept',incomingVideo:'CaraTiempo video call',incomingVoice:'CaraTiempo voice call',alsoCalling:'is also calling',callName:'Call',videoCallName:'Video call',options:'Options for',removeTitle:'Remove',removeText:"You won't be able to call each other until one of you sends a new request.",remove:'Remove',noUser:'No one has that exact username.',notContact:'Not in your contacts',isContact:'In your contacts',pending:'Request pending',addShort:'Add',sentTo:'Request sent.',thisDevice:'This device',signedIn:'Signed in',signOutDevice:'Sign out this device?',signOutDeviceText:'It will need the password to use your account again.',listening:'Ready to receive calls',reconnecting:'Reconnecting…',failed:'Connection failed',unavailable:'Account service unavailable',
  callEnded:'Call ended.',connectionLost:'Connection lost.',micError:'Microphone unavailable. Check permissions and try again.',micLost:'Microphone disconnected.',accountInvalid:'Call unavailable. Please try again.',deviceBusy:'Answered on another device.',busyNow:'On another call right now. Try again later.',callDeclined:'Call declined.',noAnswer:'No answer.',callFailed:'The call could not connect.',replaced:'Call opened on another device.',expired:'Call ended or expired.',full:'Call is full.',joinError:'Could not join the call.',relayError:'Relay unavailable.',
  notifyTitle:'Get calls when CaraTiempo is closed',notifyAsk:'This device will notify you when a contact calls.',notifyInstall:'On iPhone, add CaraTiempo to your Home Screen first.',notNow:'Not now',notifyOn:'Turn on',showHow:'Show me how',notifySetting:'Call notifications',notifyTest:'Send a test',testSent:'Lock your phone now. The test arrives in about 5 seconds.',reachOn:'Calls also reach this device when CaraTiempo is closed.',notifyHintOn:'You get a notification for each call. Focus or Do Not Disturb can hide it.',notifyHintOff:'Calls only appear while CaraTiempo is open.',notifyBlocked:"Notifications are blocked. Allow them for CaraTiempo in this device's settings.",notifyNone:"This browser can't receive call notifications.",notifyFailed:'Notifications could not be turned on. Try again.',installTitle:'Add CaraTiempo to your Home Screen',installIntro:'iPhone only lets apps on the Home Screen notify you.',installStep1:'In Safari, tap Share',installStep2:'Choose Add to Home Screen',installStep3:'Open CaraTiempo from its new icon, sign in and turn on notifications'},
 es:{secAccount:'Cuenta y dispositivos',secMic:'Micrófono y sonido',secConnection:'Conexión',secLook:'Apariencia e idioma',videoCallShort:'Videollamada',voiceCallShort:'Llamada de voz',microphone:'Micrófono',speakers:'Altavoces',deviceDefault:'Predeterminado del sistema',deviceShow:'Ver mis dispositivos…',welcome:'Agrega un contacto para empezar a llamar',addPC:'Agrega un contacto por usuario',themeSystemPC:'Igual que la PC',keepOpenPC:'Mantén CaraTiempo abierto para recibir llamadas. No pueden llegar a esta computadora si está cerrado.',notifyHintOnPC:'Recibes un aviso por cada llamada mientras tu navegador esté en ejecución. No molestar puede ocultarlo.',notifyAskPC:'Esta computadora te avisará cuando te llame un contacto.',testSentPC:'Minimiza el navegador ahora. La prueba llega en unos 5 segundos.',micTest:'Prueba de micrófono',signInSub:'Entra para llamar a tus contactos',createSub:'Crea tu cuenta',username:'Usuario',password:'Contraseña',newPassword:'Contraseña nueva (8 o más caracteres)',passwordHint:'Por ahora no se puede recuperar una contraseña perdida.',showPassword:'Mostrar contraseña',hidePassword:'Ocultar contraseña',signIn:'Entrar',create:'Crear cuenta',toCreate:'Crear una cuenta',toSignIn:'Ya tengo una cuenta',room:'Sala privada',add:'Agregar contacto',addIntro:'Escribe su usuario exacto de CaraTiempo.',keepOpen:'Mantén CaraTiempo abierto para recibir llamadas. No pueden llegar si Safari está cerrado o en reposo.',voice:'Voz',video:'Video',removeContact:'Eliminar contacto',cancel:'Cancelar',settings:'Ajustes',signOut:'Cerrar sesión',logoutLocal:'Sesión cerrada en este dispositivo. El servidor no pudo confirmar la revocación.',theme:'Apariencia',themeSystem:'Igual que el teléfono',themeLight:'Claro',themeDark:'Oscuro',language:'Idioma',media:'Audio, video y conexión',devices:'Tus dispositivos',reloadDevices:'Actualizar lista',settingsAccount:'Ajustes y tu cuenta',refresh:'Actualizar contactos',close:'Cerrar',search:'Buscar',contacts:'Contactos',requests:'Solicitudes',empty:'Agrega a un amigo por su usuario. Podrán llamarse cuando acepte.',requestSent:'Solicitud enviada',wants:'Quiere conectar contigo',accept:'Aceptar',decline:'Rechazar',answer:'Aceptar',incomingVideo:'Videollamada de CaraTiempo',incomingVoice:'Llamada de voz de CaraTiempo',alsoCalling:'también está llamando',callName:'Llamar a',videoCallName:'Videollamada con',options:'Opciones de',removeTitle:'¿Eliminar a',removeText:'No podrán llamarse hasta que uno envíe una nueva solicitud.',remove:'Eliminar',noUser:'Nadie tiene ese usuario exacto.',notContact:'No está en tus contactos',isContact:'En tus contactos',pending:'Solicitud pendiente',addShort:'Agregar',sentTo:'Solicitud enviada.',thisDevice:'Este dispositivo',signedIn:'Con sesión abierta',signOutDevice:'¿Cerrar sesión en este dispositivo?',signOutDeviceText:'Necesitará la contraseña para volver a usar tu cuenta.',listening:'Listo para recibir llamadas',reconnecting:'Reconectando…',failed:'Error de conexión',unavailable:'Servicio de cuentas no disponible',
  callEnded:'Llamada finalizada.',connectionLost:'Se perdió la conexión.',micError:'Micrófono no disponible. Revisa los permisos e intenta de nuevo.',micLost:'Micrófono desconectado.',accountInvalid:'Llamada no disponible. Intenta de nuevo.',deviceBusy:'Contestada en otro dispositivo.',busyNow:'Está en otra llamada. Intenta más tarde.',callDeclined:'Llamada rechazada.',noAnswer:'Sin respuesta.',callFailed:'La llamada no se pudo conectar.',replaced:'La llamada se abrió en otro dispositivo.',expired:'La llamada terminó o venció.',full:'La llamada está llena.',joinError:'No se pudo entrar a la llamada.',relayError:'Relay no disponible.',
  notifyTitle:'Recibe llamadas con CaraTiempo cerrado',notifyAsk:'Este dispositivo te avisará cuando te llame un contacto.',notifyInstall:'En iPhone, primero agrega CaraTiempo a la pantalla de inicio.',notNow:'Ahora no',notifyOn:'Activar',showHow:'Ver cómo',notifySetting:'Avisos de llamadas',notifyTest:'Enviar una prueba',testSent:'Bloquea el teléfono ahora. La prueba llega en unos 5 segundos.',reachOn:'Las llamadas también llegan a este dispositivo con CaraTiempo cerrado.',notifyHintOn:'Recibes un aviso por cada llamada. Los modos de concentración o No molestar pueden ocultarlo.',notifyHintOff:'Las llamadas solo aparecen con CaraTiempo abierto.',notifyBlocked:'Los avisos están bloqueados. Permítelos para CaraTiempo en los ajustes de este dispositivo.',notifyNone:'Este navegador no puede recibir avisos de llamadas.',notifyFailed:'No se pudieron activar los avisos. Intenta de nuevo.',installTitle:'Agrega CaraTiempo a la pantalla de inicio',installIntro:'El iPhone solo deja avisar a las apps de la pantalla de inicio.',installStep1:'En Safari, toca Compartir',installStep2:'Elige Agregar a inicio',installStep3:'Abre CaraTiempo desde su nuevo icono, entra y activa los avisos'}
};
Object.assign(strings.en,{forgot:'Forgot password?',recoveryHelp:'Enter your saved recovery code. All devices will be signed out.',recoveryCode:'Recovery code',confirmPassword:'Confirm password',resetPassword:'Reset password',security:'Account and security',displayName:'Display name',saveName:'Save name',changePassword:'Change password',changeHelp:'Other devices will be signed out. Your recovery code becomes invalid.',currentPassword:'Current password',codeHelp:'Create or replace your one-time recovery code. Save it somewhere safe; it will not be shown again.',createCode:'Create recovery code',passwordHint:'Save a recovery code in Settings after signing in.',passwordMismatch:'Passwords do not match.',passwordChanged:'Password changed. Create a new recovery code.',resetDone:'Password reset. Sign in with your new password.',nameSaved:'Display name saved.',codeSaved:'Save this code now; never share it.'});
Object.assign(strings.es,{forgot:'¿Olvidaste la contraseña?',recoveryHelp:'Escribe tu código de recuperación. Se cerrarán todas las sesiones.',recoveryCode:'Código de recuperación',confirmPassword:'Confirmar contraseña',resetPassword:'Restablecer contraseña',security:'Cuenta y seguridad',displayName:'Nombre visible',saveName:'Guardar nombre',changePassword:'Cambiar contraseña',changeHelp:'Se cerrarán las sesiones de otros dispositivos. Tu código anterior dejará de funcionar.',currentPassword:'Contraseña actual',codeHelp:'Crea o reemplaza tu código de un solo uso. Guárdalo en un lugar seguro.',createCode:'Crear código de recuperación',passwordHint:'Guarda un código de recuperación en Ajustes después de entrar.',passwordMismatch:'Las contraseñas no coinciden.',passwordChanged:'Contraseña cambiada. Crea un código nuevo.',resetDone:'Contraseña restablecida. Entra con tu contraseña nueva.',nameSaved:'Nombre guardado.',codeSaved:'Guarda este código ahora; nunca lo compartas.'});
for(const l of ['en','es'])Object.assign(strings[l],recentsText[l],homeText[l]);
let lang='en';try{lang=JSON.parse(localStorage.getItem('vr2.lang'))||(navigator.language?.startsWith('es')?'es':'en')}catch{}if(!strings[lang])lang='en';
// Some texts have a version for computers.
const t=k=>(desk.matches&&strings[lang][k+'PC'])||strings[lang][k]||k;
// Usernames are stored in lower case; show them as a name.
const nameOf=u=>u.charAt(0).toUpperCase()+u.slice(1);
Object.assign(strings.en,{fullName:'Full name',newGroup:'Group call',groupHint:'Select two or three contacts.',groupVoice:'Group voice call',groupVideo:'Group video call',addIntro:'Search by name or username.',noUser:'No matching people found.',searchPeople:'Search by name or username',addPC:'Add contact'});
Object.assign(strings.es,{fullName:'Nombre completo',newGroup:'Llamada grupal',groupHint:'Selecciona dos o tres contactos.',groupVoice:'Llamada grupal de voz',groupVideo:'Videollamada grupal',addIntro:'Busca por nombre o usuario.',noUser:'No encontramos personas.',searchPeople:'Busca por nombre o usuario',addPC:'Agregar contacto'});
const labelOf=u=>u.displayName||nameOf(u.username);
// Stay signed in on this device. Older versions kept the session only while the tab was open.
const stored=()=>{try{return localStorage.getItem('ct.token')||''}catch{return ''}};
const remember=value=>{try{if(value)localStorage.setItem('ct.token',value);else localStorage.removeItem('ct.token')}catch{}};
let token=stored();
if(!token){token=sessionStorage.getItem('ct.token')||'';if(token)remember(token)}
sessionStorage.removeItem('ct.token');
function notice(text=''){
 // Say it where the person is looking: an open sheet, the sign-in form or the contact list.
 const spots=[...document.querySelectorAll('[data-message]'),$('message')];
 const open=document.querySelector('dialog[open] [data-message]')||(document.body.classList.contains('signed-out')?document.querySelector('#login [data-message]'):$('message'));
 for(const e of spots){e.textContent=e===open?text:'';e.hidden=e!==open||!text}
}
let pollFailed=false;
document.body.classList.toggle('signed-out',!token);$('login').hidden=!!token;$('lobby').hidden=!token;
const quickReplies={reply_work:'No puedo responder ahora, estoy trabajando.',reply_later:'Te llamo más tarde.',reply_busy:'Estoy ocupada/o en este momento.',reply_driving:'Estoy conduciendo. Te llamo después.'};
function showReply(code,name){
 const dialog=document.createElement('dialog');dialog.className='ct-reply-screen';dialog.setAttribute('aria-label','Respuesta a la llamada');
 const who=document.createElement('p');who.textContent=name||'CaraTiempo';const message=document.createElement('h1');message.textContent=quickReplies[code];
 const note=document.createElement('p');note.textContent='Llamada finalizada';
 const close=document.createElement('button');close.type='button';close.textContent='Entendido';close.onclick=()=>dialog.close();
 dialog.addEventListener('close',()=>dialog.remove());dialog.append(who,message,note,close);document.body.append(dialog);dialog.showModal();
 try{navigator.vibrate?.([600,200,600,200,600])}catch{}
}
function showCallResult(){
 const callResult=sessionStorage.getItem('ct.callResult');let name='';try{name=JSON.parse(sessionStorage.getItem('ct.callContext'))?.name||''}catch{}sessionStorage.removeItem('ct.callResult');sessionStorage.removeItem('ct.callContext');
 if(Object.hasOwn(quickReplies,callResult)){showReply(callResult,name);return}
 if(callResult)notice(strings[lang][callResult]||t('callEnded'));
}
showCallResult();
let device;
try{device=JSON.parse(localStorage.getItem('vr2.browserId'))}catch{}
if(!/^[0-9a-f-]{36}$/i.test(device||'')){device=crypto.randomUUID();localStorage.setItem('vr2.browserId',JSON.stringify(device))}
let create=false,busy=false,polling=false,sequence=0,lastDirectory=0,directoryRev,friendSignature='',callSignature='',confirmed=false,myPhoto='',people=[];
const photos=createPhotos(()=>token);
// On a phone a call or an incoming call covers Contacts; on a PC the sidebar stays usable unless video fills the window.
function updateInert(){document.querySelector('main').inert=desk.matches?document.body.classList.contains('frame-wide'):frameOpen()||!$('incoming').hidden;$('wall').inert=frameOpen()}
window.addEventListener('ctwide',updateInert);
async function api(path,body,credential=token){
 const photo=body instanceof Blob,controller=new AbortController(),timer=setTimeout(()=>controller.abort(),photo?60000:10000);
 let response;
 try{response=await fetch('/api/'+path,{method:body?'POST':'GET',cache:'no-store',headers:{...(body?{'Content-Type':photo?'image/jpeg':'application/json'}:{}),...(credential?{'Authorization':'Bearer '+credential}:{})},...(body?{body:photo?body:JSON.stringify(body)}:{}),signal:controller.signal})}
 finally{clearTimeout(timer)}
 const data=await response.json().catch(()=>({}));
 if(!response.ok){if(response.status===401&&credential&&token===credential)clear();throw Error(data.code==='busy'?t('busyNow'):data.error||t('unavailable'))}
 return data;
}
function clear(){$('continueGroup').hidden=true;clearSecurity();if(stored()===token)remember('');token='';confirmed=false;people=[];sessionStorage.removeItem('ct.token');sessionStorage.removeItem('ct.callContext');stopRinging();closeAll();document.body.classList.add('signed-out');$('login').hidden=false;$('lobby').hidden=true;$('wall').hidden=true;myPhoto='';photos.clear();home?.reset();sequence++;lastDirectory=0;document.title='CaraTiempo';$('username').value='';$('password').value='';friendSignature='';callSignature='';recents?.reset();for(const id of ['incoming','results','deviceList'])$(id).replaceChildren();$('incoming').hidden=true;updateInert()}
async function action(fn){if(busy)return;busy=true;sequence++;notice();try{await fn()}catch(e){notice(e.message&&e.name==='Error'?e.message:t('failed'))}finally{busy=false}}
function button(label,fn,style='text'){const e=document.createElement('button');e.type='button';e.textContent=label;e.className=style;e.onclick=()=>action(fn);return e}
function iconButton(icon,label,fn,style=''){const e=button('',fn,'round '+icon+' '+style);e.setAttribute('aria-label',label);return e}
function avatarFor(name,id=''){const e=document.createElement('span');e.className='avatar';e.setAttribute('aria-hidden','true');e.textContent=name.slice(0,1).toUpperCase()||'?';if(id)photos.cover(e,id,photoOf(id));return e}
function section(parent,title){const e=document.createElement('h2');e.textContent=title;parent.append(e)}
function contact(parent,name,subtitle='',{lead=avatarFor(name),open}={}){
 const card=document.createElement('article');card.className='contact';
 const body=document.createElement('div');body.className='contact-body';
 const title=document.createElement(open?'button':'div');title.className='contact-title';
 if(open){title.type='button';title.setAttribute('aria-label',t('options')+' '+name);title.onclick=open}
 const label=document.createElement('h3');label.textContent=name;title.append(label);
 if(subtitle){const p=document.createElement('p');p.textContent=subtitle;title.append(p)}
 body.append(title);card.append(lead,body);parent.append(card);return body;
}
function ask(title,text,yes,fn){$('confirmTitle').textContent=title;$('confirmText').textContent=text;$('confirmYes').textContent=yes;$('confirmYes').onclick=()=>{closeSheet('confirm');action(fn)};openSheet('confirm')}
function join(id,name,video,outgoing=false,group=false){
 sessionStorage.setItem('ct.callContext',JSON.stringify({id,name,video:!!video,outgoing}));
 renderIncoming([]);
 show((group?'/group.html?id=':'/?call=')+encodeURIComponent(id),{call:true});
}
// Opens a call, the private room or media settings over this page; the address stays the same.
function show(url,{call=false,then}={}){
 if(callOpen())return;
 closeAll();stopRinging();notice();
 document.body.classList.toggle('in-call',call);
 openFrame(url,{call,closed:()=>{document.body.classList.remove('in-call');updateInert();showCallResult();then?.();lastDirectory=0;poll()}});
 updateInert();
}
document.addEventListener('click',e=>{
 const link=e.target.closest('a[href^="/?room=1"],a[href="/mic-test.html"]');
 if(!link||e.metaKey||e.ctrlKey||e.shiftKey)return;
 e.preventDefault();show(link.getAttribute('href'),{then:link.closest('#settings')?()=>openSheet('settings'):null});
});
function renderIncoming(calls){
 const signature=JSON.stringify(calls.map(c=>[c.id,c.username,c.displayName,c.video,c.group]));
 if(signature===callSignature)return;
 callSignature=signature;
 const inbox=$('incoming');inbox.replaceChildren();inbox.hidden=!calls.length;
 updateInert();
 document.title=calls.length?labelOf(calls[0])+' · CaraTiempo':'CaraTiempo';
 if(!calls.length){stopRinging();lastDirectory=0;return}
 if($('groupPicker').open)$('groupPicker').close();closeAll();startRinging();
 const call=calls[0],name=labelOf(call);
 section(inbox,name);
 const kind=document.createElement('p');kind.textContent=t(call.group?(call.video?'groupVideo':'groupVoice'):(call.video?'incomingVideo':'incomingVoice'));inbox.append(kind,avatarFor(name,call.group?call.inviter:call.caller));
 if(calls.length>1){const more=document.createElement('p');more.className='more';more.textContent=labelOf(calls[1])+' '+t('alsoCalling');inbox.append(more)}
 const actions=document.createElement('div');actions.className='incoming-actions';
 // The server gives the call to one device only, before this one opens the microphone.
 const answer=button(t('answer'),async()=>{stopRinging();let accepted;try{accepted=await api('calls/accept',{id:call.id})}catch(e){callSignature='';await refresh().catch(()=>{});throw e}join(call.id,labelOf(call),call.video,false,!!accepted?.group)},'control answer'+(call.video?' video':''));
 actions.append(button(t('decline'),async()=>{stopRinging();await api('calls/end',{id:call.id});await refresh()},'control decline'),answer);
 inbox.append(actions);
 if(!call.group){
  const replies=document.createElement('details');replies.className='ct-quick-replies';const summary=document.createElement('summary');summary.textContent=lang==='es'?'Responder y rechazar':'Reply and decline';replies.append(summary);
  for(const [code,message] of Object.entries(quickReplies))replies.append(button(message,async()=>{await api('calls/end',{id:call.id,reply:code});stopRinging();await refresh()},'control'));
  inbox.append(replies);
 }
}
// Which photo belongs to someone in the contact list.
const photoOf=id=>people.find(u=>u.id===id)?.photo||'';
function renderFriends(friends){
 const signature=JSON.stringify(friends);
 if(signature===friendSignature)return;
 friendSignature=signature;
 people=friends.filter(u=>u.status==='accepted');
 photos.keep(new Set([myPhoto,...people.map(u=>u.photo)]));
 home.update(friends);recents.render();
}
function setAvatars(me){
 const name=labelOf(me);
 for(const id of ['footAvatar','meAvatar','accountAvatar']){$(id).textContent=name.slice(0,1).toUpperCase();photos.cover($(id),me.id,me.photo)}
 $('myPhoto').textContent=t(me.photo?'changePhoto':'addPhoto');$('myPhotoRemove').hidden=!me.photo;
}
// One file box for every photo; `photoFor` says whose it is, and empty means your own.
let photoFor='';
function choosePhoto(id=''){photoFor=id;$('photoInput').value='';$('photoInput').click()}
$('photoInput').onchange=()=>{
 const file=$('photoInput').files[0],id=photoFor;if(!file)return;
 action(async()=>{
  let photo;try{photo=await reducePhoto(file)}catch{throw Error(t('photoBad'))}
  await api('photo'+(id?'?id='+id:''),photo);await refresh();
 });
};
$('myPhoto').onclick=()=>choosePhoto();
$('myPhotoRemove').onclick=()=>action(async()=>{await api('photo/remove',{});await refresh()});
const home=createHome({api,action,t,lang:()=>lang,labelOf,avatarFor,iconButton,button,photos,desk,startCall,askRemove,choosePhoto,refresh:()=>refresh(),record:c=>recents.record(c),notice,onHistory:()=>recents.select('recents')});
const recents=createRecents({desk,api,action,t,lang:()=>lang,nameOf,avatarFor,iconButton,button,ask,startCall,contacts:()=>people,signedIn:()=>!!token,
 onTab:showTitle});
function showTitle(){$('pageTitle').textContent=document.body.dataset.tab==='recents'&&!desk.matches?t('history'):'CaraTiempo'}
// Call notifications: one offer in Contacts, and a switch in Settings.
function renderNotify(){
 const state=notifyState();document.body.dataset.notify=state;let later=false;try{later=Date.now()-Number(localStorage.getItem('vr2.notifyLater'))<7*86400000}catch{}
 $('notifyCard').hidden=later||!['install','off'].includes(state);
 $('notifyText').textContent=t(state==='install'?'notifyInstall':'notifyAsk');$('notifyYes').textContent=t(state==='install'?'showHow':'notifyOn');
 $('reach').textContent=t(state==='on'?'reachOn':'keepOpen');
 $('notifyGroup').hidden=false;$('notifySwitch').checked=state==='on';$('notifySwitch').disabled=['none','blocked'].includes(state);
 $('notifyHint').textContent=t({on:'notifyHintOn',off:'notifyHintOff',install:'notifyInstall',blocked:'notifyBlocked',none:'notifyNone'}[state]);
 $('notifyTest').hidden=state!=='on';
}
async function enableNotify(){
 if(notifyState()==='install'){renderNotify();closeSheet('settings');openSheet('install');return}
 try{await turnOn(api,lang)}catch(e){console.warn('Notifications',e);throw Error(t('notifyFailed'))}finally{renderNotify()}
}
$('notifyYes').onclick=()=>action(enableNotify);
$('notifyLater').onclick=()=>{try{localStorage.setItem('vr2.notifyLater',String(Date.now()))}catch{}renderNotify()};
$('notifySwitch').onchange=()=>action($('notifySwitch').checked?enableNotify:async()=>{try{await turnOff(api)}finally{renderNotify()}});
$('notifyTest').onclick=()=>action(async()=>{await api('push/test',{});notice(t('testSent'))});
async function startCall(u,video){if(callOpen()||!token)return;const credential=token;const call=await api('calls/create',{id:u.id,video});if(token===credential)join(call.id,labelOf(u),video,true);else api('calls/end',{id:call.id},credential).catch(()=>{})}
function askRemove(u){ask(t('removeTitle')+' '+labelOf(u)+'?',t('removeText'),t('remove'),async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()})}
function setLink(text){$('footState').lastElementChild.textContent=text;$('footState').classList.remove('offline')}
async function refresh(directory=true){
 if(!token)return;
 const n=++sequence,credential=token;
 const result=await Promise.all(directory?[api('me'),api('friends'),api('calls?groups=1')]:[api('calls?groups=1')]);
 if(n!==sequence||token!==credential)return;
 const incoming=directory?result[2]:result[0];
 if(directory){
  const transfer=$('continueGroup');transfer.hidden=true;
  try{
   const active=(await api('calls/continuation')).call||(await api('groups/continuation')).call;
   if(active&&token===credential&&!callOpen()){
    transfer.hidden=false;transfer.textContent=lang==='es'?'Continuar llamada aquí':'Continue call here';
    transfer.onclick=()=>action(async()=>{const r=await api(active.group?'groups/transfer':'calls/transfer',{id:active.id});join(r.id,active.group?t('newGroup'):labelOf(active),r.video,true,!!r.group)});
   }
  }catch{}
 }
 if(directory){const [me,f,c]=result;if(document.activeElement!==$('displayName'))$('displayName').value=me.displayName||'';$('who').textContent='@'+me.username;$('accountName').textContent=labelOf(me);$('footName').textContent=labelOf(me);myPhoto=me.photo||'';setAvatars(me);document.body.classList.remove('signed-out');$('login').hidden=true;$('lobby').hidden=$('wall').hidden=false;directoryRev=c.history;renderFriends(f.friends);renderNotify();lastDirectory=Date.now();renderIncoming(c.calls);if(!confirmed){confirmed=true;keepOn((path,body)=>{if(token!==credential)throw Error('Session changed');return api(path,body,credential)},lang).catch(()=>{if(token===credential)confirmed=false})}}
 else renderIncoming(incoming.calls);
 // A finished call changes the tiles too, so the contacts are read again right away.
 if(incoming.history!==directoryRev)lastDirectory=0;
 if(token===credential)await recents.sync(incoming);
 if(n!==sequence||token!==credential)return;
 setLink(t('listening'));
 if(pollFailed){pollFailed=false;notice()}
}
function renderText(){
 document.documentElement.lang=lang;
 for(const e of document.querySelectorAll('[data-t]'))e.textContent=t(e.dataset.t);
 for(const e of document.querySelectorAll('[data-l]'))e.setAttribute('aria-label',t(e.dataset.l));
 $('loginSub').textContent=t(create?'createSub':'signInSub');$('submit').textContent=t(create?'create':'signIn');$('switch').textContent=t(create?'toSignIn':'toCreate');
 $('signupNameField').hidden=!create;$('signupName').required=create;
 document.querySelector('label[for=password]').textContent=t(create?'newPassword':'password');$('password').autocomplete=create?'new-password':'current-password';
 $('language').value=lang;$('themeChoice').value=window.ctTheme.get();
 $('query').placeholder=desk.matches?t('searchPeople'):'';showSection();dispatchEvent(new Event('ctdevices'));$('pickQuery').placeholder=t('findContact');recents.render();showTitle();
}
$('switch').onclick=()=>{create=!create;notice();renderText()};
$('showPassword').onclick=()=>{const show=$('password').type==='password';$('password').type=show?'text':'password';$('showPassword').className='round '+(show?'i-eye-off':'i-eye');$('showPassword').dataset.l=show?'hidePassword':'showPassword';$('showPassword').setAttribute('aria-label',t($('showPassword').dataset.l))};
$('language').onchange=()=>{lang=$('language').value;try{localStorage.setItem('vr2.lang',JSON.stringify(lang))}catch{}friendSignature=callSignature='';confirmed=false;renderText();action(async()=>{await refresh();await renderDevices()})};
$('themeChoice').onchange=()=>window.ctTheme.set($('themeChoice').value);
renderText();
$('credentials').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api(create?'register':'login',{username:$('username').value,password:$('password').value,...(create?{displayName:$('signupName').value}:{}),deviceId:device,deviceName:/iPhone/i.test(navigator.userAgent)?'iPhone browser':'Web browser',platform:'web'});$('password').value='';token=data.token;remember(token);confirmed=false;await refresh()})};
$('search').onsubmit=e=>{e.preventDefault();$('query').blur();action(async()=>{
 const data=await api('search?username='+encodeURIComponent($('query').value.trim()));const results=$('results');results.replaceChildren();
 if(!data.users.length){notice(t('noUser'));return}
 for(const u of data.users){
  const row=contact(results,labelOf(u),'@'+u.username+' · '+t(u.status==='none'?'notContact':u.status==='accepted'?'isContact':'pending'),{lead:avatarFor(labelOf(u))});
  if(u.status==='none')row.append(button(t('addShort'),async()=>{await api('friends/request',{id:u.id});results.replaceChildren();$('query').value='';await refresh();notice(t('sentTo'))},'pill small'));
 }
})};
$('add').addEventListener('close',()=>{$('results').replaceChildren();$('query').value='';if(!pollFailed)notice()});
$('query').addEventListener('input',()=>{if(!$('query').value)$('results').replaceChildren()});
deviceChoice($('micChoice'),'audioinput',t);deviceChoice($('speakerChoice'),'audiooutput',t);
// Crossing between phone and PC size changes some texts and what is covered.
desk.addEventListener('change',()=>{closeAll();friendSignature='';lastDirectory=0;renderText();renderNotify();updateInert();poll()});
const deviceIcons={android:'i-phone',wear:'i-watch',tv:'i-tv',windows:'i-computer'};
async function renderDevices(){
 const data=await api('devices');const list=$('deviceList');list.replaceChildren();
 for(const d of data.devices){
  const icon=document.createElement('span');icon.className='icon device-icon '+(deviceIcons[d.platform]||'i-web');icon.setAttribute('aria-hidden','true');
  const row=contact(list,d.name,t(d.id===data.current?'thisDevice':'signedIn'),{lead:icon});
  if(d.id!==data.current)row.append(button(t('remove'),async()=>ask(t('signOutDevice'),d.name+'. '+t('signOutDeviceText'),t('remove'),async()=>{await api('devices/revoke',{id:d.id});await renderDevices()})));
 }
}
document.addEventListener('click',e=>{if(e.target.closest('[data-open=settings]')){showSection('account');action(renderDevices)}});
$('devices').onclick=()=>action(renderDevices);
// Do not gate sign-out on a slow settings request or a successful network request.
function signOut(){
 const credential=token;if(!credential)return;
 clear();
 forgetNotifications().catch(()=>{});
 // Revoke only the captured old session, never any new account that signs in.
 api('logout',{},credential).catch(()=>{if(!token)notice(t('logoutLocal'))});
}
$('logout').onclick=signOut;
$('settingsSignOut').onclick=signOut;
async function poll(){
 // A ringing page keeps checking even behind other windows, so it stops when the call is over.
 if(!token||busy||polling||callOpen()||(document.visibilityState!=='visible'&&$('incoming').hidden))return;
 polling=true;
 try{await refresh(Date.now()-lastDirectory>=30000||$('lobby').hidden)}catch(e){if(token){setLink(t('reconnecting'));$('footState').classList.add('offline')}pollFailed=true;notice(e.name==='Error'&&e.message?e.message:t('failed'))}finally{polling=false}
}
if(token)poll();
setInterval(poll,3000);
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='visible'){clearShown();poll()}});
clearShown();
// Signing in or out, or changing the language, in another tab or screen applies here too.
window.addEventListener('storage',e=>{
 if(e.key==='ct.token'){const next=e.newValue||'';if(!next&&token&&!callOpen()){token='';clear()}else if(next&&next!==token){token=next;lastDirectory=0;poll()}}
 if(e.key==='vr2.lang'){let next;try{next=JSON.parse(e.newValue)}catch{}if(strings[next]&&next!==lang){lang=next;friendSignature=callSignature='';lastDirectory=0;renderText();renderNotify()}}
 if(e.key==='vr2.theme')$('themeChoice').value=window.ctTheme.get();
});
// A tapped notification brings this page forward; show who is calling right away.
navigator.serviceWorker?.addEventListener('message',e=>{if(e.data?.type==='open'&&!callOpen()){if(frameOpen())closeFrame();else poll()}});
window.addEventListener('pageshow',poll);
window.addEventListener('online',poll);
startWorker();

function clearSecurity(){
 for(const id of ['changeForm','codeForm','recoverForm'])$(id)?.reset();
 const shown=$('newCode');if(shown){shown.textContent='';shown.hidden=true}
}
$('settings').addEventListener('close',clearSecurity);
$('recoverToggle').onclick=()=>{$('recoverForm').hidden=!$('recoverForm').hidden;if(!$('recoverForm').hidden)$('recoverUser').value=$('username').value;else $('recoverForm').reset()};
$('profileForm').onsubmit=e=>{e.preventDefault();action(async()=>{await api('profile',{displayName:$('displayName').value});await refresh();notice(t('nameSaved'))})};
$('changeForm').onsubmit=e=>{e.preventDefault();action(async()=>{
 if($('newPassword').value!==$('newConfirm').value)throw Error(t('passwordMismatch'));
 await api('password/change',{currentPassword:$('oldPassword').value,newPassword:$('newPassword').value});clearSecurity();notice(t('passwordChanged'));
})};
$('codeForm').onsubmit=e=>{e.preventDefault();action(async()=>{
 const result=await api('recovery/create',{currentPassword:$('codePassword').value});$('codeForm').reset();$('newCode').textContent=t('codeSaved')+' '+result.code;$('newCode').hidden=false;
})};
$('recoverForm').onsubmit=e=>{e.preventDefault();action(async()=>{
 if($('recoverPassword').value!==$('recoverConfirm').value)throw Error(t('passwordMismatch'));
 await api('recovery/reset',{username:$('recoverUser').value,code:$('recoverCode').value,password:$('recoverPassword').value},'');
 $('username').value=$('recoverUser').value;clearSecurity();$('recoverForm').hidden=true;notice(t('resetDone'));
})};

$('newGroup').onclick=()=>{
 if(callOpen()||!token)return;
 closeSheet('newCall');
 $('groupChoices').replaceChildren();$('groupError').textContent='';
 for(const p of people){const l=document.createElement('label'),c=document.createElement('input');c.type='checkbox';c.value=p.id;c.onchange=()=>{$('groupError').textContent='';if($('groupChoices').querySelectorAll(':checked').length>3)c.checked=false};const text=document.createElement('span'),small=document.createElement('small');text.textContent=labelOf(p);small.textContent='@'+p.username;text.append(small);l.append(avatarFor(labelOf(p),p.id),text,c);$('groupChoices').append(l)}
 if(people.length<2)$('groupError').textContent=t('groupHint');
 openSheet('groupPicker');
};
async function startGroup(video){
 const ids=[...$('groupChoices').querySelectorAll(':checked')].map(c=>c.value);
 if(ids.length<2){$('groupError').textContent=t('groupHint');return}
 const credential=token;$('groupVoice').disabled=$('groupVideo').disabled=true;
 try{const r=await api('groups/create',{ids,video});$('groupPicker').close();if(token===credential)join(r.id,t('newGroup'),video,true,true);else await api('calls/end',{id:r.id},credential)}
 catch(e){$('groupError').textContent=e.message}finally{$('groupVoice').disabled=$('groupVideo').disabled=false}
}
$('groupVoice').onclick=()=>startGroup(false);$('groupVideo').onclick=()=>startGroup(true);

