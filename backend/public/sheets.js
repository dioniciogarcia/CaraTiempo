// Bottom sheets and full-screen panels, built on the browser's own <dialog>.
// data-dock names the window size where a sheet becomes a side panel that leaves the rest usable.
export function openSheet(id){const d=document.getElementById(id);if(d&&!d.open){if(d.dataset.dock&&matchMedia(d.dataset.dock).matches)d.show();else d.showModal()}return d}
export function closeSheet(d){
 if(typeof d==='string')d=document.getElementById(d);
 if(!d?.open||d.classList.contains('closing'))return;
 if(matchMedia('(prefers-reduced-motion: reduce)').matches){d.close();return}
 let done=false;const finish=()=>{if(done)return;done=true;d.classList.remove('closing');d.close()};
 d.classList.add('closing');d.addEventListener('animationend',e=>{if(e.target===d)finish()},{once:true});setTimeout(finish,260);
}
export function closeAll(){for(const d of document.querySelectorAll('dialog[open]')){d.classList.remove('closing');d.close()}}
document.addEventListener('click',e=>{
 const opener=e.target.closest('[data-open]');if(opener){openSheet(opener.dataset.open);return}
 const closer=e.target.closest('[data-close]');if(closer){closeSheet(closer.closest('dialog'));return}
 // A tap outside a bottom sheet closes it.
 if(e.target.nodeName==='DIALOG'&&e.target.classList.contains('sheet')){
  const r=e.target.getBoundingClientRect();
  if(e.clientY<r.top||e.clientY>r.bottom||e.clientX<r.left||e.clientX>r.right)closeSheet(e.target);
 }
});
document.addEventListener('cancel',e=>{if(e.target.nodeName==='DIALOG'){e.preventDefault();closeSheet(e.target)}},true);
