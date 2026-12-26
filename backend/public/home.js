// The main screen: one large tile per contact, the New call sheet and the page of one person.
import {openSheet,closeSheet} from './sheets.js?v=90';
import {isMissed,kindOf} from './recents.js?v=110';
const $=id=>document.getElementById(id);
export const homeText={
 en:{everyone:'Everyone',missedOnly:'Missed calls',history:'Call history',newCall:'New call',callLink:'Call with a link',findContact:'Name or username',noMatch:'No contact has that name.',changePhoto:'Change photo',addPhoto:'Add photo',removePhoto:'Remove photo',photoOnlyYou:'Only you see this photo.',photoYours:'Your contacts see your photo.',photoBad:"That file couldn't be used as a photo. Try another one.",recentCalls:'Recent calls',filter:'Filter calls',back:'Back',openPerson:'Details of'},
 es:{everyone:'Todos',missedOnly:'Llamadas perdidas',history:'Historial de llamadas',newCall:'Nueva llamada',callLink:'Llamar con un enlace',findContact:'Nombre o usuario',noMatch:'Ningún contacto tiene ese nombre.',changePhoto:'Cambiar foto',addPhoto:'Agregar foto',removePhoto:'Quitar foto',photoOnlyYou:'Solo tú ves esta foto.',photoYours:'Tus contactos ven tu foto.',photoBad:'No se pudo usar ese archivo como foto. Prueba con otro.',recentCalls:'Llamadas recientes',filter:'Filtrar llamadas',back:'Volver',openPerson:'Detalles de'}
};
// The same person has the same color on every device (see Theme.kt).
export const toneOf=username=>[...username].reduce((n,c)=>n+c.codePointAt(0),0)%6;
// Whoever you talked to last comes first; the rest follow by name.
export function sortPeople(people,label){return [...people].sort((a,b)=>(b.last?.created||0)-(a.last?.created||0)||label(a).localeCompare(label(b)))}
export function whenText(time,t,lang,now=Date.now()){
 const d=new Date(time),day=x=>new Date(x.getFullYear(),x.getMonth(),x.getDate()).getTime(),days=Math.round((day(new Date(now))-day(d))/86400000);
 if(days<=0)return d.toLocaleTimeString(lang,{hour:'numeric',minute:'2-digit'});
 if(days===1)return t('yesterday');
 if(days<7){const text=d.toLocaleDateString(lang,{weekday:'long'});return text.charAt(0).toUpperCase()+text.slice(1)}
 return d.toLocaleDateString(lang,{day:'numeric',month:'short',...(d.getFullYear()===new Date(now).getFullYear()?{}:{year:'numeric'})});
}

