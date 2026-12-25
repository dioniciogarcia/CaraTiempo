import {openSheet,closeSheet,closeAll} from './sheets.js?v=70';
const $=id=>document.getElementById(id);
const strings={
 en:{micTest:'Microphone test',signInSub:'Sign in to call your contacts',createSub:'Create your account',username:'Username',password:'Password',newPassword:'New password (8 or more characters)',passwordHint:"A lost password can't be recovered yet.",showPassword:'Show password',hidePassword:'Hide password',signIn:'Sign in',create:'Create account',toCreate:'Create an account',toSignIn:'I already have an account',room:'Private room',add:'Add contact',addIntro:'Type their exact CaraTiempo username.',keepOpen:"Keep CaraTiempo open to receive calls. Calls can't reach this phone while Safari is closed or asleep.",voice:'Voice',video:'Video',removeContact:'Remove contact',cancel:'Cancel',settings:'Settings',signOut:'Sign out',theme:'Appearance',themeSystem:'Same as phone',themeLight:'Light',themeDark:'Dark',language:'Language',media:'Audio, video and connection',devices:'Your devices',reloadDevices:'Reload list',settingsAccount:'Settings and your account',refresh:'Refresh contacts',close:'Close',search:'Search',contacts:'Contacts',requests:'Requests',empty:"Tap Add contact and type a friend's username. You can call each other once they accept.",requestSent:'Request sent',wants:'Wants to connect',accept:'Accept',decline:'Decline',answer:'Answer',incomingVideo:'CaraTiempo video call',incomingVoice:'CaraTiempo voice call',alsoCalling:'is also calling',callName:'Call',videoCallName:'Video call',options:'Options for',removeTitle:'Remove',removeText:"You won't be able to call each other until one of you sends a new request.",remove:'Remove',noUser:'No one has that exact username.',notContact:'Not in your contacts',isContact:'In your contacts',pending:'Request pending',addShort:'Add',sentTo:'Request sent.',thisDevice:'This device',signedIn:'Signed in',signOutDevice:'Sign out this device?',signOutDeviceText:'It will need the password to use your account again.',listening:'Ready to receive calls',reconnecting:'Reconnecting…',failed:'Connection failed',unavailable:'Account service unavailable',
  callEnded:'Call ended.',micError:'Microphone unavailable. Check permissions and try again.',micLost:'Microphone disconnected.',accountInvalid:'Call unavailable. Please try again.',deviceBusy:'Already in this call on another device.',replaced:'Call opened on another device.',expired:'Call ended or expired.',full:'Call is full.',joinError:'Could not join the call.',relayError:'Relay unavailable.'},
 es:{micTest:'Prueba de micrófono',signInSub:'Entra para llamar a tus contactos',createSub:'Crea tu cuenta',username:'Usuario',password:'Contraseña',newPassword:'Contraseña nueva (8 o más caracteres)',passwordHint:'Por ahora no se puede recuperar una contraseña perdida.',showPassword:'Mostrar contraseña',hidePassword:'Ocultar contraseña',signIn:'Entrar',create:'Crear cuenta',toCreate:'Crear una cuenta',toSignIn:'Ya tengo una cuenta',room:'Sala privada',add:'Agregar contacto',addIntro:'Escribe su usuario exacto de CaraTiempo.',keepOpen:'Mantén CaraTiempo abierto para recibir llamadas. No pueden llegar si Safari está cerrado o en reposo.',voice:'Voz',video:'Video',removeContact:'Eliminar contacto',cancel:'Cancelar',settings:'Ajustes',signOut:'Salir',theme:'Apariencia',themeSystem:'Igual que el teléfono',themeLight:'Claro',themeDark:'Oscuro',language:'Idioma',media:'Audio, video y conexión',devices:'Tus dispositivos',reloadDevices:'Actualizar lista',settingsAccount:'Ajustes y tu cuenta',refresh:'Actualizar contactos',close:'Cerrar',search:'Buscar',contacts:'Contactos',requests:'Solicitudes',empty:'Toca Agregar contacto y escribe el usuario de un amigo. Podrán llamarse cuando acepte.',requestSent:'Solicitud enviada',wants:'Quiere conectar contigo',accept:'Aceptar',decline:'Rechazar',answer:'Contestar',incomingVideo:'Videollamada de CaraTiempo',incomingVoice:'Llamada de voz de CaraTiempo',alsoCalling:'también está llamando',callName:'Llamar a',videoCallName:'Videollamada con',options:'Opciones de',removeTitle:'¿Eliminar a',removeText:'No podrán llamarse hasta que uno envíe una nueva solicitud.',remove:'Eliminar',noUser:'Nadie tiene ese usuario exacto.',notContact:'No está en tus contactos',isContact:'En tus contactos',pending:'Solicitud pendiente',addShort:'Agregar',sentTo:'Solicitud enviada.',thisDevice:'Este dispositivo',signedIn:'Con sesión abierta',signOutDevice:'¿Cerrar sesión en este dispositivo?',signOutDeviceText:'Necesitará la contraseña para volver a usar tu cuenta.',listening:'Listo para recibir llamadas',reconnecting:'Reconectando…',failed:'Error de conexión',unavailable:'Servicio de cuentas no disponible',
  callEnded:'Llamada finalizada.',micError:'Micrófono no disponible. Revisa los permisos e intenta de nuevo.',micLost:'Micrófono desconectado.',accountInvalid:'Llamada no disponible. Intenta de nuevo.',deviceBusy:'Ya estás en esta llamada en otro dispositivo.',replaced:'La llamada se abrió en otro dispositivo.',expired:'La llamada terminó o venció.',full:'La llamada está llena.',joinError:'No se pudo entrar a la llamada.',relayError:'Relay no disponible.'}
};
let lang='en';try{lang=JSON.parse(localStorage.getItem('vr2.lang'))||(navigator.language?.startsWith('es')?'es':'en')}catch{}if(!strings[lang])lang='en';
const t=k=>strings[lang][k]||k;
// Usernames are stored in lower case; show them as a name.
const nameOf=u=>u.charAt(0).toUpperCase()+u.slice(1);
let token=sessionStorage.getItem('ct.token')||'';
function notice(text=''){
 // Say it where the person is looking: an open sheet, the sign-in form or the contact list.
 const spots=[...document.querySelectorAll('[data-message]'),$('message')];
 const open=document.querySelector('dialog[open] [data-message]')||(document.body.classList.contains('signed-out')?document.querySelector('#login [data-message]'):$('message'));
 for(const e of spots){e.textContent=e===open?text:'';e.hidden=e!==open||!text}
}
let pollFailed=false;
document.body.classList.toggle('signed-out',!token);$('login').hidden=!!token;$('lobby').hidden=!token;
const callResult=sessionStorage.getItem('ct.callResult');sessionStorage.removeItem('ct.callResult');sessionStorage.removeItem('ct.callContext');
if(callResult)notice(strings[lang][callResult]||t('callEnded'));
let device;
try{device=JSON.parse(localStorage.getItem('vr2.browserId'))}catch{}
if(!/^[0-9a-f-]{36}$/i.test(device||'')){device=crypto.randomUUID();localStorage.setItem('vr2.browserId',JSON.stringify(device))}
let create=false,busy=false,polling=false,sequence=0,lastDirectory=0,friendSignature='',callSignature='';
async function api(path,body){
 const credential=token;
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),10000);
 let response;
 try{response=await fetch('/api/'+path,{method:body?'POST':'GET',cache:'no-store',headers:{...(body?{'Content-Type':'application/json'}:{}),...(credential?{'Authorization':'Bearer '+credential}:{})},...(body?{body:JSON.stringify(body)}:{}),signal:controller.signal})}
 finally{clearTimeout(timer)}
 const data=await response.json().catch(()=>({}));
 if(!response.ok){if(response.status===401&&credential&&token===credential)clear();throw Error(data.error||t('unavailable'))}
 return data;
}
function clear(){token='';sessionStorage.removeItem('ct.token');sessionStorage.removeItem('ct.callContext');closeAll();document.body.classList.add('signed-out');$('login').hidden=false;$('lobby').hidden=true;sequence++;lastDirectory=0;friendSignature='';callSignature='';for(const id of ['friends','incoming','results','deviceList'])$(id).replaceChildren();$('incoming').hidden=true}
async function action(fn){if(busy)return;busy=true;sequence++;notice();try{await fn()}catch(e){notice(e.message&&e.name==='Error'?e.message:t('failed'))}finally{busy=false}}
function button(label,fn,style='text'){const e=document.createElement('button');e.type='button';e.textContent=label;e.className=style;e.onclick=()=>action(fn);return e}
function iconButton(icon,label,fn,style=''){const e=button('',fn,'round '+icon+' '+style);e.setAttribute('aria-label',label);return e}
function avatarFor(name){const e=document.createElement('span');e.className='avatar';e.setAttribute('aria-hidden','true');e.textContent=name.slice(0,1).toUpperCase()||'?';return e}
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
function join(id,name,video,outgoing=false){
 sessionStorage.setItem('ct.callContext',JSON.stringify({id,name,video:!!video,outgoing}));
 location.href='/?call='+encodeURIComponent(id);
}
function renderIncoming(calls){
 const signature=JSON.stringify(calls.map(c=>[c.id,c.username,c.video]));
 if(signature===callSignature)return;
 callSignature=signature;
 const inbox=$('incoming');inbox.replaceChildren();inbox.hidden=!calls.length;
 document.querySelector('main').inert=!!calls.length;
 document.title=calls.length?nameOf(calls[0].username)+' · CaraTiempo':'CaraTiempo';
 if(!calls.length)return;
 closeAll();
 const call=calls[0],name=nameOf(call.username);
 section(inbox,name);
 const kind=document.createElement('p');kind.textContent=t(call.video?'incomingVideo':'incomingVoice');inbox.append(kind,avatarFor(name));
 if(calls.length>1){const more=document.createElement('p');more.className='more';more.textContent=nameOf(calls[1].username)+' '+t('alsoCalling');inbox.append(more)}
 const actions=document.createElement('div');actions.className='incoming-actions';
 const answer=button(t('answer'),()=>join(call.id,call.username,call.video),'control answer'+(call.video?' video':''));
 actions.append(button(t('decline'),async()=>{await api('calls/end',{id:call.id});await refresh()},'control decline'),answer);
 inbox.append(actions);
}
function renderFriends(friends){
 const signature=JSON.stringify(friends.map(u=>[u.id,u.username,u.status,u.outgoing]));
 if(signature===friendSignature)return;
 friendSignature=signature;
 const list=$('friends');list.replaceChildren();
 const accepted=friends.filter(u=>u.status==='accepted');const requests=friends.filter(u=>u.status!=='accepted').sort((a,b)=>a.outgoing-b.outgoing);
 if(requests.length)section(list,t('requests'));
 for(const u of requests){
  const name=nameOf(u.username),row=contact(list,name,t(u.outgoing?'requestSent':'wants'));
  const drop=async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()};
  if(u.outgoing)row.append(button(t('cancel'),drop,'text muted'));
  else row.append(iconButton('i-close',t('decline')+' '+name,drop,'quiet'),button(t('accept'),async()=>{await api('friends/respond',{id:u.id,action:'accept'});await refresh()},'pill small'));
 }
 section(list,t('contacts'));
 if(!accepted.length){const p=document.createElement('p');p.className='empty';p.textContent=t('empty');list.append(p)}
 for(const u of accepted){
  const name=nameOf(u.username),row=contact(list,name,'',{open:()=>showContact(u)});
  row.append(iconButton('i-call',t('callName')+' '+name,()=>startCall(u,false)),iconButton('i-video',t('videoCallName')+' '+name,()=>startCall(u,true)));
 }
}
async function startCall(u,video){const call=await api('calls/create',{id:u.id,video});join(call.id,u.username,video,true)}
function showContact(u){
 const name=nameOf(u.username);
 $('contactAvatar').textContent=name.slice(0,1);$('contactName').textContent=name;$('contactUser').textContent='@'+u.username;
 $('contactVoice').onclick=()=>{closeSheet('contactSheet');action(()=>startCall(u,false))};$('contactVideo').onclick=()=>{closeSheet('contactSheet');action(()=>startCall(u,true))};
 $('contactRemove').onclick=()=>{closeSheet('contactSheet');ask(t('removeTitle')+' '+name+'?',t('removeText'),t('remove'),async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()})};
 openSheet('contactSheet');
}
async function refresh(directory=true){
 if(!token)return;
 const n=++sequence,credential=token;
 const result=await Promise.all(directory?[api('me'),api('friends'),api('calls')]:[api('calls')]);
 if(n!==sequence||token!==credential)return;
 if(directory){const [me,f,c]=result;$('who').textContent='@'+me.username;$('accountName').textContent=nameOf(me.username);$('meAvatar').textContent=$('accountAvatar').textContent=me.username.slice(0,1).toUpperCase();document.body.classList.remove('signed-out');$('login').hidden=true;$('lobby').hidden=false;renderFriends(f.friends);renderIncoming(c.calls);lastDirectory=Date.now()}
 else renderIncoming(result[0].calls);
 $('connectionState').textContent=t('listening');$('tools').classList.remove('offline');
 if(pollFailed){pollFailed=false;notice()}
}
function renderText(){
 document.documentElement.lang=lang;
 for(const e of document.querySelectorAll('[data-t]'))e.textContent=t(e.dataset.t);
 for(const e of document.querySelectorAll('[data-l]'))e.setAttribute('aria-label',t(e.dataset.l));
 $('loginSub').textContent=t(create?'createSub':'signInSub');$('submit').textContent=t(create?'create':'signIn');$('switch').textContent=t(create?'toSignIn':'toCreate');
 document.querySelector('label[for=password]').textContent=t(create?'newPassword':'password');$('password').autocomplete=create?'new-password':'current-password';
 $('language').value=lang;$('themeChoice').value=window.ctTheme.get();
}
$('switch').onclick=()=>{create=!create;notice();renderText()};
$('showPassword').onclick=()=>{const show=$('password').type==='password';$('password').type=show?'text':'password';$('showPassword').className='round '+(show?'i-eye-off':'i-eye');$('showPassword').dataset.l=show?'hidePassword':'showPassword';$('showPassword').setAttribute('aria-label',t($('showPassword').dataset.l))};
$('language').onchange=()=>{lang=$('language').value;try{localStorage.setItem('vr2.lang',JSON.stringify(lang))}catch{}friendSignature=callSignature='';renderText();action(async()=>{await refresh();await renderDevices()})};
$('themeChoice').onchange=()=>window.ctTheme.set($('themeChoice').value);
renderText();
$('credentials').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api(create?'register':'login',{username:$('username').value,password:$('password').value,deviceId:device,deviceName:/iPhone/i.test(navigator.userAgent)?'iPhone browser':'Web browser',platform:'web'});$('password').value='';token=data.token;sessionStorage.setItem('ct.token',token);await refresh()})};
$('search').onsubmit=e=>{e.preventDefault();$('query').blur();action(async()=>{
 const data=await api('search?username='+encodeURIComponent($('query').value.trim()));const results=$('results');results.replaceChildren();
 if(!data.users.length){notice(t('noUser'));return}
 for(const u of data.users){
  const row=contact(results,'@'+u.username,t(u.status==='none'?'notContact':u.status==='accepted'?'isContact':'pending'),{lead:avatarFor(u.username)});
  if(u.status==='none')row.append(button(t('addShort'),async()=>{await api('friends/request',{id:u.id});results.replaceChildren();$('query').value='';await refresh();notice(t('sentTo'))},'pill small'));
 }
})};
$('add').addEventListener('close',()=>{$('results').replaceChildren();$('query').value='';if(!pollFailed)notice()});
$('refresh').onclick=()=>action(()=>refresh());
const deviceIcons={android:'i-phone',wear:'i-watch',tv:'i-tv',windows:'i-computer'};
async function renderDevices(){
 const data=await api('devices');const list=$('deviceList');list.replaceChildren();
 for(const d of data.devices){
  const icon=document.createElement('span');icon.className='icon device-icon '+(deviceIcons[d.platform]||'i-web');icon.setAttribute('aria-hidden','true');
  const row=contact(list,d.name,t(d.id===data.current?'thisDevice':'signedIn'),{lead:icon});
  if(d.id!==data.current)row.append(button(t('remove'),async()=>ask(t('signOutDevice'),d.name+'. '+t('signOutDeviceText'),t('remove'),async()=>{await api('devices/revoke',{id:d.id});await renderDevices()})));
 }
}
document.addEventListener('click',e=>{if(e.target.closest('[data-open=settings]'))action(renderDevices)});
$('devices').onclick=()=>action(renderDevices);
$('logout').onclick=()=>action(async()=>{await api('logout',{});clear()});
async function poll(){
 if(!token||busy||polling||document.visibilityState!=='visible')return;
 polling=true;
 try{await refresh(Date.now()-lastDirectory>=30000||$('lobby').hidden)}catch(e){if(token){$('connectionState').textContent=t('reconnecting');$('tools').classList.add('offline')}pollFailed=true;notice(e.name==='Error'&&e.message?e.message:t('failed'))}finally{polling=false}
}
if(token)poll();
setInterval(poll,3000);
document.addEventListener('visibilitychange',poll);
window.addEventListener('pageshow',poll);
window.addEventListener('online',poll);
if('serviceWorker'in navigator)navigator.serviceWorker.register('/sw.js').catch(()=>{});
