const $=id=>document.getElementById(id);
document.documentElement.dataset.theme='dark';
let token=sessionStorage.getItem('ct.token')||'';
let device;
try{device=JSON.parse(localStorage.getItem('vr2.browserId'))}catch{}
if(!/^[0-9a-f-]{36}$/i.test(device||'')){device=crypto.randomUUID();localStorage.setItem('vr2.browserId',JSON.stringify(device))}
let create=false,busy=false,sequence=0;
async function api(path,body){
  const response=await fetch('/api/'+path,{method:body?'POST':'GET',headers:{...(body?{'Content-Type':'application/json'}:{}),...(token?{'Authorization':'Bearer '+token}:{})},...(body?{body:JSON.stringify(body)}:{})});
  const data=await response.json().catch(()=>({}));
  if(!response.ok){if(response.status===401&&token)clear();throw Error(data.error||'Account service unavailable')}
  return data;
}
function clear(){token='';sessionStorage.removeItem('ct.token');$('login').hidden=false;$('lobby').hidden=true;sequence++}
async function action(fn){if(busy)return;busy=true;$('message').textContent='';try{await fn()}catch(e){$('message').textContent=e.message||'Connection failed'}finally{busy=false}}
function button(label,fn,secondary=false){const e=document.createElement('button');e.type='button';e.textContent=label;e.className='compact'+(secondary?' secondary':'');e.onclick=()=>action(fn);return e}
function section(parent,title){const e=document.createElement('h2');e.textContent=title;parent.append(e)}
function contact(parent,label){const card=document.createElement('div');card.className='contact';const name=document.createElement('h3');name.textContent=label;card.append(name);const row=document.createElement('div');row.className='account-row';card.append(row);parent.append(card);return row}
function join(id){location.href='/?call='+encodeURIComponent(id)}
async function refresh(){
  if(!token)return;
  const n=++sequence;
  const [me,f,c]=await Promise.all([api('me'),api('friends'),api('calls')]);
  if(n!==sequence||!token)return;
  $('who').textContent='@'+me.username;
  $('login').hidden=true;$('lobby').hidden=false;
  const inbox=$('incoming');inbox.replaceChildren();
  if(c.calls.length)section(inbox,'Incoming calls');
  for(const call of c.calls){const row=contact(inbox,'@'+call.username+' · '+(call.video?'Video':'Voice'));
    row.append(button('Join',()=>join(call.id)),button('Decline',async()=>{await api('calls/end',{id:call.id});await refresh()},true))}
  const list=$('friends');list.replaceChildren();
  section(list,'Friends');
  if(!f.friends.length){const p=document.createElement('p');p.className='hint';p.textContent='Search for a username to add your first friend.';list.append(p)}
  for(const u of f.friends){const row=contact(list,'@'+u.username+(u.status==='pending'?(u.outgoing?' · Request sent':' · Incoming request'):''));
    if(u.status==='accepted'){
      for(const video of [false,true])row.append(button(video?'Video call':'Call',async()=>{const call=await api('calls/create',{id:u.id,video});join(call.id)}));
    }else if(!u.outgoing)row.append(button('Accept',async()=>{await api('friends/respond',{id:u.id,action:'accept'});await refresh()}));
    row.append(button(u.status==='accepted'?'Remove':u.outgoing?'Cancel':'Decline',async()=>{await api('friends/respond',{id:u.id,action:'remove'});await refresh()},true));
  }
}
$('switch').onclick=()=>{create=!create;$('loginTitle').textContent=create?'Create account':'Sign in';$('submit').textContent=create?'Create account':'Sign in';$('switch').textContent=create?'Already have an account?':'Create account';$('password').autocomplete=create?'new-password':'current-password'};
$('credentials').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api(create?'register':'login',{username:$('username').value,password:$('password').value,deviceId:device,deviceName:/iPhone/i.test(navigator.userAgent)?'iPhone browser':'Web browser',platform:'web'});$('password').value='';token=data.token;sessionStorage.setItem('ct.token',token);await refresh()})};
$('search').onsubmit=e=>{e.preventDefault();action(async()=>{const data=await api('search?username='+encodeURIComponent($('query').value));const results=$('results');results.replaceChildren();if(!data.users.length){$('message').textContent='No matching user';return}for(const u of data.users){const row=contact(results,'@'+u.username+' · '+u.status);if(u.status==='none')row.append(button('Add friend',async()=>{await api('friends/request',{id:u.id});results.replaceChildren();await refresh()}))}})};
$('refresh').onclick=()=>action(refresh);
async function renderDevices(){const data=await api('devices');const list=$('deviceList');list.replaceChildren();for(const d of data.devices){const row=contact(list,d.name+(d.id===data.current?' · This device':''));if(d.id!==data.current)row.append(button('Remove',async()=>{await api('devices/revoke',{id:d.id});await renderDevices()},true))}}
$('devices').onclick=()=>action(renderDevices);
$('logout').onclick=()=>action(async()=>{await api('logout',{});clear()});
if(token)action(refresh);
setInterval(()=>{if(token&&!busy&&document.visibilityState==='visible')action(refresh)},12000);
document.addEventListener('visibilitychange',()=>{if(token&&document.visibilityState==='visible')action(refresh)});