export function createHome({api,action,t,lang,labelOf,avatarFor,iconButton,button,photos,desk,startCall,askRemove,choosePhoto,refresh,record,onHistory,notice}){
 let people=[],requests=[],onlyMissed=false,viewing='',callsRun=0;
 const el=(tag,name='',text='')=>{const e=document.createElement(tag);if(name)e.className=name;if(text)e.textContent=text;return e};
 const icon=(name,extra='')=>{const e=el('span','icon '+name+' '+extra);e.setAttribute('aria-hidden','true');return e};
 function picture(box,u){
  box.classList.remove(...[...box.classList].filter(c=>c.startsWith('tone-')));box.classList.add('tone-'+toneOf(u.username));
  box.replaceChildren(el('span','letter',labelOf(u).slice(0,1).toUpperCase()));photos.cover(box,u.id,u.photo);
 }
 function request(u){
  const name=labelOf(u),card=el('article','request'),text=el('div','grow');
  text.append(el('h3','',name),el('p','',t(u.outgoing?'requestSent':'wants')));card.append(avatarFor(name),text);
  const drop=async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()};
  if(u.outgoing)card.append(button(t('cancel'),drop,'text muted'));
  else card.append(iconButton('i-close',t('decline')+' '+name,drop,'quiet'),button(t('accept'),async()=>{await api('friends/respond',{id:u.id,action:'accept'});await refresh()},'pill small'));
  return card;
 }
 function tile(u){
  const name=labelOf(u),c=u.last,missed=c&&isMissed(c),video=c?c.video:true,e=el('article','tile'),box=el('div','tile-photo');
  e.dataset.user=u.id;picture(box,u);box.setAttribute('aria-hidden','true');
  const open=el('button','tile-open'),last=el('p','tile-last'+(missed?' missed':''));open.type='button';open.onclick=()=>show(u.id);
  if(c){last.append(icon(missed?'i-miss':c.outgoing?'i-out':'i-in'),el('span','',missed?t('missedOne'):t(video?'video':'voice')),el('time','',whenText(c.created,t,lang())))}
  else last.append(el('span','',t('noCalls')));
  open.setAttribute('aria-label',t('openPerson')+' '+name+'. '+(c?t(kindOf(c)[1]+(video?'Video':'Voice'))+', '+whenText(c.created,t,lang()):t('noCalls')));
  e.append(box,open,el('h3','',name),last,iconButton(video?'i-video':'i-call',t(video?'videoCallName':'callName')+' '+name,()=>startCall(u,video),'tile-call'));
  return e;
 }
 function render(){
  const list=$('friends');list.replaceChildren(...requests.map(request));
  const shown=sortPeople(people,labelOf).filter(u=>!onlyMissed||desk.matches||(u.last&&isMissed(u.last)));
  if(shown.length){const grid=el('div','tiles');grid.append(...shown.map(tile));list.append(grid)}
  else{
   const e=el('div','recents-empty'),missed=onlyMissed&&people.length;
   e.append(icon(missed?'i-miss':'i-people'),el('h3','',t(missed?'noMissed':'welcome')),el('p','',t(missed?'noMissedText':'empty')));
   if(!missed)e.append(button(t('add'),async()=>addContact(),'pill i-add'));
   list.append(e);
  }
  for(const b of $('filterMenu').querySelectorAll('[data-only]'))b.setAttribute('aria-checked',String((b.dataset.only==='1')===onlyMissed));
  $('filterBtn').classList.toggle('on',onlyMissed);
  if($('newCall').open)renderPicker();
  if(viewing){if(people.some(u=>u.id===viewing))renderPerson();else{viewing='';closeSheet('personView')}}
 }
 // Filter menu
 function menu(open){$('filterMenu').hidden=!open;$('filterBtn').setAttribute('aria-expanded',String(open));if(open)$('filterMenu').querySelector('button').focus()}
 $('filterBtn').onclick=()=>menu($('filterMenu').hidden);
 $('filterMenu').onclick=e=>{const b=e.target.closest('button');if(!b)return;menu(false);if(b.dataset.only===undefined)onHistory();else{onlyMissed=b.dataset.only==='1';render();window.scrollTo(0,0);$('filterBtn').focus()}};
 document.addEventListener('pointerdown',e=>{if(!$('filterMenu').hidden&&!e.target.closest('#filterMenu,#filterBtn'))menu(false)});
 document.addEventListener('keydown',e=>{
  const items=[...$('filterMenu').querySelectorAll('button')],open=!$('filterMenu').hidden;
  if(open&&['ArrowDown','ArrowUp'].includes(e.key)){e.preventDefault();items[(items.indexOf(document.activeElement)+(e.key==='ArrowDown'?1:items.length-1))%items.length].focus()}
  if(e.key!=='Escape')return;
  if(open){menu(false);$('filterBtn').focus()}
  // On a PC the person is part of the page, so the browser does not close it by itself.
  else if(desk.matches&&$('personView').open&&!document.querySelector('dialog:modal'))closeSheet('personView');
 });
 // New call
 function addContact(){closeSheet('newCall');if(desk.matches)$('query').focus();else openSheet('add')}
 function renderPicker(){
  const wanted=$('pickQuery').value.trim().toLowerCase().replace(/^@/,''),list=$('pickList');
  const found=[...people].sort((a,b)=>labelOf(a).localeCompare(labelOf(b))).filter(u=>labelOf(u).toLowerCase().includes(wanted)||u.username.includes(wanted));
  list.replaceChildren(...found.map(u=>{
   const name=labelOf(u),row=el('article','contact'),body=el('div','contact-body'),title=el('div','contact-title');
   title.append(el('h3','',name),el('p','','@'+u.username));
   const call=video=>async()=>{closeSheet('newCall');await startCall(u,video)};
   body.append(title,iconButton('i-call',t('callName')+' '+name,call(false)),iconButton('i-video',t('videoCallName')+' '+name,call(true)));
   row.append(avatarFor(name,u.id),body);return row;
  }));
  if(!found.length&&wanted)list.append(el('p','empty',t('noMatch')));
 }
 for(const b of document.querySelectorAll('[data-newcall]'))b.onclick=()=>{$('pickQuery').value='';renderPicker();openSheet('newCall')};
 $('pickQuery').addEventListener('input',renderPicker);$('pickAdd').onclick=addContact;
 // One person
 function renderPerson(){
  const u=people.find(p=>p.id===viewing);if(!u)return;
  picture($('personPhoto'),u);$('personName').textContent=labelOf(u);$('personUser').textContent='@'+u.username;
  $('personChange').textContent=t(u.photo?'changePhoto':'addPhoto');$('personChange').onclick=()=>choosePhoto(u.id);
  $('personNote').hidden=$('personPhotoRemove').hidden=!u.photoMine;
  $('personPhotoRemove').onclick=()=>action(async()=>{await api('photo/remove',{id:u.id});await refresh()});
  $('personVideo').onclick=()=>action(()=>startCall(u,true));$('personVoice').onclick=()=>action(()=>startCall(u,false));
  $('personRemove').onclick=()=>askRemove(u);
 }
 async function personCalls(id){
  const mine=++callsRun,list=$('personCalls');
  const page=await api('history?limit=4&peer='+id).catch(()=>null);
  if(mine!==callsRun||viewing!==id)return;
  list.replaceChildren(...(page?.calls||[]).map(c=>record(c)));
  if(page&&!page.calls.length)list.append(el('li','none',t('noCalls')));
 }
 function show(id){notice();viewing=id;$('personCalls').replaceChildren();renderPerson();$('personView').scrollTop=0;openSheet('personView');personCalls(id)}
 $('personView').addEventListener('close',()=>{const id=viewing;viewing='';$('friends').querySelector('[data-user="'+id+'"] .tile-open')?.focus({preventScroll:true})});
 return {
  update(friends){people=friends.filter(u=>u.status==='accepted');requests=friends.filter(u=>u.status!=='accepted').sort((a,b)=>a.outgoing-b.outgoing);render();if(viewing)personCalls(viewing)},
  render,reset(){people=[];requests=[];onlyMissed=false;viewing='';menu(false);$('friends').replaceChildren();$('pickList').replaceChildren();$('personPhoto').replaceChildren();$('personCalls').replaceChildren()}
 };
}
