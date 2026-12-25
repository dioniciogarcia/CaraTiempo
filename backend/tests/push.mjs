import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {Accounts} from '../worker.js';
import {encrypt,b64,unb64,validSubscription,createKeys,authorization} from '../push.js';
const EC={name:'ECDH',namedCurve:'P-256'};
// The worked example published in RFC 8291, section 5.
const jwk=(pub,d)=>{const p=unb64(pub);return {kty:'EC',crv:'P-256',x:b64(p.slice(1,33)),y:b64(p.slice(33)),d,ext:true}};
const senderPublic='BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8',receiverPublic='BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4';
const pair={privateKey:await crypto.subtle.importKey('jwk',jwk(senderPublic,'yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw'),EC,false,['deriveBits']),publicKey:await crypto.subtle.importKey('raw',unb64(senderPublic),EC,true,[])};
assert.equal(b64(await encrypt('When I grow up, I want to be a watermelon',{p256dh:receiverPublic,auth:'BTBZMqHH6r4Tts7J_aSIgg'},{pair,salt:unb64('DGv6ra1nlYgDCS1FRnbzlw')})),
 'DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN');
// The signature must verify with the public key the browser was given.
const keys=await createKeys(),header=await authorization('https://web.push.apple.com/abc',keys,'https://example.test',1e12);
const [,head,claims,sign]=header.match(/^vapid t=([^.]+)\.([^.]+)\.([^,]+), k=/);
const verifier=await crypto.subtle.importKey('raw',unb64(keys.publicKey),{name:'ECDSA',namedCurve:'P-256'},false,['verify']);
assert.equal(await crypto.subtle.verify({name:'ECDSA',hash:'SHA-256'},verifier,unb64(sign),new TextEncoder().encode(head+'.'+claims)),true);
assert.deepEqual(JSON.parse(new TextDecoder().decode(unb64(claims))),{aud:'https://web.push.apple.com',exp:1e9+43200,sub:'https://example.test'});
// Our server must never be used to contact an address someone made up.
const good={endpoint:'https://web.push.apple.com/abc',p256dh:receiverPublic,auth:'BTBZMqHH6r4Tts7J_aSIgg'};
assert.equal(validSubscription(good),true);
for(const endpoint of ['https://fcm.googleapis.com/fcm/send/a','https://jmt17.google.com/fcm/send/a','https://updates.push.services.mozilla.com/wpush/v2/a','https://wns2-by3p.notify.windows.com/w/?token=a'])assert.equal(validSubscription({...good,endpoint}),true,endpoint);
for(const endpoint of ['http://web.push.apple.com/a','https://evil.test/a','https://fcm.googleapis.com.evil.test/a','https://push.apple.com.evil.test/','https://fcm.googleapis.com:8443/a','https://a@fcm.googleapis.com/','https://127.0.0.1/','https://jmt17.google.com.evil.test/','https://mail.google.com/a','nonsense',null])assert.equal(validSubscription({...good,endpoint}),false,String(endpoint));
assert.equal(validSubscription({...good,p256dh:'AAAA'}),false);assert.equal(validSubscription({...good,auth:'AAAA'}),false);

