// Call lifecycle and Recents, with the real Accounts and Room objects talking to each other.
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {Accounts,Room} from '../worker.js';
import {RING_LIFE} from '../accounts.js';
let now=Date.now();Date.now=()=>now;
const db=new DatabaseSync(':memory:'),waits=[],pushes=[];let alarmAt=null;
const storage={sql:{exec(q,...args){const st=db.prepare(q),rows=st.columns().length?st.all(...args):(st.run(...args),[]);return {toArray:()=>rows}}},setAlarm:async t=>{alarmAt=t}};
// A database from before Recents existed, with a missed call in it.
const old='00000000-0000-4000-8000-000000000001',env={ACCOUNT_PEPPER:'test-only-pepper-0123456789-0123456789',FCM_SERVICE_ACCOUNT:'{}'};
db.exec('CREATE TABLE users (id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, salt TEXT NOT NULL, password_hash TEXT NOT NULL, created INTEGER NOT NULL)');
db.exec('CREATE TABLE missed (id TEXT PRIMARY KEY, callee TEXT NOT NULL, caller TEXT NOT NULL, video INTEGER NOT NULL, created INTEGER NOT NULL)');
db.exec(`INSERT INTO users VALUES('u-old','older','s','h',1),('u-two','other','s','h',1)`);
db.exec(`INSERT INTO missed VALUES('${old}','u-old','u-two',1,5)`);
let accounts=new Accounts({storage,waitUntil:p=>waits.push(p)},env);
assert.deepEqual({...db.prepare('SELECT user_id,call_id,status,outgoing FROM history').get()},{user_id:'u-old',call_id:old,status:'missed',outgoing:0},'earlier missed calls appear in Recents');
db.exec('DELETE FROM history');
const phone=()=>{accounts.fcm={send:async(sub,data)=>{pushes.push({device:sub.device_id,...data});return 'ok'}}};
accounts=new Accounts({storage,waitUntil:p=>waits.push(p)},env);phone();
assert.equal(db.prepare('SELECT COUNT(*) AS n FROM history').get().n,0,'starting again never copies them twice');
const rooms=new Map();
env.ACCOUNTS={idFromName:x=>x,get:()=>({fetch:(url,opt)=>accounts.fetch(new Request(url,opt))})};
env.ROOM={idFromName:x=>x,get:id=>{if(!rooms.has(id)){const clients=[],kept=new Map();rooms.set(id,{clients,room:new Room({getWebSockets:()=>clients,storage:{get:async k=>kept.get(k),put:async(k,v)=>{kept.set(k,v)}}},env)})}return {fetch:(url,opt)=>rooms.get(id).room.fetch(new Request(url,opt))}}};
const req=async(path,body,token)=>{const r=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:token?{Authorization:'Bearer '+token}:{},...(body===undefined?{}:{body:JSON.stringify(body)})}));return {...await r.json(),code:r.status}};
const settle=async()=>{while(waits.length)await waits.shift()};
const sent=async()=>{await settle();return pushes.splice(0)};
const ring=async()=>{now=alarmAt;alarmAt=null;await accounts.alarm();await settle()};
let n=0;
const login=async(name,platform='android',path='register')=>{const device=crypto.randomUUID();const x={name,device,...await req('/api/'+path,{username:name,password:'long-enough',deviceId:device,deviceName:'T',platform})};assert.equal(x.code,200);if(platform==='android')await req('/api/fcm/subscribe',{token:'device_token_number_'+(++n)},x.token);return x};
const friends=async(x,y)=>{await req('/api/friends/request',{id:y.user.id},x.token);await req('/api/friends/respond',{id:x.user.id,action:'accept'},y.token)};
const a=await login('mateo','web'),b=await login('lucy'),tablet=await login('lucy','android','login'),web=await login('lucy','web','login'),c=await login('randy');
await friends(a,b);await friends(c,b);await friends(a,c);
const socket=id=>{env.ROOM.get('account:'+id);const {clients}=rooms.get('account:'+id);let at={state:'new',ip:'x',lastSeen:now,roomId:id};const s={readyState:1,messages:[],serializeAttachment(v){at=structuredClone(v)},deserializeAttachment(){return at},send(m){this.messages.push(JSON.parse(m))},close(){this.readyState=3}};clients.push(s);return s};
const say=(id,s,m)=>rooms.get('account:'+id).room.webSocketMessage(s,JSON.stringify(m));
const join=async(id,who)=>{const s=socket(id);await say(id,s,{type:'join',accountToken:who.token,deviceId:who.device});return s};
const drop=async(id,s)=>{s.readyState=3;await rooms.get('account:'+id).room.webSocketClose(s)};
const media=(id,s)=>say(id,s,{type:'media',pair:s.deserializeAttachment().pair,camera:false});
const call=async(from,to,video=false)=>{now+=1000;const r=await req('/api/calls/create',{id:to.user.id,video},from.token);return r};
const list=async(who,query='')=>(await req('/api/history'+query,undefined,who.token)).calls;
const top=async who=>{const {status,outgoing,duration,video}=(await list(who))[0];return {status,outgoing,duration,video}};
const status=(id,who)=>req('/api/calls/status?id='+id,undefined,who.token);

