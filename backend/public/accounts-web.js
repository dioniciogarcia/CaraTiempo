const $=id=>document.getElementById(id);
document.documentElement.dataset.theme='dark';
let token=sessionStorage.getItem('ct.token')||'';
function notice(text=''){$('message').textContent=text;$('message').hidden=!text}
const callResult=sessionStorage.getItem('ct.callResult');sessionStorage.removeItem('ct.callResult');sessionStorage.removeItem('ct.callContext');
if(callResult)notice(({micError:'Microphone unavailable. Check permissions and try again.',micLost:'Microphone disconnected.',accountInvalid:'Call unavailable. Please try again.',deviceBusy:'Already in this call on another device.',replaced:'Call opened on another device.',expired:'Call ended or expired.',full:'Call is full.',joinError:'Could not join the call.',relayError:'Relay unavailable.'})[callResult]||'Call ended.');
let device;
try{device=JSON.parse(localStorage.getItem('vr2.browserId'))}catch{}
if(!/^[0-9a-f-]{36}$/i.test(device||'')){device=crypto.randomUUID();localStorage.setItem('vr2.browserId',JSON.stringify(device))}
let create=false,busy=false,polling=false,sequence=0,lastDirectory=0,friendSignature='',callSignature='';
async function api(path,body){
 const credential=token;
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),10000);
 let response;
 try{response=await fetch('/api/'+path,{method:body?'POST':'GET',cache:'no-store',headers:{...(body?{'Content-Type':'application/json'}:{}),...(credential?{'Authorization':'Bearer '+credential}:{})},...(body?{body:JSON.stringify(body)}:{}),signal:controller.signal})}
 finally{clearTimeout(timer)}
 const data=await response.json().catch(()=>({}));
 if(!response.ok){if(response.status===401&&credential&&token===credential)clear();throw Error(data.error||'Account service unavailable')}
 return data;
}
function clear(){token='';sessionStorage.removeItem('ct.token');sessionStorage.removeItem('ct.callContext');$('login').hidden=false;$('lobby').hidden=true;sequence++;lastDirectory=0;friendSignature='';callSignature='';for(const id of ['friends','incoming','results','deviceList'])$(id).replaceChildren();$('incoming').hidden=true}
async function action(fn){if(busy)return;busy=true;sequence++;notice();try{await fn()}catch(e){notice(e.message||'Connection failed')}finally{busy=false}}
function button(label,fn,style='secondary'){const e=document.createElement('button');e.type='button';e.textContent=label;e.className=style;e.onclick=()=>action(fn);return e}
function section(parent,title){const e=document.createElement('h2');e.textContent=title;parent.append(e)}
function contact(parent,name,subtitle=''){
 const card=document.createElement('article');card.className='contact';
 const identity=document.createElement('div');identity.className='contact-identity';
 const avatar=document.createElement('span');avatar.className='account-avatar';avatar.setAttribute('aria-hidden','true');avatar.textContent=name.replace(/^@/,'').slice(0,1).toUpperCase()||'U';
 const title=document.createElement('div');title.className='contact-title';
 const label=document.createElement('h3');label.textContent=name;title.append(label);
 if(subtitle){const p=document.createElement('p');p.textContent=subtitle;title.append(p)}
 identity.append(avatar,title);card.append(identity);
 const row=document.createElement('div');row.className='contact-actions';card.append(row);parent.append(card);return row;
}
function join(id,name,video){
 sessionStorage.setItem('ct.callContext',JSON.stringify({id,name,video:!!video}));
 location.href='/?call='+encodeURIComponent(id);
}
function renderIncoming(calls){
 const signature=JSON.stringify(calls.map(c=>[c.id,c.username,c.video]));
 if(signature===callSignature)return;
 callSignature=signature;
 const inbox=$('incoming');inbox.replaceChildren();inbox.hidden=!calls.length;
 if(calls.length)section(inbox,'Incoming call'+(calls.length===1?'':'s'));
 for(const call of calls){
  const row=contact(inbox,'@'+call.username,call.video?'Video call':'Voice call');
  row.append(button('Answer',()=>join(call.id,call.username,call.video),'answer'),button('Decline',async()=>{await api('calls/end',{id:call.id});await refresh()},'decline'));
 }
}
function renderFriends(friends){
 const signature=JSON.stringify(friends.map(u=>[u.id,u.username,u.status,u.outgoing]));
 if(signature===friendSignature)return;
 friendSignature=signature;
 const list=$('friends');list.replaceChildren();
 const accepted=friends.filter(u=>u.status==='accepted');const requests=friends.filter(u=>u.status!=='accepted');
 section(list,'Your contacts');
 if(!accepted.length){const p=document.createElement('p');p.className='hint';p.textContent='Search for a username to add your first contact.';list.append(p)}
 for(const u of accepted){
  const row=contact(list,'@'+u.username);
  for(const video of [false,true])row.append(button(video?'Video':'Voice',async()=>{const call=await api('calls/create',{id:u.id,video});join(call.id,u.username,video)},video?'secondary':'primary'));
  row.append(button('Remove',async()=>{if(confirm('Remove @'+u.username+' from contacts?')){await api('friends/respond',{id:u.id,action:'remove'});await refresh()}},'subtle'));
 }
 if(requests.length)section(list,'Friend requests');
 for(const u of requests){
  const row=contact(list,'@'+u.username,u.outgoing?'Request sent':'Wants to connect');
  if(!u.outgoing)row.append(button('Accept',async()=>{await api('friends/respond',{id:u.id,action:'accept'});await refresh()},'primary'));
  row.append(button(u.outgoing?'Cancel':'Decline',async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()}));
 }
}
async function refresh(directory=true){
 if(!token)return;
 const n=++sequence,credential=token;
 const result=await Promise.all(directory?[api('me'),api('friends'),api('calls')]:[api('calls')]);
 if(n!==sequence||token!==credential)return;
 if(directory){const [me,f,c]=result;$('who').textContent='@'+me.username;$('login').hidden=true;$('lobby').hidden=false;renderFriends(f.friends);renderIncoming(c.calls);lastDirectory=Date.now()}
 else renderIncoming(result[0].calls);
 $('connectionState').textContent='Listening for calls';
}
$('switch').onclick=()=>{create=!create;$('loginTitle').textContent=create?'Create account':'Sign in';$('submit').textContent=create?'Create account':'Sign in';$('switch').textContent=create?'Already have an account?':'Create account';$('password').autocomplete=create?'new-password':'current-password'};
$('credentials').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api(create?'register':'login',{username:$('username').value,password:$('password').value,deviceId:device,deviceName:/iPhone/i.test(navigator.userAgent)?'iPhone browser':'Web browser',platform:'web'});$('password').value='';token=data.token;sessionStorage.setItem('ct.token',token);await refresh()})};
$('search').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api('search?username='+encodeURIComponent($('query').value));const results=$('results');results.replaceChildren();if(!data.users.length){notice('No matching user');return}for(const u of data.users){const row=contact(results,'@'+u.username,u.status==='none'?'Not in contacts':u.status==='accepted'?'Contact':'Request pending');if(u.status==='none')row.append(button('Add friend',async()=>{await api('friends/request',{id:u.id});results.replaceChildren();await refresh()},'primary'))}})};
$('refresh').onclick=()=>action(()=>refresh());
async function renderDevices(){const data=await api('devices');const list=$('deviceList');list.replaceChildren();for(const d of data.devices){const row=contact(list,d.name,d.id===data.current?'This device':d.platform||'Other device');if(d.id!==data.current)row.append(button('Remove',async()=>{if(confirm('Sign out this device?')){await api('devices/revoke',{id:d.id});await renderDevices()}},'subtle'))}}
$('devices').onclick=()=>action(renderDevices);
$('logout').onclick=()=>action(async()=>{await api('logout',{});clear()});
async function poll(){
 if(!token||busy||polling||document.visibilityState!=='visible')return;
 polling=true;
 try{await refresh(Date.now()-lastDirectory>=30000||$('lobby').hidden)}catch(e){if(token)$('connectionState').textContent='Reconnecting…';notice(e.message||'Connection failed')}finally{polling=false}
}
if(token)poll();
setInterval(poll,3000);
document.addEventListener('visibilitychange',poll);
window.addEventListener('pageshow',poll);
window.addEventListener('online',poll);
if('serviceWorker'in navigator)navigator.serviceWorker.register('/sw.js').catch(()=>{});