const db=new DatabaseSync(':memory:');let alarmAt=null,waits=[];
const storage={sql:{exec(q,...args){const st=db.prepare(q);const items=st.columns().length?st.all(...args):(st.run(...args),[]);return {toArray:()=>items}}},setAlarm:async t=>{alarmAt=t}};
let now=1_800_000_000_000;const realNow=Date.now;Date.now=()=>now;
let accounts=new Accounts({storage,waitUntil:p=>waits.push(p)},{ACCOUNT_PEPPER:'test-pepper-not-a-real-secret-0123456789'});
async function req(path,body,token){const r=await accounts.fetch(new Request('https://test'+path,{method:body===undefined?'GET':'POST',headers:token?{Authorization:'Bearer '+token}:{},...(body===undefined?{}:{body:JSON.stringify(body)})}));return {code:r.status,...await r.json()}}
// A pretend phone that can read its own notifications.
async function phone(name){
 const ecdh=await crypto.subtle.generateKey(EC,true,['deriveBits']),auth=crypto.getRandomValues(new Uint8Array(16)),raw=new Uint8Array(await crypto.subtle.exportKey('raw',ecdh.publicKey));
 const mac=async(secret,salt,info,n)=>new Uint8Array(await crypto.subtle.deriveBits({name:'HKDF',hash:'SHA-256',salt,info},await crypto.subtle.importKey('raw',secret,'HKDF',false,['deriveBits']),n*8));
 const text=s=>new TextEncoder().encode(s),cat=(...p)=>new Uint8Array(p.flatMap(x=>[...x]));
 return {sub:{endpoint:'https://web.push.apple.com/'+name,keys:{p256dh:b64(raw),auth:b64(auth)},lang:'es'},async read(body){
  const salt=body.slice(0,16),sender=body.slice(21,86);
  const shared=new Uint8Array(await crypto.subtle.deriveBits({name:'ECDH',public:await crypto.subtle.importKey('raw',sender,EC,false,[])},ecdh.privateKey,256));
  const secret=await mac(shared,auth,cat(text('WebPush: info\0'),raw,sender),32);
  const aes=await crypto.subtle.importKey('raw',await mac(secret,salt,text('Content-Encoding: aes128gcm\0'),16),'AES-GCM',false,['decrypt']);
  const plain=new Uint8Array(await crypto.subtle.decrypt({name:'AES-GCM',iv:await mac(secret,salt,text('Content-Encoding: nonce\0'),12)},aes,body.slice(86)));
  assert.equal(plain.at(-1),2);return JSON.parse(new TextDecoder().decode(plain.slice(0,-1)));
 }};
}
const phones={},inbox=[];let status=201;
globalThis.fetch=async(url,options)=>{const name=url.split('/').at(-1);assert.match(options.headers.Authorization,/^vapid t=/);inbox.push({name,ttl:options.headers.TTL,...await phones[name].read(options.body)});return new Response(null,{status})};
const settle=async()=>{while(waits.length)await waits.shift()};
const taken=async()=>{await settle();return inbox.splice(0)};
const ring=async()=>{assert.ok(alarmAt>now);now=alarmAt;alarmAt=null;await accounts.alarm();return taken()};
const login=async(name,device=crypto.randomUUID(),path='register')=>({device,...await req('/api/'+path,{username:name,password:'long-enough',deviceId:device,deviceName:'T',platform:'web'})});
const a=await login('mateo'),b=await login('lucy');
await req('/api/friends/request',{id:b.user.id},a.token);await req('/api/friends/respond',{id:a.user.id,action:'accept'},b.token);
const call=video=>req('/api/calls/create',{id:b.user.id,video},a.token);
assert.equal((await req('/api/push/key')).code,401);
const key=(await req('/api/push/key',undefined,b.token)).key;assert.equal(unb64(key).length,65);assert.equal((await req('/api/push/key',undefined,a.token)).key,key,'the key never changes');
assert.equal((await req('/api/push/test',{},b.token)).code,409);
assert.equal((await req('/api/push/subscribe',{endpoint:'https://evil.test/x',keys:{}},b.token)).code,400);
phones.lucy=await phone('lucy');assert.equal((await req('/api/push/subscribe',phones.lucy.sub,b.token)).code,200);

