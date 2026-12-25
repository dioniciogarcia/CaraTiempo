// Calls, the private room and media settings open on top of Contacts, inside the same page.
// The web address never changes and Contacts stays loaded underneath, like Messenger.
const $=id=>document.getElementById(id);
let frame=null,isCall=false,whenClosed=null,backing=false;
if(history.state?.ctFrame)history.replaceState(null,'');
export const frameOpen=()=>!!frame;
// On a PC live video covers the contacts too; the call page says when.
function wide(on){if(document.body.classList.toggle('frame-wide',!!on)!==undefined)dispatchEvent(new Event('ctwide'))}
// True while someone is talking or connecting; nothing else may take over the screen then.
export function callOpen(){
 if(!frame)return false;if(isCall)return true;
 try{return ['active','joining'].includes(frame.contentDocument?.body?.dataset.phase)}catch{return false}
}
export function openFrame(url,{call=false,closed=null}={}){
 frame?.remove();wide(false);
 isCall=call;whenClosed=closed;
 frame=document.createElement('iframe');frame.className='screen';frame.title='CaraTiempo';
 frame.allow='microphone; camera; autoplay; fullscreen; screen-wake-lock; speaker-selection; picture-in-picture';
 frame.src=url;
 const mine=frame;
 frame.addEventListener('load',()=>{
  if(frame!==mine)return;
  // A link back to Contacts, on whatever page is inside, simply closes it.
  try{mine.contentDocument.addEventListener('click',e=>{if(e.target.closest?.('a[href="/accounts"]')){e.preventDefault();closeFrame()}})}catch{}
  mine.focus();
 });
 document.body.append(frame);document.documentElement.classList.add('always-dark');window.ctTheme.apply();
 // One history step, so the phone's Back button closes this screen instead of leaving CaraTiempo.
 if(!history.state?.ctFrame)history.pushState({ctFrame:true},'');
}
export function closeFrame(){
 if(!frame)return;
 wide(false);
 const old=frame,done=whenClosed;frame=null;whenClosed=null;isCall=false;
 old.classList.add('closing');setTimeout(()=>old.remove(),220);
 document.documentElement.classList.remove('always-dark');window.ctTheme.apply();
 if(history.state?.ctFrame){backing=true;history.back()}
 done?.();
}
addEventListener('popstate',()=>{
 if(backing){backing=false;if(frame&&!history.state?.ctFrame)history.pushState({ctFrame:true},'');return}
 if(!frame)return;
 // Back during a call hangs up, as leaving the page always did.
 try{frame.contentWindow.ctLeave?.()}catch{}
 closeFrame();
});
// What the screen inside is allowed to ask of this page.
window.ctShell={close:closeFrame,wide,isWide:()=>document.body.classList.contains('frame-wide')};
