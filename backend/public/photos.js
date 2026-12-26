// Contact photos: downloaded with the session, kept in memory only, and reduced here before they are sent.
const LIMIT=380*1024,EDGE=1280;
export function createPhotos(getToken){
 // A version never changes its picture, so each one is asked for once.
 const ready=new Map(),waiting=new Map();
 function load(id,version){
  if(ready.has(version))return Promise.resolve(ready.get(version));
  if(waiting.has(version))return waiting.get(version);
  const credential=getToken();
  const work=(async()=>{
   try{
    const r=await fetch('/api/photo?id='+encodeURIComponent(id)+'&v='+encodeURIComponent(version),{headers:{Authorization:'Bearer '+credential}});
    if(!r.ok)return '';
    const blob=await r.blob();if(credential!==getToken())return '';
    const url=URL.createObjectURL(blob);ready.set(version,url);return url;
   }catch{return ''}finally{waiting.delete(version)}
  })();
  waiting.set(version,work);return work;
 }
 return {
  // Puts the photo over whatever the element shows; the initial stays underneath until it arrives.
  cover(element,id,version){
   element.querySelector('img.photo')?.remove();
   if(!version)return;
   const img=document.createElement('img');img.className='photo';img.alt='';img.draggable=false;img.decoding='async';
   const show=url=>{if(url)img.src=url;else img.remove()};
   if(ready.has(version))show(ready.get(version));else{img.hidden=true;load(id,version).then(url=>{img.hidden=false;show(url)})}
   element.append(img);
  },
  keep(versions){for(const [version,url] of ready)if(!versions.has(version)){URL.revokeObjectURL(url);ready.delete(version)}},
  clear(){this.keep(new Set())}
 };
}
// Drawing it again also leaves out the place and date that cameras hide inside a photo.
export async function reducePhoto(file){
 const url=URL.createObjectURL(file),img=new Image();
 try{
  img.src=url;await img.decode();
  const scale=Math.min(1,EDGE/Math.max(img.naturalWidth,img.naturalHeight)),canvas=document.createElement('canvas');
  canvas.width=Math.round(img.naturalWidth*scale);canvas.height=Math.round(img.naturalHeight*scale);
  const c=canvas.getContext('2d');c.fillStyle='#fff';c.fillRect(0,0,canvas.width,canvas.height);c.drawImage(img,0,0,canvas.width,canvas.height);
  for(const quality of [.84,.7,.55,.4]){const blob=await new Promise(done=>canvas.toBlob(done,'image/jpeg',quality));if(blob&&blob.size<=LIMIT)return blob}
 }finally{URL.revokeObjectURL(url)}
 throw Error('Photo too large');
}
