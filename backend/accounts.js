// One SQLite Durable Object for a small account directory; media never touches it.
import {createKeys,sendPush,validSubscription} from './push.js';
import {Fcm,validFcmToken,fcmErrorMessage} from './fcm.js';
const DAY=86400000, CALL_LIFE=12*60*60*1000, RING_LIFE=10*60*1000;
// A ringing call is announced again a few times, because a notification only sounds once.
const RING_EVERY=10000, RING_TIMES=4, LISTENING=7000, SESSION_LIFE=30*DAY;
const PUSH_SUBJECT='https://private-voice-room.dioniciogarcia.workers.dev';
const encoder=new TextEncoder();
const hex=b=>Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,'0')).join('');
const random=()=>hex(crypto.getRandomValues(new Uint8Array(32)));
const digest=async value=>hex(await crypto.subtle.digest('SHA-256',encoder.encode(value)));
const uuid=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x);
const tokenOK=x=>typeof x==='string'&&/^[a-f0-9]{64}$/.test(x);
const username=x=>typeof x==='string'?x.trim().toLowerCase():'';
const nameOK=x=>/^[a-z0-9_]{3,24}$/.test(x);
const json=(value,status=200)=>new Response(JSON.stringify(value),{status,headers:{'Content-Type':'application/json','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'}});
const error=(message,status=400)=>json({error:message},status);
async function passwordHash(password,salt,pepper){
  // Workers WebCrypto caps PBKDF2 at 100k. A separate deployment secret
  // prevents offline guessing using only a leaked database. Never rotate it
  // without a credential migration. No passwords or raw sessions are saved.
  const hmac=await crypto.subtle.importKey('raw',encoder.encode(pepper),{name:'HMAC',hash:'SHA-256'},false,['sign']);
  const pre=await crypto.subtle.sign('HMAC',hmac,encoder.encode(password));
  const key=await crypto.subtle.importKey('raw',pre,'PBKDF2',false,['deriveBits']);
  return hex(await crypto.subtle.deriveBits({name:'PBKDF2',salt:encoder.encode(salt),iterations:100000,hash:'SHA-256'},key,256));
}
function equal(a,b){let d=a.length^b.length;for(let i=0;i<a.length;i++)d|=a.charCodeAt(i)^(b.charCodeAt(i)||0);return d===0}
export class Accounts {
  constructor(ctx,env){
    this.ctx=ctx;this.env=env;this.sql=ctx.storage.sql;this.fcm=env.FCM_SERVICE_ACCOUNT?new Fcm(env.FCM_SERVICE_ACCOUNT):null;
    for(const s of [
      'CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, salt TEXT NOT NULL, password_hash TEXT NOT NULL, created INTEGER NOT NULL)',
      'CREATE TABLE IF NOT EXISTS sessions (hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, device_id TEXT NOT NULL, device_name TEXT NOT NULL, platform TEXT NOT NULL, expires INTEGER NOT NULL, created INTEGER NOT NULL, UNIQUE(user_id,device_id))',
      'CREATE INDEX IF NOT EXISTS sessions_user ON sessions(user_id)',
      'CREATE TABLE IF NOT EXISTS friends (a TEXT NOT NULL,b TEXT NOT NULL, requester TEXT NOT NULL, status TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(a,b))',
      'CREATE TABLE IF NOT EXISTS calls (id TEXT PRIMARY KEY, caller TEXT NOT NULL, callee TEXT NOT NULL, video INTEGER NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0, accepted INTEGER NOT NULL DEFAULT 0)',
      'CREATE INDEX IF NOT EXISTS calls_callee ON calls(callee,created)',
      'CREATE INDEX IF NOT EXISTS calls_caller ON calls(caller,created)',
      'CREATE TABLE IF NOT EXISTS rates (key TEXT PRIMARY KEY, count INTEGER NOT NULL, until_ms INTEGER NOT NULL)',
      'CREATE TABLE IF NOT EXISTS push_subs (user_id TEXT NOT NULL, device_id TEXT NOT NULL, endpoint TEXT NOT NULL, p256dh TEXT NOT NULL, auth TEXT NOT NULL, lang TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(user_id,device_id))',
      'CREATE TABLE IF NOT EXISTS fcm_subs (user_id TEXT NOT NULL, device_id TEXT NOT NULL, token TEXT NOT NULL UNIQUE, created INTEGER NOT NULL, PRIMARY KEY(user_id,device_id))',
      'CREATE TABLE IF NOT EXISTS push_keys (id INTEGER PRIMARY KEY CHECK(id=1), public_key TEXT NOT NULL, private_key TEXT NOT NULL)',
      'CREATE TABLE IF NOT EXISTS push_jobs (id TEXT PRIMARY KEY, kind TEXT NOT NULL, user_id TEXT NOT NULL, device_id TEXT NOT NULL, due INTEGER NOT NULL, sent INTEGER NOT NULL)',
      'CREATE TABLE IF NOT EXISTS missed (id TEXT PRIMARY KEY, callee TEXT NOT NULL, caller TEXT NOT NULL, video INTEGER NOT NULL, created INTEGER NOT NULL)',
      'CREATE INDEX IF NOT EXISTS missed_callee ON missed(callee,created)'
    ])this.sql.exec(s);
    // Which devices are showing Contacts right now; they ring by themselves.
    this.listening=new Map();
  }
  row(q,...args){return this.sql.exec(q,...args).toArray()[0]}
  rows(q,...args){return this.sql.exec(q,...args).toArray()}
  run(q,...args){this.sql.exec(q,...args)}
  rate(key,limit,window){
    const now=Date.now();const old=this.row('SELECT * FROM rates WHERE key=?',key);
    if(old&&old.until_ms>now&&old.count>=limit)return false;
    this.run('INSERT INTO rates VALUES(?,?,?) ON CONFLICT(key) DO UPDATE SET count=excluded.count,until_ms=excluded.until_ms',key,old&&old.until_ms>now?old.count+1:1,old&&old.until_ms>now?old.until_ms:now+window);return true;
  }
  async auth(token){
    if(!tokenOK(token))return null;
    const h=await digest(token);
    return this.row('SELECT s.*,u.username FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.hash=? AND s.expires>?',h,Date.now())||null;
  }
  relationship(a,b){return this.row('SELECT * FROM friends WHERE a=? AND b=?',...[a,b].sort())}
  background(work){const done=work.catch(e=>console.error('Notification failed',e?.name));this.ctx.waitUntil?.(done);return done}
  async pushKeys(){
    const find=()=>this.row('SELECT public_key AS publicKey,private_key AS privateKey FROM push_keys WHERE id=1');
    let keys=find();
    if(!keys){const made=await createKeys();this.run('INSERT OR IGNORE INTO push_keys VALUES(1,?,?)',made.publicKey,made.privateKey);keys=find()}
    return keys;
  }
  subscribers(user,device=''){
    return this.rows('SELECT p.* FROM push_subs p JOIN sessions s ON s.user_id=p.user_id AND s.device_id=p.device_id WHERE p.user_id=? AND s.expires>? AND (?=\'\' OR p.device_id=?)',user,Date.now(),device,device);
  }
  async notify(subscribers,message,ttl){
    if(!subscribers.length)return;
    const keys=await this.pushKeys();
    await Promise.all(subscribers.map(async sub=>{
      const status=await sendPush(sub,{...message,lang:sub.lang},{keys,subject:PUSH_SUBJECT,ttl}).catch(()=>0);
      if(status===404||status===410)this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=? AND endpoint=?',sub.user_id,sub.device_id,sub.endpoint);
      else if(status<200||status>299)console.error('Push service answered',status);
    }));
  }
  fcmSubscribers(user,device=''){
    return this.rows("SELECT p.*,s.hash FROM fcm_subs p JOIN sessions s ON s.user_id=p.user_id AND s.device_id=p.device_id WHERE p.user_id=? AND s.expires>? AND s.platform='android' AND (?='' OR p.device_id=?)",user,Date.now(),device,device);
  }
  async notifyFcm(user,message,ttl=30,device=''){
    if(!this.fcm)return ['unconfigured'];
    return Promise.all(this.fcmSubscribers(user,device).map(async sub=>{
      const result=await this.fcm.send(sub,message,ttl).catch(()=> 'failed');
      if(result==='gone')this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=? AND token=?',sub.user_id,sub.device_id,sub.token);
      if(result!=='ok'&&result!=='gone')console.error('FCM delivery failed:',result);
      return result;
    }));
  }
  cancelFcm(call){if(call)this.background(this.notifyFcm(call.callee,{type:'cancel',id:call.id},30))}
  ringing(id){
    const now=Date.now();
    return this.row('SELECT c.*,u.username FROM calls c JOIN users u ON u.id=c.caller WHERE c.id=? AND c.ended=0 AND c.accepted=0 AND c.created>?',id,now-RING_LIFE);
  }
  async ring(call){
    const now=Date.now(),away=this.subscribers(call.callee).filter(s=>now-(this.listening.get(s.user_id+s.device_id)||0)>LISTENING);
    await this.notify(away,{type:'call',id:call.id,name:call.username,video:!!call.video},20);
  }
  // Called once a call is over without the other person ever joining it.
  miss(call){
    this.run('DELETE FROM push_jobs WHERE id=?',call.id);
    if(this.row('SELECT id FROM missed WHERE id=?',call.id))return;
    this.run('INSERT OR IGNORE INTO missed VALUES(?,?,?,?,?)',call.id,call.callee,call.caller,call.video,call.created);
    this.run('DELETE FROM missed WHERE callee=? AND id NOT IN (SELECT id FROM missed WHERE callee=? ORDER BY created DESC LIMIT 30)',call.callee,call.callee);
    const caller=this.row('SELECT username FROM users WHERE id=?',call.caller);
    const count=this.row('SELECT COUNT(*) AS n FROM missed WHERE callee=?',call.callee).n;
    if(caller){this.background(this.notify(this.subscribers(call.callee),{type:'missed',id:call.id,name:caller.username,video:!!call.video,count},DAY/1000));this.background(this.notifyFcm(call.callee,{type:'missed',id:call.id,name:caller.username,video:!!call.video},3600));}
  }
  async schedule(){
    if(!this.ctx.storage.setAlarm)return;
    const next=this.row('SELECT MIN(due) AS due FROM push_jobs')?.due;
    if(next)await this.ctx.storage.setAlarm(next);
  }
  async alarm(){
    const now=Date.now(),work=[];
    for(const job of this.rows('SELECT * FROM push_jobs WHERE due<=?',now)){
      if(job.kind==='test'){this.run('DELETE FROM push_jobs WHERE id=?',job.id);work.push(this.notify(this.subscribers(job.user_id,job.device_id),{type:'test',id:'test'},60),this.notifyFcm(job.user_id,{type:'test',id:'test'},60,job.device_id));continue}
      const call=this.ringing(job.id);
      if(!call){
        this.run('DELETE FROM push_jobs WHERE id=?',job.id);
        const old=this.row('SELECT * FROM calls WHERE id=? AND ended=0 AND accepted=0',job.id);if(old)this.miss(old);
        continue;
      }
      const sent=job.sent+1,again=sent<RING_TIMES&&this.subscribers(call.callee).length;
      this.run('UPDATE push_jobs SET sent=?,due=? WHERE id=?',sent,again?now+RING_EVERY:call.created+RING_LIFE+1000,job.id);
      if(sent<=RING_TIMES)work.push(this.ring(call));
    }
    await Promise.allSettled(work);await this.schedule();
  }
  async fetch(req){
    try{return await this.route(req)}catch(e){console.error('Account request failed',e?.name);return error('Account service unavailable',503)}
  }
  async route(req){
    const path=new URL(req.url).pathname, method=req.method, now=Date.now();
    if(method!=='GET'&&method!=='POST')return error('Method not allowed',405);
    if(!this.env.ACCOUNT_PEPPER||this.env.ACCOUNT_PEPPER.length<32)return error('Accounts are not configured',503);
    let body={};
    if(method==='POST'){
      if(!req.body)return error('Invalid request');
      const reader=req.body.getReader(),parts=[];let size=0;
      while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>8192){await reader.cancel();return error('Request too large',413)}parts.push(value)}
      const bytes=new Uint8Array(size);let offset=0;for(const part of parts){bytes.set(part,offset);offset+=part.byteLength}
      const raw=new TextDecoder().decode(bytes);
      try{body=JSON.parse(raw)}catch{return error('Invalid JSON')}
      if(!body||Array.isArray(body)||typeof body!=='object')return error('Invalid request');
    }
    if(path==='/internal/authorize'&&method==='POST'){
      const s=await this.auth(body.token);if(!s||!uuid(body.room)||s.device_id!==body.deviceId)return error('Unauthorized',401);
      const room=this.row('SELECT * FROM calls WHERE id=? AND ended=0 AND expires>?',body.room,now);
      if(!room||![room.caller,room.callee].includes(s.user_id)||(room.callee===s.user_id&&!room.accepted&&room.created<=now-RING_LIFE))return error('Call unavailable',403);
      if(room.callee===s.user_id){if(!room.accepted)this.cancelFcm(room);this.run('UPDATE calls SET accepted=1 WHERE id=?',room.id);this.run('DELETE FROM push_jobs WHERE id=?',room.id)}
      return json({userId:s.user_id,deviceId:s.device_id});
    }
    if(path==='/internal/finish'&&method==='POST'){
      if(uuid(body.room)){
        // Only someone inside the call can finish it, so if nobody accepted, the caller gave up.
        const call=this.row('SELECT * FROM calls WHERE id=? AND ended=0',body.room);
        this.run('UPDATE calls SET ended=1 WHERE id=?',body.room);
        if(call&&!call.accepted)this.miss(call);else this.run('DELETE FROM push_jobs WHERE id=?',body.room);
      }
      return json({ok:true});
    }
    // Internal endpoints are not exposed by the outer Worker.
    const ip=req.headers.get('CF-Connecting-IP')||'unknown';
    if(path==='/api/register'||path==='/api/login'){
      if(method!=='POST')return error('Method not allowed',405);
      const signup=path.endsWith('register'), name=username(body.username), password=body.password;
      const device=body.deviceId, deviceName=typeof body.deviceName==='string'?body.deviceName.trim().slice(0,60):'Unknown device';
      if(!nameOK(name)||typeof password!=='string'||password.length<8||password.length>128||!uuid(device))return error('Use a 3–24 character username (letters, numbers, underscore) and a 8–128 character password.');
      this.run('DELETE FROM rates WHERE until_ms<?',now);
      this.run('DELETE FROM sessions WHERE expires<?',now);
      if(!this.rate('ip:'+ip,30,600000)||!this.rate('name:'+name,12,600000)||(signup&&!this.rate('signup:'+ip,5,DAY)))return error('Too many attempts. Try again later.',429);
      let user=this.row('SELECT * FROM users WHERE username=?',name);
      if(signup){
        if(user)return error('Username unavailable',409);
        if(this.row('SELECT COUNT(*) AS n FROM users').n>=500)return error('Registration capacity reached',503);
        const salt=random(), hash=await passwordHash(password,salt,this.env.ACCOUNT_PEPPER);
        // The hash awaits; another signup could have won the username in the meantime.
        if(this.row('SELECT id FROM users WHERE username=?',name))return error('Username unavailable',409);
        if(this.row('SELECT COUNT(*) AS n FROM users').n>=500)return error('Registration capacity reached',503);
        user={id:crypto.randomUUID(),username:name};
        this.run('INSERT INTO users VALUES(?,?,?,?,?)',user.id,name,salt,hash,now);
      }else{
        const hash=await passwordHash(password,user?.salt||'dummy-salt',this.env.ACCOUNT_PEPPER);
        if(!user||!equal(hash,user.password_hash))return error('Incorrect username or password',401);
      }
      const token=random(), hash=await digest(token);
      if(this.row('SELECT COUNT(*) AS n FROM sessions WHERE user_id=? AND device_id<>?',user.id,device).n>=20)return error('Device limit reached. Remove an old device.',409);
      this.run('INSERT INTO sessions VALUES(?,?,?,?,?,?,?) ON CONFLICT(user_id,device_id) DO UPDATE SET hash=excluded.hash,device_name=excluded.device_name,platform=excluded.platform,expires=excluded.expires,created=excluded.created',hash,user.id,device,deviceName||'Unknown device', ['android','web','wear','tv','windows'].includes(body.platform)?body.platform:'other',now+SESSION_LIFE,now);
      // A browser that changes accounts must not keep getting the previous person's calls.
      this.run('DELETE FROM push_subs WHERE device_id=? AND user_id<>?',device,user.id);
      this.run('DELETE FROM fcm_subs WHERE device_id=?',device);
      return json({token,user:{id:user.id,username:user.username}});
    }
    const s=await this.auth(req.headers.get('Authorization')?.replace(/^Bearer /,''));
    if(!s)return error('Sign in again',401);
    const id=s.user_id;
    // Using the app keeps you signed in; only a month without opening it signs you out.
    if(s.expires<now+SESSION_LIFE-DAY)this.run('UPDATE sessions SET expires=? WHERE hash=?',now+SESSION_LIFE,s.hash);
    if(!this.rate('user:'+id,180,60000))return error('Too many requests',429);
    if(path==='/api/me'&&method==='GET')return json({id,username:s.username});
    if(path==='/api/logout'&&method==='POST'){this.run('DELETE FROM sessions WHERE hash=?',s.hash);this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=?',id,s.device_id);this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=?',id,s.device_id);this.listening.delete(id+s.device_id);return json({ok:true})}
    if(path==='/api/devices'&&method==='GET')return json({devices:this.rows('SELECT device_id AS id,device_name AS name,platform,created FROM sessions WHERE user_id=? AND expires>? ORDER BY created DESC',id,now),current:s.device_id});
    if(path==='/api/devices/revoke'&&method==='POST'&&uuid(body.id)){this.run('DELETE FROM sessions WHERE user_id=? AND device_id=?',id,body.id);this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=?',id,body.id);this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=?',id,body.id);return json({ok:true})}
    if(path==='/api/search'&&method==='GET'){
      const name=username(new URL(req.url).searchParams.get('username'));if(!nameOK(name))return json({users:[]});
      return json({users:this.rows('SELECT id,username FROM users WHERE username=? AND id<>?',name,id).map(u=>{const f=this.relationship(id,u.id);return {...u,status:f?.status||'none',outgoing:f?.requester===id}})});
    }
    if(path==='/api/friends'&&method==='GET'){
      return json({friends:this.rows('SELECT u.id,u.username,f.status,f.requester FROM friends f JOIN users u ON u.id=CASE WHEN f.a=? THEN f.b ELSE f.a END WHERE f.a=? OR f.b=? ORDER BY u.username',id,id,id).map(u=>({id:u.id,username:u.username,status:u.status,outgoing:u.requester===id}))});
    }
    if(path==='/api/friends/request'&&method==='POST'){
      const other=body.id;if(!uuid(other)||other===id||!this.row('SELECT id FROM users WHERE id=?',other))return error('User not found',404);
      if(this.relationship(id,other))return error('Request or contact already exists',409);
      if(this.row('SELECT COUNT(*) AS n FROM friends WHERE a=? OR b=?',id,id).n>=100)return error('Contact limit reached',409);
      if(!this.rate('friend:'+id,15,DAY))return error('Request limit reached',429);
      this.run('INSERT INTO friends VALUES(?,?,?,?,?)',...[id,other].sort(),id,'pending',now);return json({ok:true});
    }
    if(path==='/api/friends/respond'&&method==='POST'){
      const other=body.id;if(!uuid(other))return error('Invalid contact');
      const f=this.relationship(id,other);if(!f)return error('Request not found',404);
      if(body.action==='accept'&&f.status==='pending'&&f.requester!==id)this.run("UPDATE friends SET status='accepted' WHERE a=? AND b=?",f.a,f.b);
      else if(body.action==='remove')this.run('DELETE FROM friends WHERE a=? AND b=?',f.a,f.b);
      else return error('Action unavailable',403);
      return json({ok:true});
    }
    if(path==='/api/fcm/subscribe'&&method==='POST'){
      if(s.platform!=='android'||!validFcmToken(body.token))return error('Invalid Android notification token');
      if(!this.fcm)return error('Android notifications are not configured',503);
      this.run('DELETE FROM fcm_subs WHERE token=?',body.token);
      this.run('INSERT OR REPLACE INTO fcm_subs VALUES(?,?,?,?)',id,s.device_id,body.token,now);
      return json({ok:true});
    }
    if(path==='/api/fcm/unsubscribe'&&method==='POST'){
      this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=?',id,s.device_id);return json({ok:true});
    }
    if(path==='/api/push/key'&&method==='GET')return json({key:(await this.pushKeys()).publicKey});
    if(path==='/api/push/subscribe'&&method==='POST'){
      const sub={endpoint:body.endpoint,p256dh:body.keys?.p256dh,auth:body.keys?.auth};
      if(!validSubscription(sub))return error('This browser cannot receive notifications');
      this.run('DELETE FROM push_subs WHERE endpoint=?',sub.endpoint);
      this.run('INSERT OR REPLACE INTO push_subs VALUES(?,?,?,?,?,?,?)',id,s.device_id,sub.endpoint,sub.p256dh,sub.auth,body.lang==='es'?'es':'en',now);
      return json({ok:true});
    }
    if(path==='/api/push/unsubscribe'&&method==='POST'){this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=?',id,s.device_id);return json({ok:true})}
    if((path==='/api/push/test'||path==='/api/fcm/test')&&method==='POST'){
      if(s.platform==='android'){
        if(!this.fcm)return error(fcmErrorMessage('unconfigured'),503);
        if(!this.fcmSubscribers(id,s.device_id).length)return error('This device is not registered for notifications. Reopen CaraTiempo.',409);
        if(!this.rate('test:'+id,10,600000))return error('Too many attempts. Try again later.',429);
        const results=await this.notifyFcm(id,{type:'test',id:'test'},60,s.device_id);
        if(results.includes('ok'))return json({ok:true,accepted:true});
        return error(fcmErrorMessage(results[0]),results[0]==='gone'?409:502);
      }
      if(path==='/api/fcm/test')return error('Android device required',403);
      if(!this.subscribers(id,s.device_id).length&&!this.fcmSubscribers(id,s.device_id).length)return error('Turn on notifications first',409);
      if(!this.rate('test:'+id,10,600000))return error('Too many attempts. Try again later.',429);
      // Five seconds is enough to lock the phone and see it arrive.
      this.run('INSERT OR REPLACE INTO push_jobs VALUES(?,?,?,?,?,?)','test:'+s.device_id,'test',id,s.device_id,now+5000,0);await this.schedule();
      return json({ok:true});
    }
    if(path==='/api/missed'&&method==='GET')return json({missed:this.rows('SELECT m.id,m.video,m.created,u.username,u.id AS userId FROM missed m JOIN users u ON u.id=m.caller WHERE m.callee=? ORDER BY m.created DESC LIMIT 30',id)});
    if(path==='/api/missed/clear'&&method==='POST'){this.run('DELETE FROM missed WHERE callee=?',id);return json({ok:true})}
    if(path==='/api/calls'&&method==='GET'){
      if(this.listening.size>2000)this.listening.clear();
      this.listening.set(id+s.device_id,now);
      return json({calls:this.rows('SELECT c.id,c.video,c.created,u.username FROM calls c JOIN users u ON c.caller=u.id WHERE c.callee=? AND c.ended=0 AND c.accepted=0 AND c.created>? AND c.expires>? ORDER BY c.created DESC LIMIT 20',id,now-RING_LIFE,now)});
    }
    if(path==='/api/calls/status'&&method==='GET'){
      const callId=new URL(req.url).searchParams.get('id');
      if(!uuid(callId))return error('Invalid call');
      const room=this.row('SELECT * FROM calls WHERE id=?',callId);
      if(!room||![room.caller,room.callee].includes(id))return error('Call unavailable',404);
      return json({active:!room.ended&&room.expires>now&&(room.accepted===1||room.created>now-RING_LIFE)});
    }
    if(path==='/api/calls/create'&&method==='POST'){
      const other=body.id;if(!uuid(other)||this.relationship(id,other)?.status!=='accepted')return error('Only accepted contacts can be called',403);
      if(!this.rate('calls:'+id,30,3600000))return error('Call limit reached',429);
      this.run('DELETE FROM calls WHERE expires<?',now-DAY);
      const room=crypto.randomUUID();
      this.run('INSERT INTO calls(id,caller,callee,video,created,expires) VALUES(?,?,?,?,?,?)',room,id,other,body.video===true?1:0,now,now+CALL_LIFE);
      const away=this.subscribers(other).length;
      this.run('INSERT INTO push_jobs VALUES(?,?,?,?,?,?)',room,'ring',other,'',away?now+RING_EVERY:now+RING_LIFE+1000,away?1:RING_TIMES);
      await this.schedule();
      if(away)this.background(this.ring(this.ringing(room)));
      this.background(this.notifyFcm(other,{type:'call',id:room,name:s.username,video:body.video===true},30));
      return json({id:room});
    }
    if(path==='/api/calls/end'&&method==='POST'){
      if(!uuid(body.id))return error('Invalid call');
      const room=this.row('SELECT * FROM calls WHERE id=?',body.id);
      if(!room||![room.caller,room.callee].includes(id))return error('Call unavailable',404);
      this.run('UPDATE calls SET ended=1 WHERE id=?',room.id);
      if(!room.ended&&!room.accepted&&id===room.caller)this.miss(room);else {this.run('DELETE FROM push_jobs WHERE id=?',room.id);if(!room.ended)this.cancelFcm(room)}
      if(this.env.ROOM)await this.env.ROOM.get(this.env.ROOM.idFromName('account:'+room.id)).fetch('https://internal/internal/finish',{method:'POST'});
      return json({ok:true});
    }
    return error('Not found',404);
  }
}
