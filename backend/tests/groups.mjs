import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {Accounts,Room} from '../worker.js';
const db=new DatabaseSync(':memory:');
const storage={sql:{exec(q,...args){const stmt=db.prepare(q),rows=stmt.columns().length?stmt.all(...args):(stmt.run(...args),[]);return {toArray:()=>rows}}}};
const env={ACCOUNT_PEPPER:'test-pepper-not-a-real-secret-0123456789',ROOM_PASSWORD:'legacy'};
const accounts=new Accounts({storage},env);
env.ACCOUNTS={idFromName:x=>x,get:()=>({fetch:(url,opt)=>accounts.fetch(new Request(url,opt))})};
async function req(path,body,user){
 const r=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:{'CF-Connecting-IP':'test',...(user?{Authorization:'Bearer '+user.token}:{})},...(body===undefined?{}:{body:JSON.stringify(body)})}));
 return {code:r.status,...await r.json()};
}
async function register(name,platform='android',displayName=''){
 const deviceId=crypto.randomUUID(),r=await req('/api/register',{username:name,password:'testPass123',deviceId,deviceName:'Test',platform,displayName});
 assert.equal(r.code,200);const u={...r,deviceId,id:r.user.id};
 await req('/api/calls?groups=1',undefined,u);return u;
}
const a=await register('dionicio','android','Dionicio García'),b=await register('lucy','web','Lucy Rodríguez'),c=await register('randy'),d=await register('issael'),e=await register('outsider','wear');
assert.equal((await req('/api/search?username=garcia',undefined,b)).users[0].id,a.id);
for(const p of [b,c,d]){await req('/api/friends/request',{id:p.id},a);await req('/api/friends/respond',{id:a.id,action:'accept'},p)}
assert.equal((await req('/api/groups/create',{ids:[b.id,e.id]},a)).code,403);
assert.equal((await req('/api/groups/create',{ids:[b.id,c.id,d.id,e.id]},a)).code,403);
const g=await req('/api/groups/create',{ids:[b.id,c.id],video:true},a);
assert.equal(g.code,200);assert.equal(g.group,true);
assert.equal((await req('/api/calls?groups=1',undefined,b)).calls[0].displayName,'Dionicio García');
assert.equal((await req('/api/calls/status?id='+g.id,undefined,b)).group,true);
assert.equal((await req('/api/calls/accept',{id:g.id},e)).code,403);
assert.equal((await req('/api/calls/create',{id:a.id},b)).code,409);
assert.equal((await req('/internal/authorize',{room:g.id,token:b.token,deviceId:b.deviceId})).code,403);
assert.equal((await req('/api/calls/accept',{id:g.id},b)).group,true);
assert.equal((await req('/api/calls/accept',{id:g.id},c)).group,true);
const bOther={...await req('/api/login',{username:'lucy',password:'testPass123',deviceId:crypto.randomUUID(),deviceName:'Other',platform:'android'})};
assert.equal((await req('/api/calls/accept',{id:g.id},bOther)).code,409);
assert.equal((await req('/api/calls/end',{id:g.id},bOther)).answered,true);
const sockets=[],room=new Room({getWebSockets:()=>sockets},env);
function socket(){let a={state:'group-new',roomId:g.id,seen:Date.now()};const s={readyState:1,events:[],serializeAttachment(x){a=structuredClone(x)},deserializeAttachment(){return a},send(x){this.events.push(JSON.parse(x))},close(){this.readyState=3}};sockets.push(s);return s}
const send=(s,m)=>room.webSocketMessage(s,JSON.stringify(m));
async function join(u){const s=socket();await send(s,{type:'join',token:u.token,deviceId:u.deviceId});return s}
const unauthorized=await join(e);assert.equal(unauthorized.events[0].code,'account');
const aa=await join(a),bb=await join(b),cc=await join(c);
assert.equal(cc.events[0].peers.length,2);
assert.equal(aa.events.filter(x=>x.type==='peer').length,2);
assert.equal((await req('/api/groups/invite',{id:g.id,ids:[d.id]},a)).code,200);
assert.equal((await req('/api/groups/invite',{id:g.id,ids:[e.id]},a)).code,403);
assert.equal((await req('/api/calls/accept',{id:g.id},d)).code,200);
const dd=await join(d);assert.equal(dd.events[0].peers.length,3);
await send(aa,{type:'offer',to:b.id,from:e.id,sdp:{type:'offer',sdp:'test'}});
assert.equal(bb.events.at(-1).from,a.id);assert.notEqual(cc.events.at(-1).type,'offer');
await send(bb,{type:'connected',token:b.token,deviceId:b.deviceId});
await send(aa,{type:'connected',token:a.token,deviceId:a.deviceId});
// A signed-in destination can prepare a transfer, but cannot steal someone else's seat.
const otherDevice=bOther.deviceId=accounts.row('SELECT device_id FROM sessions WHERE user_id=? AND device_id<>?',b.id,b.deviceId).device_id;
assert.equal((await req('/api/groups/continuation',undefined,bOther)).call.id,g.id);
assert.equal((await req('/api/groups/transfer',{id:g.id},e)).code,403);
assert.equal((await req('/api/groups/transfer',{id:g.id},bOther)).code,200);
assert.equal((await req('/api/calls/status?id='+g.id,undefined,b)).mine,true);
const moved=await join(bOther);
assert.equal(moved.events[0].type,'joined');
assert.equal(bb.events.at(-1).code,'transferred');
assert.equal((await req('/api/calls/end',{id:g.id},b)).answered,true);
assert.equal((await req('/api/calls/status?id='+g.id,undefined,bOther)).active,true);
assert.equal((await join(b)).events[0].code,'account');
await send(moved,{type:'leave',token:bOther.token,deviceId:otherDevice});

assert.equal(aa.events.at(-1).type,'left');
assert.equal((await req('/api/calls/status?id='+g.id,undefined,a)).active,true);
assert.equal((await req('/api/calls/status?id='+g.id,undefined,b)).active,false);
const history=(await req('/api/history',undefined,b)).calls[0];assert.equal(history.group,true);assert.equal(history.participants.length,4);assert.equal(history.status,'completed');
assert.equal((await req('/api/profile',{displayName:'Lucy García'},b)).code,200);
assert.equal((await req('/api/friends',undefined,a)).friends.find(x=>x.id===b.id).displayName,'Lucy García');
assert.equal((await req('/api/search?username=rodriguez',undefined,a)).users.length,0);
console.log('Groups: authenticated invitations, 4 seats, device claims, private routed signaling, individual leave, group history and synchronized names passed.');