// A complete video call: every device rings, one accepts, the clock starts when media connects.
let k=await call(a,b,true),s1=await join(k.id,a),got=await sent();
assert.deepEqual(got.map(p=>[p.type,p.device]).sort(),[['call',b.device],['call',tablet.device]].sort());
assert.equal((await status(k.id,b)).state,'ringing');assert.equal((await status(k.id,b)).username,'mateo');assert.equal((await status(k.id,b)).left,RING_LIFE);
assert.equal((await list(a)).length,0,'a ringing call is not history yet');
now+=20000;
assert.equal((await req('/api/calls/accept',{id:k.id},a.token)).code,404,'the caller cannot accept');
assert.equal((await req('/api/calls/accept',{id:k.id},c.token)).code,404,'nor can a stranger');
assert.equal((await req('/api/calls/accept',{id:k.id},b.token)).code,200);assert.equal((await req('/api/calls/accept',{id:k.id},b.token)).code,200,'pressing twice is harmless');
got=await sent();assert.deepEqual(got.map(p=>[p.type,p.device,p.reason]),[['cancel',tablet.device,'answered']],'the other phone stops ringing, the one in the call does not');
assert.equal((await req('/api/calls/accept',{id:k.id},tablet.token)).code,409);
assert.equal((await status(k.id,tablet)).mine,false);
let late=await join(k.id,tablet);assert.equal(late.messages.at(-1).code,'deviceBusy');
assert.equal((await req('/api/calls',undefined,web.token)).calls.length,0,'the website stops ringing too');
assert.equal((await req('/api/calls/end',{id:k.id},tablet.token)).answered,true);assert.equal((await status(k.id,b)).active,true,'declining late elsewhere does not hang up');
let s2=await join(k.id,b);assert.equal(s2.messages[0].type,'joined');
now+=2000;await media(k.id,s1);await media(k.id,s2);assert.equal((await status(k.id,a)).state,'connected');
now+=30000;
// Both lose the connection, come back and finish: still one entry each, and the clock never restarted.
await drop(k.id,s1);assert.equal((await list(a)).length,0);await drop(k.id,s2);assert.equal((await top(a)).duration,30);
now+=5000;s1=await join(k.id,a);s2=await join(k.id,b);assert.equal(s2.messages[0].type,'joined');await media(k.id,s1);
now+=25000;await say(k.id,s2,{type:'leave'});
assert.equal(s1.messages.at(-1).code,'ended');
assert.deepEqual(await top(a),{status:'completed',outgoing:true,duration:60,video:true});assert.deepEqual(await top(b),{status:'completed',outgoing:false,duration:60,video:true});
assert.equal((await list(a)).length,1);assert.equal((await list(b)).length,1);
await req('/api/calls/end',{id:k.id},a.token);await req('/api/calls/end',{id:k.id},b.token);assert.equal((await list(a)).length,1,'reporting the end twice adds nothing');
assert.equal((await req('/api/calls/accept',{id:k.id},b.token)).code,410);
await sent();

// One person's connection dies and the other waits a while before hanging up: only the talking counts.
k=await call(a,b);s1=await join(k.id,a);s2=await join(k.id,b);await media(k.id,s1);now+=12000;await drop(k.id,s1);now+=300000;await say(k.id,s2,{type:'leave'});assert.equal((await top(b)).duration,12);await sent();

