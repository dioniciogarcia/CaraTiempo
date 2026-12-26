import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {Fcm,validFcmToken} from '../fcm.js';
import {Accounts} from '../accounts.js';
const enc=new TextEncoder(),dec=new TextDecoder();
const key=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
const pk=Buffer.from(await crypto.subtle.exportKey('pkcs8',key.privateKey)).toString('base64');
const secret=JSON.stringify({project_id:'caratiempo-test',client_email:'test@example.invalid',private_key:'-----BEGIN PRIVATE KEY-----\n'+pk+'\n-----END PRIVATE KEY-----\n'});
let auth=0;let delivered=[];let invalid=false;let failure=null;let oauthFailure=null;let networkFailure=false;
globalThis.fetch=async(url,opt)=>{
 // Simulate the deployed Workers compatibility date: unsupported redirect
 // modes throw before the network request is made.
 assert.equal(opt.redirect,'manual');
 if(url==='https://oauth2.googleapis.com/token'){
  auth++;
  assert.equal(opt.headers['Content-Type'],'application/x-www-form-urlencoded');
  assert.equal(typeof opt.body,'string');
  if(oauthFailure==='network')throw new TypeError('simulated failure');
  if(oauthFailure)return new Response(null,{status:oauthFailure});
  const params=new URLSearchParams(opt.body);
  assert.equal(params.get('grant_type'),'urn:ietf:params:oauth:grant-type:jwt-bearer');
  const [h,p,s]=params.get('assertion').split('.');
  const claims=JSON.parse(dec.decode(Buffer.from(p,'base64url')));
  assert.equal(claims.scope,'https://www.googleapis.com/auth/firebase.messaging');
  assert.equal(await crypto.subtle.verify('RSASSA-PKCS1-v1_5',key.publicKey,Buffer.from(s,'base64url'),enc.encode(h+'.'+p)),true);
  return Response.json({access_token:'fake-access',expires_in:3600});
 }
 assert.equal(url,'https://fcm.googleapis.com/v1/projects/caratiempo-test/messages:send');
 assert.equal(opt.headers.Authorization,'Bearer fake-access');
 if(networkFailure)throw new TypeError('simulated failure');
 delivered.push(JSON.parse(opt.body).message);
 if(failure)return Response.json({error:{details:failure.details||[]}},{status:failure.status});
 return invalid?Response.json({error:{details:[{errorCode:'UNREGISTERED'}]}},{status:404}):Response.json({name:'test'});
};
const t='valid_fcm_token_test_only_1234567';
assert.equal(await new Fcm('not-json').send({token:t,hash:'binding'},{type:'test'}),'config');
assert.equal(validFcmToken(t),true);assert.equal(validFcmToken('https://bad.test/'),false);
const fcm=new Fcm(secret);
await Promise.all([fcm.send({token:t,hash:'binding'},{type:'call',video:true}),fcm.send({token:t,hash:'binding'},{type:'cancel'})]);
assert.equal(auth,1);assert.equal(delivered[0].data.video,'true');assert.equal(delivered[0].data.binding,'binding');assert.equal(delivered[0].android.priority,'HIGH');
for(const [failureMode,expected] of [[302,'oauth_redirect'],[503,'oauth_busy'],['network','oauth_network']]){
 oauthFailure=failureMode;assert.equal(await new Fcm(secret).send({token:t,hash:'binding'},{type:'test'}),expected);
}
oauthFailure=null;
for(const [status,expected] of [[302,'fcm_redirect'],[503,'fcm_busy']]){
 failure={status};assert.equal(await fcm.send({token:t,hash:'binding'},{type:'test'}),expected);
}
failure=null;networkFailure=true;
assert.equal(await fcm.send({token:t,hash:'binding'},{type:'test'}),'fcm_network');
networkFailure=false;
delivered=[];
const db=new DatabaseSync(':memory:');const waits=[];
const storage={sql:{exec(q,...args){const st=db.prepare(q),rows=st.columns().length?st.all(...args):(st.run(...args),[]);return{toArray:()=>rows}}},setAlarm:async()=>{}};
const accounts=new Accounts({storage,waitUntil:p=>waits.push(p)},{ACCOUNT_PEPPER:'test-only-pepper-0123456789-0123456789',FCM_SERVICE_ACCOUNT:secret});
const req=async(path,body,token)=>{const r=await accounts.fetch(new Request('https://test/api/'+path,{method:body===undefined?'GET':'POST',headers:token?{Authorization:'Bearer '+token}:{},...(body===undefined?{}:{body:JSON.stringify(body)})}));return {status:r.status,...await r.json()}};
const login=async(username,platform='android',deviceId=crypto.randomUUID(),path='register')=>({deviceId,...await req(path,{username,password:'testpassword',platform,deviceId})});
const settle=async()=>{while(waits.length)await waits.shift()};
const a=await login('alpha'),b=await login('bravo'),web=await login('charlie','web');
assert.equal((await req('fcm/subscribe',{token:t})).status,401);
assert.equal((await req('fcm/subscribe',{token:t},web.token)).status,400);
assert.equal((await req('fcm/subscribe',{token:t},b.token)).status,200);
assert.equal((await req('fcm/test',{},a.token)).status,409);
assert.equal((await req('fcm/test',{},web.token)).status,403);
assert.equal((await req('fcm/test',{},b.token)).accepted,true);
assert.equal(delivered.at(-1).data.type,'test');
failure={status:403,details:[{reason:'SERVICE_DISABLED'}]};
assert.match((await req('fcm/test',{},b.token)).error,/disabled/);
failure={status:403,details:[{errorCode:'SENDER_ID_MISMATCH'}]};
assert.match((await req('fcm/test',{},b.token)).error,/project mismatch/);
failure={status:403};
assert.match((await req('fcm/test',{},b.token)).error,/permission/);
failure=null;delivered=[];
await req('friends/request',{id:b.user.id},a.token);await req('friends/respond',{id:a.user.id,action:'accept'},b.token);
const call=()=>req('calls/create',{id:b.user.id,video:true},a.token);
let c=await call();await settle();
assert.equal(delivered.length,1);assert.equal(delivered[0].data.id,c.id);assert.equal(delivered[0].data.name,'alpha');
assert.equal(delivered[0].data.binding,Buffer.from(await crypto.subtle.digest('SHA-256',enc.encode(b.token))).toString('hex'));
assert.equal(delivered[0].android.ttl,'60s');
await req('calls/end',{id:c.id},b.token);await settle();assert.equal(delivered.at(-1).data.type,'cancel');assert.equal(delivered.at(-1).android.priority,'HIGH','a sleeping phone must stop ringing at once');
c=await call();await settle();await req('calls/end',{id:c.id},a.token);await settle();assert.equal(delivered.at(-1).data.type,'missed');
invalid=true;c=await call();await settle();assert.equal(db.prepare('SELECT COUNT(*) AS n FROM fcm_subs').get().n,0);invalid=false;
await req('fcm/subscribe',{token:t},b.token);await req('logout',{},b.token);assert.equal(db.prepare('SELECT COUNT(*) AS n FROM fcm_subs').get().n,0);
const b2=await login('bravo','android',b.deviceId,'login');await req('fcm/subscribe',{token:t},b2.token);
const b3=await login('bravo','android',crypto.randomUUID(),'login');await req('devices/revoke',{id:b2.deviceId},b3.token);assert.equal(db.prepare('SELECT COUNT(*) AS n FROM fcm_subs').get().n,0);
console.log('FCM HTTP v1 tests passed: signed OAuth, cache, authenticated Android registration, targeted call, cancellation, missed call, logout and revoked/invalid token cleanup.');
