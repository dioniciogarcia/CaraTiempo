import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import worker,{Accounts} from '../worker.js';
import {PHOTO_MAX} from '../accounts.js';
const db=new DatabaseSync(':memory:');
const storage={sql:{exec(q,...params){const s=db.prepare(q);const rows=s.columns().length?s.all(...params):(s.run(...params),[]);return {toArray:()=>rows}}}};
const accounts=new Accounts({storage},{ACCOUNT_PEPPER:'test-only-pepper-1234567890-1234567890'});
const env={ACCOUNTS:{idFromName:x=>x,get:()=>accounts}};
const send=(path,{body,raw,token}={})=>worker.fetch(new Request('https://test/api/'+path,{method:body||raw?'POST':'GET',headers:{...(token?{Authorization:'Bearer '+token}:{}),...(raw?{'Content-Length':String(raw.length)}:{})},...(raw?{body:raw}:body?{body:JSON.stringify(body)}:{})}),env);
const req=async(path,options)=>{const r=await send(path,options);return {code:r.status,...await r.json()}};
const picture=async(path,token)=>{const r=await send(path,{token});return r.ok?new Uint8Array(await r.arrayBuffer()):r.status};
const jpeg=(mark,size=2000)=>{const b=new Uint8Array(size).fill(mark);b.set([0xff,0xd8,0xff,0xe0]);return b};
const join=async username=>{const r=await req('register',{body:{username,password:'test-password',deviceId:crypto.randomUUID(),platform:'web'}});return {token:r.token,id:r.user.id}};
const ana=await join('ana'),ben=await join('ben'),cam=await join('cam');
const friends=async who=>(await req('friends',{token:who.token})).friends;

// Nobody without a session, and nobody who is not an accepted contact.
assert.equal((await req('photo',{raw:jpeg(1)})).code,401);
assert.equal((await req('photo?id='+ben.id,{raw:jpeg(1),token:ana.token})).code,403);
assert.equal((await req('me',{token:ana.token})).photo,'');
const own=await req('photo',{raw:jpeg(1),token:ana.token});
assert.equal(own.code,200);assert.equal((await req('me',{token:ana.token})).photo,own.photo);
assert.equal(await picture('photo?id='+ana.id,ben.token),404);
await req('friends/request',{body:{id:ben.id},token:ana.token});
// A request is not enough: the photo appears only after accepting.
assert.equal(await picture('photo?id='+ana.id,ben.token),404);
assert.equal((await friends(ben))[0].photo,undefined);
await req('friends/respond',{body:{id:ana.id,action:'accept'},token:ben.token});
let seen=(await friends(ben))[0];
assert.equal(seen.photo,own.photo);assert.equal(seen.photoMine,false);assert.equal(seen.last,null);
assert.deepEqual(await picture('photo?id='+ana.id,ben.token),jpeg(1));
assert.equal(await picture('photo?id='+ana.id,cam.token),404);

// The headers keep one person's pictures out of another session.
const answer=await send('photo?id='+ana.id,{token:ben.token});
assert.equal(answer.headers.get('Content-Type'),'image/jpeg');assert.match(answer.headers.get('Cache-Control'),/^private/);
assert.equal(answer.headers.get('Vary'),'Authorization');assert.equal(answer.headers.get('X-Content-Type-Options'),'nosniff');

// Ben's choice for Ana wins for Ben, and Ana never sees it.
const chosen=await req('photo?id='+ana.id,{raw:jpeg(2),token:ben.token});
seen=(await friends(ben))[0];
assert.equal(seen.photo,chosen.photo);assert.equal(seen.photoMine,true);assert.notEqual(chosen.photo,own.photo);
assert.deepEqual(await picture('photo?id='+ana.id,ben.token),jpeg(2));
assert.deepEqual(await picture('photo',ana.token),jpeg(1));
assert.equal((await req('me',{token:ana.token})).photo,own.photo);
// Removing the choice brings back Ana's own photo.
const back=await req('photo/remove',{body:{id:ana.id},token:ben.token});
assert.equal(back.photo,own.photo);assert.equal(back.photoMine,false);
assert.deepEqual(await picture('photo?id='+ana.id,ben.token),jpeg(1));