// Rings at once, repeats, then stays quiet; the caller hanging up becomes a missed call.
let c=await call(true);let got=await taken();assert.deepEqual(got,[{name:'lucy',type:'call',id:c.id,video:true,lang:'es',ttl:'20'}].map(x=>({...x,name:'mateo'})));
assert.equal((await ring()).length,1);assert.equal((await ring()).length,1);assert.equal((await ring()).length,1);
assert.ok(alarmAt-now>60000,'no endless ringing');
await req('/api/calls/end',{id:c.id},a.token);got=await taken();assert.equal(got.length,1);assert.equal(got[0].type,'missed');assert.equal(got[0].count,1);
assert.equal((await req('/api/missed',undefined,b.token)).missed[0].username,'mateo');assert.equal((await req('/api/missed',undefined,a.token)).missed.length,0);
// Declined: no missed call, no more ringing.
c=await call(false);await taken();await req('/api/calls/end',{id:c.id},b.token);assert.equal((await taken()).length,0);assert.equal((await req('/api/missed',undefined,b.token)).missed.length,1);
// Answered: silence, and hanging up later is not a missed call.
c=await call(false);await taken();assert.equal((await req('/internal/authorize',{room:c.id,token:b.token,deviceId:b.device})).code,200);
assert.equal(db.prepare('SELECT COUNT(*) AS n FROM push_jobs WHERE id=?').get(c.id).n,0);await req('/internal/finish',{room:c.id});assert.equal((await taken()).length,0);
// The caller closes the page: the call room reports it.
c=await call(false);await taken();await req('/internal/finish',{room:c.id});assert.equal((await taken())[0].type,'missed');await req('/internal/finish',{room:c.id});assert.equal((await taken()).length,0);
// Nobody ever ends it: it expires as a missed call.
now+=60000;c=await call(false);await taken();await ring();await ring();await ring();got=await ring();assert.equal(got[0].type,'missed');assert.equal((await req('/api/missed',undefined,b.token)).missed.length,3);
await req('/api/calls/end',{id:c.id},a.token);assert.equal((await taken()).length,0);
assert.equal((await req('/api/missed/clear',{},b.token)).code,200);assert.equal((await req('/api/missed',undefined,b.token)).missed.length,0);
// While Contacts is open on that device it rings by itself; once it is closed the next round reaches it.
now+=60000;await req('/api/calls',undefined,b.token);c=await call(false);assert.equal((await taken()).length,0);assert.equal((await ring()).length,1);await req('/api/calls/end',{id:c.id},b.token);
// The test arrives on the device that asked for it.
assert.equal((await req('/api/push/test',{},b.token)).code,200);assert.equal(alarmAt,now+5000);assert.equal((await ring())[0].type,'test');
// A browser that uninstalled the app is forgotten.
status=410;c=await call(false);await taken();assert.equal(db.prepare('SELECT COUNT(*) AS n FROM push_subs').get().n,0);status=201;await req('/api/calls/end',{id:c.id},a.token);
// Signing out, removing the device, or another person using the browser stops notifications.
const count=()=>db.prepare('SELECT COUNT(*) AS n FROM push_subs').get().n;
await req('/api/push/subscribe',phones.lucy.sub,b.token);assert.equal(count(),1);await req('/api/push/unsubscribe',{},b.token);assert.equal(count(),0);
await req('/api/push/subscribe',phones.lucy.sub,b.token);await req('/api/logout',{},b.token);assert.equal(count(),0);
let b2=await login('lucy',b.device,'login');await req('/api/push/subscribe',phones.lucy.sub,b2.token);await login('randy',b.device);assert.equal(count(),0);
const b3=await login('lucy',crypto.randomUUID(),'login');await req('/api/push/subscribe',phones.lucy.sub,b2.token);await req('/api/devices/revoke',{id:b.device},b3.token);assert.equal(count(),0);
// Staying signed in: use keeps a session alive, a month away ends it.
for(let i=0;i<5;i++){now+=20*86400000;assert.equal((await req('/api/me',undefined,b3.token)).code,200)}
now+=31*86400000;assert.equal((await req('/api/me',undefined,b3.token)).code,401);
Date.now=realNow;
console.log('Notification tests passed: RFC 8291 example, signature, allowed push services, ringing, missed, declined, answered, expiry, listening device, test, cleanup and session renewal.');
