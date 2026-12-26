// Dropped connections that resume, and private calls that become group calls, with the real server objects.
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {Accounts,Room} from '../worker.js';
let now=Date.now();Date.now=()=>now;
const db=new DatabaseSync(':memory:'),waits=[],pushes=[];let alarmAt=null;
const storage={sql:{exec(q,...args){const st=db.prepare(q),rows=st.columns().length?st.all(...args):(st.run(...args),[]);return {toArray:()=>rows}}},setAlarm:async t=>{alarmAt=t}};
const env={ACCOUNT_PEPPER:'test-only-pepper-0123456789-0123456789',FCM_SERVICE_ACCOUNT:'{}'};
const accounts=new Accounts({storage,waitUntil:p=>waits.push(p)},env);
accounts.fcm={send:async(sub,data)=>{pushes.push({device:sub.device_id,...data});return 'ok'}};
const rooms=new Map(),place=id=>{if(!rooms.has(id)){const clients=[],kept=new Map();rooms.set(id,{clients,room:new Room({getWebSockets:()=>clients,storage:{get:async k=>kept.get(k),put:async(k,v)=>{kept.set(k,v)}}},env)})}return rooms.get(id)};
env.ACCOUNTS={idFromName:x=>x,get:()=>({fetch:(url,opt)=>accounts.fetch(new Request(url,opt))})};
env.ROOM={idFromName:x=>x,get:id=>({fetch:(url,opt)=>place(id).room.fetch(new Request(url,opt))})};
const req=async(path,body,who)=>{const r=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:who?{Authorization:'Bearer '+who.token}:{},...(body===undefined?{}:{body:JSON.stringify(body)})}));return {...await r.json(),code:r.status}};
const settle=async()=>{await new Promise(r=>setTimeout(r));while(waits.length)await waits.shift()};
let n=0;
const login=async(name,platform='android',path='register')=>{const device=crypto.randomUUID(),x={name,device,...await req('/api/'+path,{username:name,password:'long-enough',deviceId:device,deviceName:'T',platform})};assert.equal(x.code,200);if(platform==='android')await req('/api/fcm/subscribe',{token:'device_token_number_'+(++n)},x);await req('/api/calls?groups=1',undefined,x);return {...x,id:x.user.id}};
const friends=async(x,y)=>{await req('/api/friends/request',{id:y.id},x);await req('/api/friends/respond',{id:x.id,action:'accept'},y)};
const a=await login('mateo','web'),b=await login('lucy'),c=await login('randy'),d=await login('issael','web'),watch=await login('watcher','wear');
for(const x of [b,c,d,watch])await friends(a,x);await friends(b,c);
const open=(key,at)=>{const {clients}=place(key);const s={key,readyState:1,messages:[],serializeAttachment(v){at=structuredClone(v)},deserializeAttachment(){return at},send(m){this.messages.push(JSON.parse(m))},close(code){this.readyState=3;this.code=code}};clients.push(s);return s};
const say=(s,m)=>place(s.key).room.webSocketMessage(s,JSON.stringify(m));
const last=s=>s.messages.at(-1),kinds=s=>s.messages.map(m=>m.type);
const drop=async s=>{s.readyState=3;await place(s.key).room.webSocketClose(s)};
const join=async(id,who,more={v:2,groups:true})=>{const s=open('account:'+id,{state:'new',ip:'x',lastSeen:now,roomId:id});await say(s,{type:'join',accountToken:who.token,deviceId:who.device,...more});return s};
const auth=who=>({token:who.token,deviceId:who.device});
const joinGroup=async(id,who,v=2)=>{const s=open('group:'+id,{state:'group-new',roomId:id,seen:now});await say(s,{type:'join',...auth(who),v});return s};
const media=s=>say(s,{type:'media',pair:s.deserializeAttachment().pair,camera:false});
const status=(id,who)=>req('/api/calls/status?id='+id,undefined,who);
const talk=async(x,y,mx,my)=>{now+=1000;const k=await req('/api/calls/create',{id:y.id},x);assert.equal(k.code,200,JSON.stringify(k));const s=await join(k.id,x,mx);assert.equal((await req('/api/calls/accept',{id:k.id},y)).code,200);const r=await join(k.id,y,my);await media(s);await media(r);return {id:k.id,s,r}};

