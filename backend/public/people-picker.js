// "Add people" sheet, used in private calls and in groups.
import {closeSheet} from './sheets.js?v=90';
const TEXT={
 en:{title:'Add people',hint:n=>n===1?'You can add one more person.':'You can add up to '+n+' people.',add:'Add to call',adding:'Adding…',none:'No other contacts to add.',loading:'Loading contacts…',failed:'Could not load your contacts.',close:'Close'},
 es:{title:'Añadir personas',hint:n=>n===1?'Puedes añadir a una persona más.':'Puedes añadir hasta '+n+' personas.',add:'Añadir a la llamada',adding:'Añadiendo…',none:'No hay más contactos para añadir.',loading:'Cargando contactos…',failed:'No se pudieron cargar tus contactos.',close:'Cerrar'}
};
// What the server answers, for people who read Spanish.
const ES={'A contact is on another call':'Un contacto está en otra llamada.','A contact is already in a group call':'Un contacto ya está en una llamada grupal.','Group limit is four people':'El límite es de cuatro personas.','Call limit reached':'Demasiadas llamadas. Intenta más tarde.','Wait until you are both connected.':'Espera a que ambos estén conectados.','Wait until the call is connected.':'Espera a que la llamada se conecte.','Someone is already being added.':'Ya se está añadiendo a alguien.','This call has ended.':'Esta llamada terminó.'};
const make=(tag,cls,text)=>{const e=document.createElement(tag);if(cls)e.className=cls;if(text!==undefined)e.textContent=text;return e};
export function createPicker({parent,friends,photos,lang='en'}){
 const t=TEXT[lang]||TEXT.en,box=make('dialog','sheet night people-picker');box.setAttribute('aria-labelledby','peoplePickerTitle');
 const head=make('div','sheet-head'),title=make('h2','',t.title),x=make('button','round quiet i-close'),hint=make('p','sheet-intro'),list=make('div','picker-list'),error=make('p','picker-error'),go=make('button','pill wide',t.add);
 title.id='peoplePickerTitle';title.tabIndex=-1;x.type=go.type='button';x.setAttribute('data-close','');x.setAttribute('aria-label',t.close);go.id='pickerAdd';error.setAttribute('role','alert');
 head.append(title,x);box.append(head,hint,list,error,go);parent.append(box);
 let turn=0;
 return {
  close(){closeSheet(box)},
  async open({max,exclude=[],send}){
   const mine=++turn,chosen=()=>[...list.querySelectorAll('input:checked')];
   hint.textContent=t.hint(max);error.textContent='';go.textContent=t.add;go.disabled=true;list.replaceChildren(make('p','hint',t.loading));
   if(!box.open)box.showModal();title.focus();
   let people;try{people=(await friends()).filter(p=>p.status==='accepted'&&!exclude.includes(p.id))}catch{if(mine===turn)list.replaceChildren(make('p','hint',t.failed));return}
   if(mine!==turn)return;
   list.replaceChildren(...people.map(p=>{
    const row=make('label','picker-row'),name=p.displayName||p.username.replace(/^./,c=>c.toUpperCase()),face=make('span','avatar',name.charAt(0).toUpperCase()),tick=make('input');
    face.setAttribute('aria-hidden','true');if(p.photo)photos.cover(face,p.id,p.photo);tick.type='checkbox';tick.value=p.id;
    tick.onchange=()=>{const full=chosen().length>=max;for(const i of list.querySelectorAll('input'))i.disabled=full&&!i.checked;go.disabled=!chosen().length};
    row.append(face,make('span','grow',name),tick);return row;
   }));
   if(!people.length)list.append(make('p','hint',t.none));
   go.onclick=async()=>{
    const ids=chosen().map(i=>i.value);if(!ids.length)return;go.disabled=true;go.textContent=t.adding;error.textContent='';
    try{await send(ids);closeSheet(box)}catch(e){error.textContent=lang==='es'?ES[e.message]||'No se pudo añadir. Intenta de nuevo.':e.message}
    finally{go.textContent=t.add;go.disabled=!chosen().length}
   };
  }
 };
}