// A second call right after the first one works.
k=await call(a,b);assert.equal(k.code,200);assert.equal((await sent()).filter(p=>p.type==='call').length,2);s1=await join(k.id,a);
// Declined: the caller is told, nobody gets a missed call.
await req('/api/calls/end',{id:k.id},b.token);assert.deepEqual(s1.messages.at(-1),{type:'error',code:'ended',reason:'declined'});
assert.deepEqual((await sent()).map(p=>p.type+p.reason),['canceldeclined','canceldeclined']);
assert.equal((await top(a)).status,'declined');assert.equal((await top(b)).status,'declined');assert.equal((await req('/api/calls',undefined,b.token)).missed,0);
// The caller gives up: cancelled for them, missed for the other person.
k=await call(a,b);s1=await join(k.id,a);await sent();now+=9000;await say(k.id,s1,{type:'leave'});
assert.equal((await top(a)).status,'cancelled');assert.equal((await top(b)).status,'missed');assert.deepEqual([...new Set((await sent()).map(p=>p.type))],['missed']);assert.equal((await req('/api/calls',undefined,b.token)).missed,1);
assert.equal((await status(k.id,b)).state,'ended');assert.equal((await status(k.id,b)).outcome,'missed');
// Nobody answers: it ends by itself and the waiting caller is released.
k=await call(a,b,true);s1=await join(k.id,a);await sent();await ring();
assert.equal(s1.messages.at(-1).reason,'missed');assert.equal((await top(a)).status,'missed');assert.equal((await top(b)).status,'missed');assert.equal((await status(k.id,a)).active,false);
assert.equal((await req('/api/calls/accept',{id:k.id},b.token)).code,410);await sent();
// Accepted but the phone never came: the caller is not left waiting for hours.
k=await call(a,b);s1=await join(k.id,a);await req('/api/calls/accept',{id:k.id},b.token);await ring();
assert.equal(s1.messages.at(-1).reason,'failed');assert.equal((await top(a)).status,'failed');assert.equal((await top(b)).status,'failed');await sent();
// An app that knows nothing about accepting (Wear, TV, older phones) just joins; that still counts, and still only once.
k=await call(a,b);s1=await join(k.id,a);await sent();s2=await join(k.id,b);assert.equal(s2.messages[0].type,'joined');
assert.deepEqual((await sent()).map(p=>[p.type,p.device]),[['cancel',tablet.device]]);late=await join(k.id,web);assert.equal(late.messages.at(-1).code,'deviceBusy');
await media(k.id,s2);now+=5000;
// Busy: a third person is told, without disturbing the call.
let other=await call(c,b);assert.equal(other.code,409);assert.equal(other.error,'Lucy is on another call.');assert.equal((await status(k.id,a)).active,true);
assert.equal((await top(c)).status,'busy');assert.equal((await top(b)).status,'missed');assert.deepEqual([...new Set((await sent()).map(p=>p.type))],['missed']);
// The caller's app crashed and they call again: the leftover is closed and the new call rings.
await drop(k.id,s1);other=await call(a,b);assert.equal(other.code,200);assert.equal(s2.messages.at(-1).code,'ended');assert.equal((await sent()).filter(p=>p.type==='call').length,2);
// Calling a third time before anyone answers never leaves two ringing.
k=await call(a,b);assert.equal((await req('/api/calls',undefined,b.token)).calls.length,1);await sent();
// Both people call each other at once: one call, no waiting.
s1=await join(k.id,a);other=await call(b,a);assert.equal(other.id,k.id);s2=await join(k.id,b);assert.equal(s2.messages.at(-1).type,'ready');
await say(k.id,s2,{type:'leave'});assert.equal((await top(a)).status,'failed');
// A seat whose phone vanished without closing does not make someone busy forever.
k=await call(a,b);s1=await join(k.id,a);s2=await join(k.id,b);now+=70000;other=await call(c,b);assert.equal(other.code,200);await req('/api/calls/end',{id:other.id},c.token);await req('/api/calls/end',{id:k.id},a.token);await sent();