// 1. The signaling connection drops while people talk: nobody is told that anyone left.
let k=await talk(a,b),pair=last(k.s).pair||k.s.deserializeAttachment().pair;
assert.deepEqual(k.s.messages.find(m=>m.type==='ready'),{type:'ready',offer:true,pair,direct:false,upgrade:true,peer:b.id});
await drop(k.r);assert.deepEqual(last(k.s),{type:'away',pair});
assert.equal(k.s.deserializeAttachment().pair,pair,'the other side keeps its media connection');
let back=await join(k.id,b,{v:2,groups:true,pair});
assert.deepEqual([last(back).type,last(back).pair,last(k.s).type,last(k.s).pair],['resumed',pair,'resumed',pair]);
await say(back,{type:'ice',pair,candidate:{candidate:'x'}});assert.equal(last(k.s).type,'ice','the same session carries on');
// A half-open socket is still there when the phone returns on another network.
const again=await join(k.id,b,{v:2,groups:true,pair});
assert.equal(last(back).code,'replaced');assert.equal(last(again).type,'resumed');assert.equal(kinds(k.s).includes('left'),false);
assert.equal(place('account:'+k.id).room.peers().length,2,'no ghost seat');
// Both drop, as when the server restarts.
await drop(k.s);await drop(again);
const s1=await join(k.id,a,{v:2,groups:true,pair});assert.equal(last(s1).type,'joined');
const s2=await join(k.id,b,{v:2,groups:true,pair});assert.equal(last(s1).type,'resumed');assert.equal(last(s2).pair,pair);
// Coming back without the old connection starts a new one.
await drop(s2);const fresh=await join(k.id,b);assert.equal(last(fresh).type,'ready');assert.notEqual(last(fresh).pair,pair);pair=last(fresh).pair;

// 2. New network paths inside the same connection; two requests at once make one restart.
await Promise.all([say(s1,{type:'restart',pair,ice:true}),say(fresh,{type:'restart',pair,ice:true})]);
assert.deepEqual([last(s1),last(fresh)],[{type:'restart',pair,offer:true},{type:'restart',pair,offer:false}]);
assert.equal(kinds(fresh).filter(x=>x==='restart').length,1);
now+=4000;await say(fresh,{type:'restart',pair,ice:true});assert.equal(last(fresh).offer,true,'later the other side may ask');
now+=5000;await say(fresh,{type:'restart',pair});assert.equal(last(fresh).type,'ready','a full rebuild is still possible');assert.notEqual(last(fresh).pair,pair);
now+=60000;await say(s1,{type:'leave'});assert.equal(last(fresh).code,'ended');assert.equal((await status(k.id,b)).active,false,'hanging up is never mistaken for a lost connection');

// 3. An older app in the call: exactly what it knew before.
k=await talk(a,b,undefined,{});
assert.equal(k.r.messages.find(m=>m.type==='ready').upgrade,false);
await drop(k.r);assert.equal(last(k.s).type,'left');
const oldBack=await join(k.id,b,{});assert.equal(last(oldBack).type,'ready');
await say(k.s,{type:'promote',ids:[c.id]});assert.match(last(k.s).error,/latest phone app/);
await say(k.s,{type:'leave'});

// 4. A watch stays one-to-one.
k=await talk(a,watch,undefined,{v:2});await say(k.s,{type:'promote',ids:[c.id]});assert.match(last(k.s).error,/Watches and TVs/);
assert.equal((await status(k.id,a)).state,'connected','a refusal changes nothing');
const sneaky=await req('/internal/group/promote',{room:k.id,userId:a.id,ids:[c.id]});assert.equal(sneaky.code,409);
await say(k.s,{type:'leave'});

// 5. A private call becomes a group.
k=await talk(a,b);pair=k.s.deserializeAttachment().pair;now+=30000;
for(const [ids,why] of [[[watch.id,c.id,d.id],/four/],[[b.id],/accepted contacts/],[[],/accepted contacts/],['x',/accepted contacts/]]){await say(k.s,{type:'promote',ids});assert.equal(last(k.s).type,'promoteError');assert.match(last(k.s).error,why)}
await say(k.r,{type:'promote',ids:[d.id]});assert.match(last(k.r).error,/accepted contacts/,'only your own contacts');
await settle();pushes.length=0;
await Promise.all([say(k.s,{type:'promote',ids:[c.id],video:false}),say(k.r,{type:'promote',ids:[c.id]})]);
assert.match(k.r.messages.find(m=>m.type==='promoteError'&&/being added/.test(m.error)).error,/already being added/);
const [pa,pb]=[last(k.s),last(k.r)];
assert.deepEqual([pa.type,pa.id,pa.pair,pa.self.id,pa.peer.id],['promoted',k.id,pair,a.id,b.id]);
assert.deepEqual([pb.type,pb.pair,pb.self.id,pb.peer.id,pb.by],['promoted',pair,b.id,a.id,a.id]);
assert.equal(kinds(k.r).includes('left'),false);
await settle();assert.deepEqual(pushes.map(p=>[p.type,p.device,p.group,p.id]),[['call',c.device,true,k.id]],'the new person rings; nobody else does');
let st=await status(k.id,a);assert.deepEqual([st.active,st.group,st.state,st.mine],[true,true,'connected',true]);
const late=await join(k.id,b,{v:2,groups:true,pair});assert.equal(last(late).code,'ended','the private room is closed for good');
assert.equal((await req('/api/calls/create',{id:b.id},c)).code,409,'they count as busy');
const ga=await joinGroup(k.id,a);assert.deepEqual(ga.messages[0].peers,[]);
assert.deepEqual(ga.messages[0].members.map(m=>[m.id,m.status,m.origin]).sort(),[[a.id,'joined',true],[b.id,'joined',true],[c.id,'invited',false]].sort());
const gb=await joinGroup(k.id,b);assert.deepEqual(gb.messages[0].peers.map(p=>[p.id,p.v]),[[a.id,2]]);assert.equal(last(ga).peer.id,b.id);
await say(gb,{type:'resume',to:a.id,session:pair});assert.deepEqual(last(ga),{type:'resume',from:b.id,session:pair});
await say(gb,{type:'offer',to:a.id,session:pair,sdp:{type:'offer',sdp:'s'}});assert.equal(last(ga).session,pair);
// The invitation is declined, then sent again and accepted.
assert.equal((await req('/api/calls/end',{id:k.id},c)).ok,true);await settle();
assert.equal(last(ga).members.find(m=>m.id===c.id).status,'declined');
assert.equal((await req('/api/groups/invite',{id:k.id,ids:[c.id,d.id]},a)).code,200,'a declined invitation does not use up a place');
await settle();assert.equal(last(gb).members.find(m=>m.id===c.id).status,'invited');
assert.equal((await req('/api/calls/accept',{id:k.id},c)).group,true);
const gc=await joinGroup(k.id,c,1);assert.deepEqual(gc.messages[0].peers.map(p=>p.id).sort(),[a.id,b.id].sort());
await say(gc,{type:'connected',...auth(c)});
// Nobody answers for the last one.
now+=60000;for(const [s,w] of [[ga,a],[gb,b],[gc,c]])await say(s,{type:'ping',...auth(w)});
now+=31000;await accounts.alarm();await settle();
assert.equal(last(ga).members.find(m=>m.id===d.id).status,'missed');

