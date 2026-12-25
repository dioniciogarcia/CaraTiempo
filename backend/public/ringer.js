// The ring heard while CaraTiempo is open. Browsers allow sound only after the first tap.
const AC=window.AudioContext||window.webkitAudioContext;
let audio=null,out=null,timer=0,ringing=false,ready=false;
function unlock(){
 if(!AC||ringing||(ready&&audio.state!=='interrupted'))return;
 try{audio||=new AC();audio.resume().then(()=>{ready=true;if(!ringing)audio.suspend()}).catch(()=>{})}catch{}
}
addEventListener('click',unlock,true);addEventListener('keydown',unlock,true);
function note(at,frequency,length){
 for(const [ratio,level] of [[1,.22],[2,.05]]){
  const tone=audio.createOscillator(),gain=audio.createGain();
  tone.frequency.value=frequency*ratio;gain.gain.setValueAtTime(0,at);gain.gain.linearRampToValueAtTime(level,at+.015);gain.gain.exponentialRampToValueAtTime(.0001,at+length);
  tone.connect(gain).connect(out);tone.start(at);tone.stop(at+length);
 }
}
function round(){
 try{navigator.vibrate?.([450,200,450])}catch{}
 if(!audio||audio.state!=='running')return;
 const t=audio.currentTime+.05;
 for(const start of [0,.9])[659.3,880,1108.7].forEach((f,i)=>note(t+start+i*.15,f,.55));
}
export function startRinging(){
 if(ringing)return;ringing=true;
 const begin=()=>{if(!ringing)return;if(audio){out=audio.createGain();out.connect(audio.destination)}round();clearInterval(timer);timer=setInterval(round,3000)};
 if(audio)audio.resume().then(begin,begin);else begin();
}
export function stopRinging(){
 if(!ringing)return;ringing=false;clearInterval(timer);
 try{navigator.vibrate?.(0)}catch{}
 out?.disconnect();out=null;audio?.suspend().catch(()=>{});
}
