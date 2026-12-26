// The page that opens from a group invitation. The call itself lives in group-call.js.
import {createGroupCall} from './group-call.js?v=100';
const id=new URLSearchParams(location.search).get('id')||'';
const read=(k,f)=>{try{return JSON.parse(localStorage.getItem('vr2.'+k))??f}catch{return f}};
const valid=x=>typeof x==='string'&&/^[0-9a-f-]{36}$/i.test(x);
const lang=read('lang',navigator.language?.startsWith('es')?'es':'en')==='es'?'es':'en';document.documentElement.lang=lang;
let shell=null;try{if(parent!==window)shell=parent.ctShell||null}catch{}
let token='',lock=null;try{token=localStorage.getItem('ct.token')||sessionStorage.getItem('ct.token')||''}catch{}
function close(reason='left'){
 if(reason!=='left')try{sessionStorage.setItem('ct.callResult',reason)}catch{}
 lock?.release?.().catch(()=>{});
 if(shell)shell.close();else location.replace('/accounts');
}
if(!token||!valid(id)||!valid(read('browserId','')))close('accountInvalid');
else{
 const call=createGroupCall(document.getElementById('group'),{id,token,deviceId:read('browserId',''),lang,ids:true,sinkId:read('output',''),onEnd:close});
 void call.lobby();window.ctLeave=()=>call.finish();addEventListener('pagehide',()=>void call.finish());
 const awake=async()=>{if(read('wake',false)&&document.visibilityState==='visible'&&call.active&&(!lock||lock.released))try{lock=await navigator.wakeLock.request('screen')}catch{}};
 document.addEventListener('visibilitychange',awake);document.addEventListener('click',()=>setTimeout(awake,1500));
}
