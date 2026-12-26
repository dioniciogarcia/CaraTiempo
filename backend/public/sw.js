self.addEventListener('install',()=>self.skipWaiting());
self.addEventListener('activate',event=>event.waitUntil(self.clients.claim()));
self.addEventListener('fetch',()=>{});
const texts={
 en:{voice:'CaraTiempo voice call',video:'CaraTiempo video call',groupVoice:'CaraTiempo group voice call',groupVideo:'CaraTiempo group video call',calling:'is calling you',missed:'Missed call from',test:'Notifications work',testText:'Calls will arrive like this.',other:'Open CaraTiempo to see what is new.'},
 es:{voice:'Llamada de voz de CaraTiempo',video:'Videollamada de CaraTiempo',groupVoice:'Llamada grupal de voz',groupVideo:'Videollamada grupal',calling:'te está llamando',missed:'Llamada perdida de',test:'Las notificaciones funcionan',testText:'Así llegarán las llamadas.',other:'Abre CaraTiempo para ver las novedades.'}
};
// Every message must show something: iPhone withdraws the permission from apps that stay silent.
self.addEventListener('push',event=>{
 let m={};try{m=event.data.json()||{}}catch{}
 const t=texts[m.lang]||texts.en,name=typeof m.name==='string'&&m.name?m.name.charAt(0).toUpperCase()+m.name.slice(1):'CaraTiempo';
 const options={tag:'ct-'+(m.id||'info'),renotify:true,icon:'/icon-192.png',badge:'/badge.png',data:{type:m.type||''}};
 let title='CaraTiempo';
 if(m.type==='call'){title=name+' '+t.calling;options.body=t[m.group?(m.video?'groupVideo':'groupVoice'):(m.video?'video':'voice')];options.requireInteraction=true;options.vibrate=[450,200,450,200,450]}
 else if(m.type==='missed'){title=t.missed+' '+name;options.body=t[m.group?(m.video?'groupVideo':'groupVoice'):(m.video?'video':'voice')]}
 else if(m.type==='test'){title=t.test;options.body=t.testText}
 else options.body=t.other;
 const work=[self.registration.showNotification(title,options)];
 if(m.type==='missed'&&m.count&&navigator.setAppBadge)work.push(navigator.setAppBadge(m.count).catch(()=>{}));
 event.waitUntil(Promise.all(work));
});
self.addEventListener('notificationclick',event=>{
 event.notification.close();
 event.waitUntil((async()=>{
  const windows=await self.clients.matchAll({type:'window',includeUncontrolled:true});
  const open=windows.find(c=>c.frameType==='top-level'&&new URL(c.url).pathname.startsWith('/accounts'));
  if(open){open.postMessage({type:'open'});try{await open.focus();return}catch{}}
  await self.clients.openWindow('/accounts');
 })());
});
