// Presentation only: panels, the tap that hides controls, and the movable own picture.
// The call itself lives in app.js and never depends on this file.
import {openSheet} from './sheets.js?v=90';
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
let remote='';
function follow(){
 if(body.dataset.remote!==remote){remote=body.dataset.remote;body.classList.remove('controls-hidden');measure();fill(remote==='true');wake()}
 if(body.dataset.phase!=='active')for(const id of ['details','outputPanel'])if($(id).open)$(id).close();
 // Your own picture reads like a mirror; the other person still sees it the right way round.
 const track=$('localVideo').srcObject?.getVideoTracks?.()[0];
 body.classList.toggle('mirror',!!track&&track.getSettings?.().facingMode!=='environment');
}
new MutationObserver(follow).observe(body,{attributes:true,attributeFilter:['data-remote','data-phase','data-local']});
$('localVideo').addEventListener('loadedmetadata',follow);
function measure(){
 const height=body.dataset.remote==='true'?innerHeight-shell.getBoundingClientRect().top:$('call').offsetHeight+34;
 if(height>0)body.style.setProperty('--panel',Math.round(Math.min(height,innerHeight*.6))+'px');
}
new ResizeObserver(()=>{if(!body.classList.contains('controls-hidden'))measure()}).observe(shell);
new ResizeObserver(()=>{if(!body.classList.contains('controls-hidden'))measure()}).observe($('call'));
addEventListener('resize',()=>{place(0,0);measure()});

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

// Drag your own picture; it settles in the nearest corner.
let start=null,at={x:0,y:0};
function place(x,y){at={x,y};box.style.transform=x||y?`translate(${x}px,${y}px)`:''}
box.addEventListener('pointerdown',e=>{if(e.target.closest('button'))return;start={x:e.clientX-at.x,y:e.clientY-at.y};box.setPointerCapture(e.pointerId);box.classList.add('dragging')});
box.addEventListener('pointermove',e=>{if(start)place(e.clientX-start.x,e.clientY-start.y)});
function drop(){
 if(!start)return;start=null;box.classList.remove('dragging');
 const r=box.getBoundingClientRect(),home={left:r.left-at.x,top:r.top-at.y},css=getComputedStyle(document.documentElement);
 const safe=side=>parseFloat(css.getPropertyValue('--'+side))||0;
 const left=r.left+r.width/2<innerWidth/2,top=r.top+r.height/2<innerHeight/2;
 place(left?16+safe('left')-home.left:0,top?16+safe('top')+Math.max(0,44)-home.top:0);
}
box.addEventListener('pointerup',drop);box.addEventListener('pointercancel',drop);
follow();measure();
