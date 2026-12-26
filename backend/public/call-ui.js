// Presentation only: panels, the tap that hides controls, and the movable own picture.
// The call itself lives in app.js and never depends on this file.
import {openSheet} from './sheets.js?v=90';
import {readSpot,toPixels,toSpot,inside,avoid} from './preview-spot.js?v=100';
const $=id=>document.getElementById(id),body=document.body,shell=$('shell'),box=$('localBox');

let host=null;try{if(window.parent!==window)host=window.parent.ctShell||null}catch{}
if(host)$('back').addEventListener('click',e=>{e.preventDefault();host.close()});
// Settings opened from Contacts returns there; opened from a call it just closes.
const query=new URLSearchParams(location.search),part=query.get('section');
if(query.get('view')==='settings'&&['mic','video','connection'].includes(part)){
 // One section, shown inside the PC settings window.
 document.documentElement.classList.remove('always-dark');window.ctTheme.apply();
 body.classList.add('settings-only','settings-part');body.dataset.part=part;$('micTestLink').hidden=false;$('settings').show();document.activeElement?.blur();
}else if(query.get('view')==='settings'){
 body.classList.add('settings-only');openSheet('settings');
 $('settings').addEventListener('close',()=>{if(host)host.close();else if(history.length>1&&document.referrer.startsWith(location.origin))history.back();else location.replace('/accounts')});
}
if(!document.fullscreenEnabled)$('fullscreen').hidden=true;

$('fit').onclick=()=>{const all=body.classList.toggle('show-all');$('fit').dataset.l=all?'fill':'fit'};
$('videoStage').addEventListener('click',e=>{if(e.pointerType!=='mouse'&&!e.target.closest('#localBox')&&body.dataset.remote==='true')body.classList.toggle('controls-hidden')});

// Controls always come back when the picture stops, and the page follows what app.js reports.
let remote='',local='';
function follow(){
 if(body.dataset.remote!==remote){remote=body.dataset.remote;body.classList.remove('controls-hidden');measure();fill(remote==='true');wake()}
 if(body.dataset.phase!=='active')for(const id of ['details','outputPanel'])if($(id).open)$(id).close();
 // Your own picture reads like a mirror; the other person still sees it the right way round.
 const track=$('localVideo').srcObject?.getVideoTracks?.()[0];
 body.classList.toggle('mirror',!!track&&track.getSettings?.().facingMode!=='environment');
 if(body.dataset.local!==local){local=body.dataset.local;place(false)}
}
new MutationObserver(follow).observe(body,{attributes:true,attributeFilter:['data-remote','data-phase','data-local']});
$('localVideo').addEventListener('loadedmetadata',follow);
function measure(){
 const height=body.dataset.remote==='true'?innerHeight-shell.getBoundingClientRect().top:$('call').offsetHeight+34;
 if(height>0)body.style.setProperty('--panel',Math.round(Math.min(height,innerHeight*.6))+'px');
}
new ResizeObserver(()=>{if(!body.classList.contains('controls-hidden'))measure()}).observe(shell);
new ResizeObserver(()=>{if(!body.classList.contains('controls-hidden'))measure()}).observe($('call'));
addEventListener('resize',()=>{measure();place(false)});
new MutationObserver(()=>place()).observe(body,{attributes:true,attributeFilter:['class','data-remote','data-phase','style']});
$('details').addEventListener('toggle',()=>place());new MutationObserver(()=>place()).observe($('details'),{attributes:true,attributeFilter:['open']});

