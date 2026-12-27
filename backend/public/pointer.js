// A few bytes travel along the same encrypted peer connection as the media.
export function imagePoint(x,y,w,h,aspect,fill){
 if(!Number.isFinite(aspect)||aspect<=0||w<=0||h<=0)return null;
 const ih=fill?Math.max(h,w/aspect):Math.min(h,w/aspect),iw=ih*aspect;
 const p={x:(x-(w-iw)/2)/iw,y:(y-(h-ih)/2)/ih};
 return valid(p)?p:null;
}
const valid=p=>p&&Number.isFinite(p.x)&&Number.isFinite(p.y)&&p.x>=0&&p.x<=1&&p.y>=0&&p.y<=1;
export function screenPoint(p,w,h,aspect,fill,mirror){
 const ih=fill?Math.max(h,w/aspect):Math.min(h,w/aspect),iw=ih*aspect;
 return {x:(w-iw)/2+iw*(mirror?1-p.x:p.x),y:(h-ih)/2+ih*p.y};
}
export function createPointer(remote,local,button){
 let channel=null,enabled=false,markers=[],last=0,raf=0;
 function clear(){for(const m of markers)m.element.remove();markers=[];cancelAnimationFrame(raf);raf=0;local.classList.remove('ct-pointed');}
 function paint(){
  const time=performance.now();
  markers=markers.filter(m=>{if(m.until<=time||m.video.hidden||!m.video.videoWidth){m.element.remove();return false}return true});
  if(!markers.some(m=>m.video===local))local.classList.remove('ct-pointed');
  for(const m of markers){
   const r=m.video.getBoundingClientRect(),aspect=m.video.videoWidth/m.video.videoHeight;
   const p=screenPoint(m.point,r.width,r.height,aspect,getComputedStyle(m.video).objectFit==='cover',m.video===local&&!!local.closest('.mirror'));
   m.element.style.left=(r.left+p.x)+'px';m.element.style.top=(r.top+p.y)+'px';
   m.element.hidden=p.x<0||p.y<0||p.x>r.width||p.y>r.height;
  }
  raf=markers.length?requestAnimationFrame(paint):0;
 }
 function flash(video,point){
  for(const m of markers.filter(m=>m.video===video))m.element.remove();
  markers=markers.filter(m=>m.video!==video);
  if(video===local)local.classList.add('ct-pointed');
  const element=document.createElement('div');element.className='ct-pointer-mark';element.setAttribute('aria-hidden','true');document.body.append(element);
  markers.push({video,point,element,until:performance.now()+3500});if(!raf)paint();
 }
 function attach(ch){
  if(ch.label!=='ct-pointer-1')return;
  if(channel){ch.close();return}channel=ch;
  ch.onmessage=e=>{if(channel!==ch||typeof e.data!=='string'||e.data.length>128||!local.videoWidth||local.hidden)return;
   try{const p=JSON.parse(e.data),now=performance.now();if(valid(p)&&now-last>=150){last=now;flash(local,p)}}catch{}};
 }
 button.onclick=()=>{enabled=!enabled;button.setAttribute('aria-pressed',String(enabled));button.textContent=enabled?'Pointer on':'Pointer'};
 remote.addEventListener('click',e=>{
  if(!enabled||!remote.videoWidth)return;
  e.stopPropagation();e.preventDefault();
  const r=remote.getBoundingClientRect();
  const p=imagePoint(e.clientX-r.left,e.clientY-r.top,r.width,r.height,remote.videoWidth/remote.videoHeight,getComputedStyle(remote).objectFit==='cover');
  if(p&&channel?.readyState==='open'&&channel.bufferedAmount<1024){try{channel.send(JSON.stringify(p));flash(remote,p)}catch{}}
 },true);
 return {bind(pc,offer){pc.addEventListener('datachannel',e=>attach(e.channel));if(offer)try{attach(pc.createDataChannel('ct-pointer-1',{ordered:false,maxRetransmits:0}))}catch{}},
 reset(){try{channel?.close()}catch{}channel=null;clear();enabled=false;button.textContent='Pointer';button.setAttribute('aria-pressed','false')},
 show(visible){button.hidden=!visible;if(!visible&&enabled){enabled=false;button.textContent='Pointer';button.setAttribute('aria-pressed','false')}}};
}
