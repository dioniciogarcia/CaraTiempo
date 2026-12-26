// Recents: the call history kept with the account. Phones show it as the second tab, a PC in the sidebar.
import {openSheet,closeSheet} from './sheets.js?v=90';
const $=id=>document.getElementById(id);
export const recentsText={
 en:{recents:'Recents',all:'All',missed:'Missed',missedOne:'Missed',clearAll:'Clear',today:'Today',yesterday:'Yesterday',incoming:'Incoming',outgoing:'Outgoing',noAnswerShort:'No answer',declined:'Declined',cancelled:'Cancelled',busy:'Busy',notConnected:"Didn't connect",
  inVoice:'Incoming voice call',inVideo:'Incoming video call',outVoice:'Outgoing voice call',outVideo:'Outgoing video call',missVoice:'Missed voice call',missVideo:'Missed video call',noneVoice:'No answer, voice call',noneVideo:'No answer, video call',theyVoice:'They declined, voice call',theyVideo:'They declined, video call',youVoice:'You declined, voice call',youVideo:'You declined, video call',cancelVoice:'Cancelled voice call',cancelVideo:'Cancelled video call',busyVoice:'Busy, voice call',busyVideo:'Busy, video call',failVoice:"Didn't connect, voice call",failVideo:"Didn't connect, video call",
  talked:'Talked for',noCalls:'No calls yet',noCallsText:"Calls you make and receive will show up here, on every device you're signed in to.",noMissed:'No missed calls',noMissedText:"You're all caught up.",deleteOne:'Delete this call',deleteRecent:'Delete from Recents',deleteGroup:'Delete all of these calls',clearTitle:'Clear all recents?',clearText:'This removes your call history on all your devices. The other person keeps theirs.',more:'Show earlier calls',details:'Call details for',missedCount:'missed',notCallable:"Not in your contacts, so you can't call back.",sec:'sec',min:'min',hr:'hr'},
 es:{recents:'Recientes',all:'Todas',missed:'Perdidas',missedOne:'Perdida',clearAll:'Borrar',today:'Hoy',yesterday:'Ayer',incoming:'Entrante',outgoing:'Saliente',noAnswerShort:'Sin respuesta',declined:'Rechazada',cancelled:'Cancelada',busy:'Ocupado',notConnected:'No se conectó',
  inVoice:'Llamada de voz entrante',inVideo:'Videollamada entrante',outVoice:'Llamada de voz saliente',outVideo:'Videollamada saliente',missVoice:'Llamada de voz perdida',missVideo:'Videollamada perdida',noneVoice:'Llamada de voz sin respuesta',noneVideo:'Videollamada sin respuesta',theyVoice:'Rechazó la llamada de voz',theyVideo:'Rechazó la videollamada',youVoice:'Rechazaste la llamada de voz',youVideo:'Rechazaste la videollamada',cancelVoice:'Llamada de voz cancelada',cancelVideo:'Videollamada cancelada',busyVoice:'Ocupado, llamada de voz',busyVideo:'Ocupado, videollamada',failVoice:'La llamada de voz no se conectó',failVideo:'La videollamada no se conectó',
  talked:'Hablaron',noCalls:'Aún no hay llamadas',noCallsText:'Aquí verás las llamadas que hagas y recibas, en todos tus dispositivos.',noMissed:'No hay llamadas perdidas',noMissedText:'Estás al día.',deleteOne:'Borrar esta llamada',deleteRecent:'Borrar de Recientes',deleteGroup:'Borrar todas estas llamadas',clearTitle:'¿Borrar todas las recientes?',clearText:'Se borra tu historial de llamadas en todos tus dispositivos. La otra persona conserva el suyo.',more:'Ver llamadas anteriores',details:'Detalles de la llamada con',missedCount:'perdidas',notCallable:'No está en tus contactos, así que no puedes devolver la llamada.',sec:'s',min:'min',hr:'h'}
};
export const isMissed=c=>!c.outgoing&&c.status==='missed';
const kinds={completed:c=>c.outgoing?['outgoing','out']:['incoming','in'],missed:c=>c.outgoing?['noAnswerShort','none']:['missedOne','miss'],declined:c=>['declined',c.outgoing?'they':'you'],cancelled:()=>['cancelled','cancel'],busy:()=>['busy','busy'],failed:()=>['notConnected','fail']};
export const kindOf=c=>(kinds[c.status]||kinds.failed)(c);
export function duration(seconds,t,short=false){
 const h=Math.floor(seconds/3600),m=Math.floor(seconds/60)%60,s=seconds%60,out=[];
 if(h)out.push(h+' '+t('hr'));if(m)out.push(m+' '+t('min'));if(!h&&s&&!(short&&m))out.push(s+' '+t('sec'));
 return out.join(' ')||'0 '+t('sec');
}
const dayOf=time=>new Date(time).toDateString();
// Calls in a row with the same person and result read as one line; every record stays separate underneath.
export function groupCalls(calls){
 const days=[];
 for(const c of calls){
  let day=days.at(-1);if(day?.key!==dayOf(c.created))days.push(day={key:dayOf(c.created),time:c.created,groups:[]});
  const last=day.groups.at(-1)?.[0];
  if(last&&!last.group&&!c.group&&last.userId===c.userId&&last.outgoing===c.outgoing&&last.video===c.video&&last.status===c.status)day.groups.at(-1).push(c);else day.groups.push([c]);
 }
 return days;
}
export function dayTitle(time,t,lang,now=Date.now()){
 if(dayOf(time)===dayOf(now))return t('today');
 const before=new Date(now);before.setDate(before.getDate()-1);
 if(dayOf(time)===before.toDateString())return t('yesterday');
 const d=new Date(time),text=d.toLocaleDateString(lang,d.getFullYear()===new Date(now).getFullYear()?{weekday:'long',day:'numeric',month:'long'}:{day:'numeric',month:'long',year:'numeric'});
 return text.charAt(0).toUpperCase()+text.slice(1);
}