// PC: live video fills the window and covers the contacts until asked for; the mouse brings the controls back.
const roomy=matchMedia('(min-width:640px) and (min-height:501px)');
let idle=0;
// Contacts are beside the call only when the page around it is in its PC layout.
const beside=(host?window.parent:window).matchMedia('(min-width:1000px) and (min-height:501px)');
beside.addEventListener('change',()=>fill(body.dataset.remote==='true'));
function fill(on){
 host?.wide(on);$('showContacts').hidden=!host||!beside.matches||body.dataset.remote!=='true';
 body.classList.toggle('beside',!on);const key=on?'showContacts':'hideContacts';$('showContacts').dataset.l=key;
}
$('showContacts').onclick=()=>fill(!host.isWide());
function wake(){
 clearTimeout(idle);if(body.dataset.remote!=='true')return;
 body.classList.remove('controls-hidden');
 idle=setTimeout(()=>{if(body.dataset.remote==='true'&&roomy.matches&&matchMedia('(hover:hover)').matches&&!document.querySelector('dialog[open]')&&!shell.querySelector('.control:hover,.round:hover,:focus-visible'))body.classList.add('controls-hidden')},3500);
}
addEventListener('pointermove',e=>{if(e.pointerType==='mouse'&&!start)wake()});addEventListener('keydown',wake);
const canFloat=document.pictureInPictureEnabled&&typeof $('remoteVideo').requestPictureInPicture==='function';
$('floating').hidden=!canFloat;
$('floating').onclick=()=>{(document.pictureInPictureElement?document.exitPictureInPicture():$('remoteVideo').requestPictureInPicture()).catch(()=>{})};

// Drag your own picture anywhere. It stays where you leave it, also when the phone turns and in the next
// call; while the call controls are on screen it only moves off them. Nothing here touches the video itself.
let start=null,spot=readSpot((()=>{try{return JSON.parse(localStorage.getItem('vr2.previewSpot'))}catch{return null}})());
const sizeOf=()=>({width:box.offsetWidth,height:box.offsetHeight});
function area(){
 const css=getComputedStyle(safeBox),edge=side=>parseFloat(css['padding'+side])||0,dock=$('details').open&&!$('details').matches(':modal')&&roomy.matches?340:0,gap=roomy.matches?24:14;
 return {left:edge('Left')+gap,top:edge('Top')+gap,right:innerWidth-edge('Right')-gap-dock,bottom:innerHeight-Math.max(edge('Bottom'),0)-gap};
}
// The safe areas of the phone, as pixels.
const safeBox=document.createElement('i');safeBox.className='safe-box';body.append(safeBox);
function blocks(){
 if(body.classList.contains('controls-hidden'))return [];
 // The panel slides in and out, so its resting place counts, not where it is right now.
 if(body.dataset.remote==='true'&&!roomy.matches)return [{left:shell.offsetLeft,top:shell.offsetTop,right:shell.offsetLeft+shell.offsetWidth,bottom:shell.offsetTop+shell.offsetHeight}];
 return ['.controls','.head-tools'].map(q=>shell.querySelector(q).getBoundingClientRect()).filter(r=>r.width&&r.height);
}
const move=p=>{box.style.transform=`translate(${p.left}px,${p.top}px)`};
function place(smooth=true){
 if(start||body.dataset.local!=='true'||!box.offsetWidth)return;
 const a=area(),size=sizeOf();
 if(!smooth)box.classList.add('dragging');
 move(avoid(toPixels(spot,a,size),size,a,blocks()));
 if(!smooth){void box.offsetWidth;box.classList.remove('dragging')}
}
box.addEventListener('pointerdown',e=>{
 if(e.target.closest('button')||e.button>0||start)return;
 const r=box.getBoundingClientRect();start={id:e.pointerId,x:e.clientX-r.left,y:e.clientY-r.top,area:area(),size:sizeOf(),at:null};
 box.setPointerCapture(e.pointerId);box.classList.add('dragging');
});
box.addEventListener('pointermove',e=>{if(start?.id!==e.pointerId)return;start.at=inside(e.clientX-start.x,e.clientY-start.y,start.area,start.size);move(start.at)});
function drop(e){
 if(start?.id!==e.pointerId)return;const {at,area:a,size}=start;start=null;box.classList.remove('dragging');
 if(at){spot=toSpot(at.left,at.top,a,size);try{localStorage.setItem('vr2.previewSpot',JSON.stringify(spot))}catch{}}
 place();
}
box.addEventListener('pointerup',drop);box.addEventListener('pointercancel',drop);
new ResizeObserver(()=>place(false)).observe(box);
follow();measure();