// Same-account handoff: both caller and recipient, no extra invitation or history entry.
const aPhone=await login('mateo','android','login'),watch=await login('lucy','wear','login');
k=await call(a,b);s1=await join(k.id,a);s2=await join(k.id,b);await media(k.id,s1);
assert.equal((await req('/api/calls/continuation',undefined,aPhone.token)).call.id,k.id);
assert.equal((await req('/api/calls/transfer',{id:k.id},c.token)).code,409);
assert.equal((await req('/api/calls/transfer',{id:k.id},aPhone.token)).code,200);
assert.equal((await status(k.id,a)).mine,true);
const newCaller=await join(k.id,aPhone);assert.equal(newCaller.messages[0].type,'joined');
assert.equal(s1.messages.at(-1).code,'replaced');
assert.equal((await req('/api/calls/end',{id:k.id},a.token)).answered,true);
assert.equal((await status(k.id,b)).active,true);
assert.equal((await join(k.id,a)).messages.at(-1).code,'deviceBusy');
assert.equal((await req('/api/calls/transfer',{id:k.id},watch.token)).code,200);
const newCallee=await join(k.id,watch);assert.equal(newCallee.messages[0].type,'joined');
assert.equal(s2.messages.at(-1).code,'replaced');
assert.equal((await req('/api/calls/end',{id:k.id},b.token)).answered,true);
await media(k.id,newCaller);await say(k.id,newCallee,{type:'leave'});
assert.equal((await status(k.id,aPhone)).active,false);
assert.equal((await list(a)).filter(x=>x.id===k.id).length,1);
await sent();
// Recents: private, paged, filtered, and deleted for one person only.
assert.equal((await req('/api/history')).code,401);
const mine=await list(b),theirs=await list(a);
assert.ok(mine.every((x,i)=>!i||mine[i-1].created>=x.created));assert.equal(new Set(mine.map(x=>x.id)).size,mine.length);
assert.equal((await list(c)).some(x=>x.username==='mateo'),false,'other people’s calls stay out');
let page=await req('/api/history?limit=2',undefined,b.token),all=[...page.calls];
while(page.next){page=await req('/api/history?limit=2&before='+page.next,undefined,b.token);all.push(...page.calls)}
assert.deepEqual(all.map(x=>x.id),mine.map(x=>x.id));
assert.equal((await req('/api/history?before=1%20OR%201',undefined,b.token)).code,400);
const missed=await list(b,'?filter=missed');assert.ok(missed.length>=3);assert.ok(missed.every(x=>x.status==='missed'&&!x.outgoing));assert.equal((await list(a,'?filter=missed')).length,0,'an unanswered outgoing call is not a missed call');
const plan=db.prepare("EXPLAIN QUERY PLAN SELECT * FROM history h WHERE h.user_id=? AND h.outgoing=0 AND h.status='missed' ORDER BY h.created DESC,h.call_id DESC LIMIT 30").all('x').map(x=>x.detail).join();assert.match(plan,/history_missed/);assert.doesNotMatch(plan,/TEMP B-TREE/);
let rev=(await req('/api/calls',undefined,b.token)).history;
assert.equal((await req('/api/history/delete',{id:mine[0].id},b.token)).code,200);assert.equal((await list(b)).length,mine.length-1);assert.equal((await list(a)).length,theirs.length,'their copy is untouched');
assert.ok((await req('/api/calls',undefined,web.token)).history>rev,'the other devices notice');
await req('/api/history/delete',{id:theirs.at(-1).id},c.token);assert.equal((await list(a)).length,theirs.length,'nobody can delete another person’s entry');
assert.equal((await req('/api/history/delete',{ids:['x']},b.token)).code,400);
await req('/api/history/delete',{ids:mine.slice(1,3).map(x=>x.id)},b.token);assert.equal((await list(b)).length,mine.length-3);
assert.equal((await req('/api/history/clear',{},b.token)).code,200);assert.equal((await list(b)).length,0);assert.equal((await req('/api/missed',undefined,b.token)).missed.length,0);assert.equal((await list(a)).length,theirs.length);
// Deleting an entry of a call that is still open does not bring it back when it ends.
k=await call(a,b);s1=await join(k.id,a);s2=await join(k.id,b);await media(k.id,s1);now+=1000;await drop(k.id,s1);await drop(k.id,s2);assert.equal((await list(b)).length,1);await req('/api/history/clear',{},b.token);
s1=await join(k.id,a);await say(k.id,s1,{type:'leave'});assert.equal((await list(b)).length,0);assert.equal((await list(a)).length,theirs.length+1);
// The history outlives the call record and signing in on a new phone.
now+=3*86400000;await req('/api/me',undefined,a.token);k=await call(a,c);assert.equal(db.prepare('SELECT COUNT(*) AS n FROM calls').get().n,1);assert.equal(db.prepare('SELECT COUNT(*) AS n FROM call_state').get().n,1);
const again=await login('mateo','android','login');assert.equal((await list(again)).length,theirs.length+1);
assert.equal(db.prepare('SELECT COUNT(*) AS n FROM users').get().n,5);assert.equal((await req('/api/friends',undefined,a.token)).friends.length,2,'accounts and contacts are untouched');
console.log('Call tests passed: ringing, one device accepts, answered elsewhere, declined, cancelled, no answer, busy, crossed calls, reconnection, duration, old apps, Recents privacy, paging, filter, deletion and upgrade of an existing database.');


// Preset decline replies belong only to the ringing callee, and can be fetched by the caller after a missed socket message.
k=await call(a,b);assert.equal(k.code,200);s1=await join(k.id,a);
assert.equal((await req('/api/calls/end',{id:k.id,reply:'reply_work'},a.token)).code,409);
assert.equal((await req('/api/calls/end',{id:k.id,reply:'arbitrary text'},b.token)).code,400);
assert.equal((await status(k.id,a)).active,true);
assert.equal((await req('/api/calls/end',{id:k.id,reply:'reply_work'},b.token)).code,200);
assert.equal(s1.messages.at(-1).reason,'reply_work');
assert.equal((await status(k.id,a)).reply,'reply_work');
assert.equal((await status(k.id,b)).reply,'');
assert.equal((await status(k.id,c)).code,404);
assert.equal((await top(a)).status,'declined');