export function createRecents({api,action,t,lang,nameOf,avatarFor,iconButton,button,ask,startCall,contacts,signedIn,onTab}){
 let calls=[],next=null,only=false,loaded=false,revision=-1,shown=-1,missed=0,tab='contacts',run=0,open=null;
 const icon=(name,extra='')=>{const e=document.createElement('span');e.className='icon '+name+' '+extra;e.setAttribute('aria-hidden','true');return e};
 const arrow=c=>isMissed(c)?icon('i-miss','is-missed'):icon(c.outgoing?'i-out':'i-in');
 const clock=time=>new Date(time).toLocaleTimeString(lang(),{hour:'numeric',minute:'2-digit'});
 const callable=c=>!c.group&&contacts().some(u=>u.id===c.userId);
 function badge(){
  const e=$('recentsBadge');e.hidden=!missed;e.textContent=missed>9?'9+':missed;
  $('tabRecents').setAttribute('aria-label',t('recents')+(missed?', '+missed+' '+t('missedCount'):''));
 }
 function row(group){
  const c=group[0],name=c.group?(lang()==='es'?'Llamada grupal':'Group call'):(c.displayName||nameOf(c.username)),e=document.createElement('article');e.className='contact recent';
  const body=document.createElement('div'),title=document.createElement('button'),h=document.createElement('h3'),sub=document.createElement('p'),time=document.createElement('time');
  body.className='contact-body';title.type='button';title.className='contact-title';title.setAttribute('aria-label',t('details')+' '+name+', '+t(kindOf(c)[1]+(c.video?'Video':'Voice'))+', '+clock(c.created));title.onclick=()=>details(group);
  h.textContent=name+(group.length>1?' ('+group.length+')':'');if(isMissed(c))h.className='missed-mark';
  const words=document.createElement('span');words.textContent=t(kindOf(c)[0])+(c.duration&&group.length===1?', '+duration(c.duration,t,true):'');
  sub.append(arrow(c),icon(c.video?'i-video':'i-call'),words);time.textContent=clock(c.created);time.dateTime=new Date(c.created).toISOString();
  title.append(h,sub);body.append(title,time);
  if(callable(c))body.append(iconButton(c.video?'i-video':'i-call',t(c.video?'videoCallName':'callName')+' '+name,()=>startCall({id:c.userId,username:c.username,displayName:c.displayName},c.video)));
  e.append(avatarFor(name),body);return e;
 }
 function render(){
  const list=$('recentsList');list.replaceChildren();
  for(const b of $('recentsFilter').querySelectorAll('button'))b.setAttribute('aria-pressed',String((b.dataset.only==='1')===only));
  $('recentsClear').hidden=!calls.length;
  if(!loaded)return;
  if(!calls.length){
   const e=document.createElement('div'),h=document.createElement('h3'),p=document.createElement('p');e.className='recents-empty';
   h.textContent=t(only?'noMissed':'noCalls');p.textContent=t(only?'noMissedText':'noCallsText');e.append(icon(only?'i-miss':'i-recents'),h,p);list.append(e);return;
  }
  for(const day of groupCalls(calls)){const h=document.createElement('h2');h.textContent=dayTitle(day.time,t,lang());list.append(h,...day.groups.map(row))}
  if(next){const more=button(t('more'),()=>load(true),'text wide');list.append(more);watcher?.observe(more)}
 }
 const watcher=window.IntersectionObserver?new IntersectionObserver(found=>{if(found.some(f=>f.isIntersecting)&&next){watcher.disconnect();load(true).catch(()=>{})}},{rootMargin:'200px'}):null;
 async function load(more=false){
  const mine=++run,wanted=revision,from=more?next:null;
  const page=await api('history?limit=30'+(only?'&filter=missed':'')+(from?'&before='+from:''));
  if(mine!==run||!signedIn())return;
  watcher?.disconnect();
  const seen=new Set(more?calls.map(c=>c.id):[]);
  calls=more?[...calls,...page.calls.filter(c=>!seen.has(c.id))]:page.calls;next=page.next;loaded=true;shown=wanted;render();
 }
 // Opening the list is what "seen" means; the count then clears on the person's other devices too.
 function seen(){if(missed&&tab==='recents'&&document.visibilityState==='visible'){missed=0;badge();api('missed/clear',{}).catch(()=>{})}}
 // Every answer about incoming calls carries a revision number, so the history itself is only fetched after a change.
 async function sync(result){
  revision=result.history??0;missed=result.missed??0;badge();
  if(tab!=='recents')return;
  seen();if(shown!==revision)await load();
 }
 function select(name){
  tab=name;document.body.dataset.tab=name;
  for(const [id,value] of [['tabContacts','contacts'],['tabRecents','recents']]){if(value===name)$(id).setAttribute('aria-current','page');else $(id).removeAttribute('aria-current')}
  $('friends').hidden=name!=='contacts';$('recents').hidden=name!=='recents';onTab(name);
  if(name==='recents'&&signedIn()){window.scrollTo(0,0);seen();if(shown!==revision||!loaded)action(()=>load())}
 }
 function details(group){
  open=group;const c=group[0],name=c.group?(lang()==='es'?'Llamada grupal':'Group call'):(c.displayName||nameOf(c.username)),can=callable(c);
  $('recentAvatar').textContent=name.slice(0,1);$('recentName').textContent=name;$('recentUser').textContent=c.group?(c.participants||[]).map(u=>u.displayName||nameOf(u.username)).join(', '):'@'+c.username;
  $('recentCalls').hidden=!can;$('recentNote').hidden=can;$('recentNote').textContent=c.group?(lang()==='es'?'Inicia otra llamada grupal desde Contactos.':'Start another group call from Contacts.'):t('notCallable');
  const call=video=>{closeSheet('recentSheet');action(()=>startCall({id:c.userId,username:c.username,displayName:c.displayName},video))};
  $('recentVoice').onclick=()=>call(false);$('recentVideo').onclick=()=>call(true);
  const list=$('recentRecords');list.replaceChildren(...group.map(r=>{
   const e=document.createElement('li'),text=document.createElement('div'),h=document.createElement('strong'),p=document.createElement('p');
   h.textContent=t(kindOf(r)[1]+(r.video?'Video':'Voice'));if(isMissed(r))h.className='missed-mark';
   p.textContent=new Date(r.created).toLocaleString(lang(),{day:'numeric',month:'short',year:'numeric',hour:'numeric',minute:'2-digit'});
   text.append(h,p);if(r.duration){const d=document.createElement('p');d.textContent=t('talked')+' '+duration(r.duration,t);text.append(d)}
   e.append(arrow(r),text);if(group.length>1)e.append(iconButton('i-delete',t('deleteOne'),()=>remove([r]),'quiet'));return e;
  }));
  $('recentDelete').textContent=t(group.length>1?'deleteGroup':'deleteRecent');$('recentDelete').onclick=()=>action(()=>remove(group));
  openSheet('recentSheet');
 }
 async function remove(gone){
  const ids=new Set(gone.map(c=>c.id));
  for(let i=0,all=[...ids];i<all.length;i+=50)await api('history/delete',{ids:all.slice(i,i+50)});
  calls=calls.filter(c=>!ids.has(c.id));render();
  const left=open?.filter(c=>!ids.has(c.id))||[];if(left.length)details(left);else closeSheet('recentSheet');
 }
 $('recentsFilter').addEventListener('click',e=>{const b=e.target.closest('button');if(!b)return;const value=b.dataset.only==='1';if(value===only)return;only=value;calls=[];next=null;loaded=false;render();action(()=>load())});
 $('recentsClear').onclick=()=>ask(t('clearTitle'),t('clearText'),t('clearAll'),async()=>{await api('history/clear',{});run++;calls=[];next=null;loaded=true;render()});
 $('tabContacts').onclick=()=>select('contacts');$('tabRecents').onclick=()=>select('recents');
 select('contacts');
 return {sync,render:()=>{badge();render()},select,reset(){run++;calls=[];next=null;only=false;loaded=false;revision=shown=-1;missed=0;open=null;badge();render();select('contacts')}};
}
