// Runs before the first paint so the page never flashes the wrong theme.
// 'system' follows the phone; older saved values ('light' / 'dark') still count.
(function(){
 const dark=matchMedia('(prefers-color-scheme: dark)');
 let choice='system';
 try{const saved=JSON.parse(localStorage.getItem('vr2.theme'));if(saved==='light'||saved==='dark')choice=saved}catch{}
 function apply(){
  const theme=choice==='system'?(dark.matches?'dark':'light'):choice;
  document.documentElement.dataset.theme=theme;
  const meta=document.querySelector('meta[name=theme-color]');
  // Calls and sign-in are always dark, like the Android app.
  if(meta)meta.content=document.documentElement.classList.contains('always-dark')?'#080d18':theme==='light'?'#ffffff':'#080d18';
 }
 dark.addEventListener('change',apply);
 window.ctTheme={get:()=>choice,apply,set(value){choice=['light','dark'].includes(value)?value:'system';try{if(choice==='system')localStorage.removeItem('vr2.theme');else localStorage.setItem('vr2.theme',JSON.stringify(choice))}catch{}apply()}};
 apply();
})();
