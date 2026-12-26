// The PC layout: call history on the left, the contacts on the right. Display only.
// Phones never use any of this; desk.css shows it in wide windows.
import {setOutput} from './output.js';
export const desk=matchMedia('(min-width:1000px) and (min-height:501px)');
const $=id=>document.getElementById(id);
const read=k=>{try{return JSON.parse(localStorage.getItem('vr2.'+k))||''}catch{return ''}};
const save=(k,v)=>{try{localStorage.setItem('vr2.'+k,JSON.stringify(v))}catch{}};

// Adding someone is a box in the sidebar on a PC and a sheet on a phone: the same form moves.
function place(){
 const home=desk.matches?$('addSlot'):$('add');
 for(const id of ['search','results'])home.append($(id));
 (desk.matches?$('wall'):$('friendsHome')).append($('friends'));
}
place();desk.addEventListener('change',place);

// Microphone and speakers used by the next call. Names appear once the microphone is allowed.
export function deviceChoice(select,kind,t){
 const key=kind==='audioinput'?'device':'output';
 const row=select.closest('[data-device]');
 async function fill(){
  let list=[];try{list=(await navigator.mediaDevices.enumerateDevices()).filter(d=>d.kind===kind&&d.deviceId&&!['default','communications'].includes(d.deviceId))}catch{}
  const named=list.some(d=>d.label),wanted=read(key);
  row.hidden=kind==='audiooutput'&&(!named||typeof HTMLMediaElement.prototype.setSinkId!=='function');
  select.replaceChildren(new Option(t('deviceDefault'),''),...(named?list.map(d=>new Option(d.label,d.deviceId)):[new Option(t('deviceShow'),'?')]));
  select.value=wanted;if(select.selectedIndex<0)select.value='';
 }
 select.addEventListener('change',async()=>{
  if(select.value!=='?'){save(key,select.value);return}
  select.value='';
  try{(await navigator.mediaDevices.getUserMedia({audio:true})).getTracks().forEach(track=>track.stop())}catch{}
  dispatchEvent(new Event('ctdevices'));
 });
 addEventListener('ctdevices',fill);navigator.mediaDevices?.addEventListener?.('devicechange',fill);
 fill();return fill;
}
export {setOutput};

// Settings on a PC: sections on the left, one at a time on the right. The media options
// live in the call page, so those sections show that page.
const MEDIA=['mic','video','connection'];
let section='account';
export function showSection(name=section){
 section=name;
 const dialog=$('settings'),frame=$('mediaFrame');dialog.dataset.section=name;
 for(const b of $('settingsNav').querySelectorAll('[data-go]')){if(b.dataset.go===name){b.setAttribute('aria-current','page');$('sectionTitle').textContent=b.textContent}else b.removeAttribute('aria-current')}
 const url='/?room=1&view=settings&section='+name;
 if(!desk.matches||!dialog.open||!MEDIA.includes(name)){frame.hidden=true;if(frame.getAttribute('src'))frame.removeAttribute('src');return}
 frame.hidden=false;if(frame.getAttribute('src')!==url)frame.src=url;
}
$('settingsNav').addEventListener('click',e=>{const b=e.target.closest('[data-go]');if(b)showSection(b.dataset.go)});
$('mediaFrame').addEventListener('load',()=>{
 // The microphone test has a link back to Contacts; here it returns to its section.
 try{
  const page=$('mediaFrame').contentDocument;
  if(page.querySelector('.mic-test')){page.querySelector('.account-header h1').hidden=true;page.querySelector('main').style.margin='0 0 0 36px';page.querySelector('.mic-test').style.margin='8px 0'}
  page.addEventListener('click',e=>{if(e.target.closest?.('a[href="/accounts"]')){e.preventDefault();$('mediaFrame').src='/?room=1&view=settings&section=mic'}})}catch{}
});
$('settings').addEventListener('close',()=>{showSection();dispatchEvent(new Event('ctdevices'))});
desk.addEventListener('change',()=>showSection());
$('settingsSignOut').onclick=()=>$('logout').click();
