// The original root supports legacy invitations and contact-call links.
// Only a plain visit should enter the account lobby.
(function(){
 const query=new URLSearchParams(location.search);
 const fragment=new URLSearchParams(location.hash.slice(1));
 const room=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(query.get('call')||'');
 if(room||query.get('room')==='1'||fragment.has('invite'))return;
 // Older builds removed the invite fragment before marking the URL. Preserve
 // refresh in those existing guest tabs, but new links receive ?room=1.
 try{if(/^[a-f0-9]{64}$/.test(sessionStorage.getItem('vr.invite')||''))return}catch{}
 document.documentElement.classList.add('redirecting-home');
 location.replace('/accounts');
})();