// 6. Losing the connection inside a group.
await drop(gb);assert.deepEqual([last(ga).type,last(gc).type],['away','left'],'a new app waits, an older one starts again');
const gb2=await joinGroup(k.id,b);assert.equal(last(ga).type,'peer');
const gb3=await joinGroup(k.id,b);assert.equal(last(gb2).code,'replaced');assert.equal(ga.messages.filter(m=>m.type==='left').length,0);
assert.equal(place('group:'+k.id).clients.filter(s=>s.readyState===1&&s.deserializeAttachment().userId===b.id).length,1,'no ghost participant');
await say(ga,{type:'restart',to:b.id,session:pair});assert.equal(last(gb3).type,'restart');
const before=gc.messages.length;await say(ga,{type:'restart',to:c.id,session:pair});assert.equal(gc.messages.length,before,'older apps never see messages they do not know');
await say(gb3,{type:'leave',...auth(b)});assert.equal(last(ga).type,'left','leaving is still leaving');
await say(gc,{type:'leave',...auth(c)});await say(ga,{type:'leave',...auth(a)});
const h=(await req('/api/history',undefined,a)).calls.find(x=>x.id===k.id);
assert.equal(h.group,true);assert.equal(h.status,'completed');assert.equal(h.duration,121,'one entry that counts from the start of the private call');
assert.equal((await req('/api/history',undefined,b)).calls.filter(x=>x.id===k.id).length,1);
assert.equal((await req('/api/history',undefined,d)).calls[0].status,'missed');
assert.equal((await req('/api/calls/create',{id:b.id},a)).code,200,'everyone is free again');

// 7. Hanging up at the very moment the call becomes a group.
const k7=(await req('/api/calls',undefined,b)).calls[0];await req('/api/calls/end',{id:k7.id},b);
k=await talk(a,b);await Promise.all([say(k.s,{type:'promote',ids:[c.id]}),say(k.r,{type:'leave'})]);await settle();
st=await status(k.id,b);assert.equal(st.active,false,'whoever hung up is out');assert.equal(accounts.groups.busy(b.id),false);

// 8. The owner of an invitation link loses the connection for a moment; the guest stays.
const links=[],shared=new Room({getWebSockets:()=>links},{ROOM_PASSWORD:'pw'});
const guestId=crypto.randomUUID(),ownerId=crypto.randomUUID();
const link=()=>{let at={state:'new',ip:'y',lastSeen:now};const s={readyState:1,messages:[],serializeAttachment(v){at=structuredClone(v)},deserializeAttachment(){return at},send(m){this.messages.push(JSON.parse(m))},close(){this.readyState=3}};links.push(s);return s};
const tell=(s,m)=>shared.webSocketMessage(s,JSON.stringify(m));
const owner=link();await tell(owner,{type:'join',v:2,password:'pw',deviceId:ownerId});await tell(owner,{type:'invite'});const invite=last(owner).token;
const guest=link();await tell(guest,{type:'join',v:2,invite,deviceId:guestId});pair=last(guest).pair;
owner.readyState=3;await shared.webSocketClose(owner);assert.equal(last(guest).type,'away');
const owner2=link();await tell(owner2,{type:'join',v:2,password:'pw',deviceId:ownerId,pair});assert.equal(last(owner2).type,'resumed');
guest.readyState=3;await shared.webSocketClose(guest);
const guest2=link();await tell(guest2,{type:'join',v:2,invite,deviceId:guestId,pair});assert.equal(last(guest2).type,'resumed','and the guest can come back with the same link');
console.log('Continuity: resume after drops, one restart at a time, older apps unchanged, private call to group with the same id, declined and missed invitations, one history entry, hang-up race and invitation links passed.');