// Only reduced JPEG files, and only this address accepts more than 8 KB.
const png=jpeg(3);png.set([0x89,0x50,0x4e]);
assert.equal((await req('photo',{raw:png,token:ana.token})).code,400);
assert.equal((await req('photo',{raw:new TextEncoder().encode('<svg onload=alert(1)>'.repeat(20)),token:ana.token})).code,400);
assert.equal((await req('photo',{raw:jpeg(3,PHOTO_MAX),token:ana.token})).code,200);
assert.equal((await send('photo',{raw:jpeg(3,PHOTO_MAX+1),token:ana.token})).status,413);
// A false or missing Content-Length does not get past the limit.
const chunked=await accounts.fetch(new Request('https://test/api/photo',{method:'POST',headers:{Authorization:'Bearer '+ana.token},body:new Blob([jpeg(3,PHOTO_MAX+1)]).stream(),duplex:'half'}));
assert.equal(chunked.status,413);
assert.equal((await send('profile',{raw:jpeg(3,9000),token:ana.token})).status,413);

// Removing a contact removes the pictures they chose for each other, not their own.
await req('photo?id='+ana.id,{raw:jpeg(4),token:ben.token});await req('photo?id='+ben.id,{raw:jpeg(5),token:ana.token});
assert.equal(db.prepare('SELECT COUNT(*) AS n FROM photos').get().n,3);
await req('friends/respond',{body:{id:ben.id,action:'remove'},token:ana.token});
assert.deepEqual(db.prepare('SELECT owner,subject FROM photos').all().map(p=>[p.owner,p.subject]),[[ana.id,ana.id]]);
assert.equal(await picture('photo?id='+ana.id,ben.token),404);
assert.equal((await req('photo/remove',{body:{},token:ana.token})).photo,'');
assert.equal(db.prepare('SELECT COUNT(*) AS n FROM photos').get().n,0);

// Each contact carries its latest call, from the viewer's own history.
await req('friends/request',{body:{id:ben.id},token:ana.token});await req('friends/respond',{body:{id:ana.id,action:'accept'},token:ben.token});
const first=await req('calls/create',{body:{id:ben.id,video:false},token:ana.token});await req('calls/end',{body:{id:first.id},token:ana.token});
await new Promise(r=>setTimeout(r,5));
const second=await req('calls/create',{body:{id:ben.id,video:true},token:ana.token});await req('calls/end',{body:{id:second.id},token:ana.token});
let last=(await friends(ben))[0].last;
assert.equal(last.video,true);assert.equal(last.outgoing,false);assert.equal(last.status,'missed');assert.ok(last.created>0);
last=(await friends(ana))[0].last;assert.equal(last.outgoing,true);assert.equal(last.status,'cancelled');
await req('history/delete',{body:{id:second.id},token:ben.token});
assert.equal((await friends(ben))[0].last.video,false);
await req('history/clear',{body:{},token:ben.token});
assert.equal((await friends(ben))[0].last,null);assert.ok((await friends(ana))[0].last);
// A group call is stored under one member, but it is not that person's latest call.
await req('friends/request',{body:{id:cam.id},token:ana.token});await req('friends/respond',{body:{id:ana.id,action:'accept'},token:cam.token});
const alone=(await friends(ana)).find(p=>p.id===ben.id).last;
const group=await req('groups/create',{body:{ids:[ben.id,cam.id],video:true},token:ana.token});assert.equal(group.code,200);
await req('calls/end',{body:{id:group.id},token:ana.token});
const all=(await req('history',{token:ana.token})).calls;assert.equal(all[0].group,true);
for(const p of await friends(ana))assert.deepEqual(p.last,p.id===ben.id?alone:null);
for(const p of [ben,cam])assert.ok((await req('history?peer='+p.id,{token:ana.token})).calls.every(c=>!c.group&&c.userId===p.id));
console.log('Photo tests passed: access, own and chosen photos, size and type limits, clean-up, and last call per contact.');
