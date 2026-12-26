// Runs before the first paint so the page never flashes the wrong theme.
// 'system' follows the phone; older saved values ('light' / 'dark') still count.
(function(){
 const dark=matchMedia('(prefers-color-scheme: dark)');
 let choice;
 function load(){choice='system';try{const saved=JSON.parse(localStorage.getItem('vr2.theme'));if(saved==='light'||saved==='dark')choice=saved}catch{}}
 load();
 function apply(){
  const theme=choice==='system'?(dark.matches?'dark':'light'):choice;
  document.documentElement.dataset.theme=theme;
  const meta=document.querySelector('meta[name=theme-color]');
  // Calls and sign-in are always dark, like the Android app.
  if(meta)meta.content=document.documentElement.classList.contains('always-dark')?'#080d18':theme==='light'?'#ffffff':'#000000';
 }
 dark.addEventListener('change',apply);
 // A change made in another CaraTiempo screen applies here too.
 addEventListener('storage',e=>{if(e.key==='vr2.theme'){load();apply()}});
 // Inside Contacts this page is a frame: take the notch and home bar sizes from the page around it.
 try{
  if(window.parent!==window&&window.parent.ctShell){
   const copy=()=>{const css=window.parent.getComputedStyle(window.parent.document.getElementById('insets'));for(const side of ['top','right','bottom','left'])document.documentElement.style.setProperty('--'+side,css['padding-'+side])};
   copy();addEventListener('resize',copy);
  }
 }catch{}
 window.ctTheme={get:()=>choice,apply,set(value){choice=['light','dark'].includes(value)?value:'system';try{if(choice==='system')localStorage.removeItem('vr2.theme');else localStorage.setItem('vr2.theme',JSON.stringify(choice))}catch{}apply()}};
 apply();
})();
