import {Groups} from './groups.js';
// One SQLite Durable Object for a small account directory; media never touches it.
import {createKeys,sendPush,validSubscription} from './push.js';
import {Fcm,validFcmToken,fcmErrorMessage} from './fcm.js';
const DAY=86400000, CALL_LIFE=12*60*60*1000;
// How long a call rings before it counts as missed, and how long an accepted call may take to join.
export const RING_LIFE=90*1000;
const JOIN_LIFE=60*1000, IDLE_LIFE=120*1000, HISTORY_KEEP=2000, HISTORY_PAGE=30;
// A ringing call is announced again a few times, because a notification only sounds once.
const RING_EVERY=10000, RING_TIMES=4, LISTENING=7000, SESSION_LIFE=30*DAY;
// Photos arrive already reduced by the app or the website; this is only the ceiling.
export const PHOTO_MAX=400*1024;
const PUSH_SUBJECT='https://private-voice-room.dioniciogarcia.workers.dev';
const encoder=new TextEncoder();
const hex=b=>Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,'0')).join('');
const random=()=>hex(crypto.getRandomValues(new Uint8Array(32)));
const digest=async value=>hex(await crypto.subtle.digest('SHA-256',encoder.encode(value)));
const uuid=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x);
const tokenOK=x=>typeof x==='string'&&/^[a-f0-9]{64}$/.test(x);
const username=x=>typeof x==='string'?x.trim().toLowerCase():'';
const passwordOK=x=>typeof x==='string'&&x.length>=8&&x.length<=128;
const cleanName=x=>typeof x==='string'?x.trim().normalize('NFC'):null;
const validDisplay=x=>x!==null&&x.length<=48&&!/[\p{Cc}\p{Cf}]/u.test(x);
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
// Reads at most `limit` bytes; null means the request was larger.
async function readBody(req,limit){
  const reader=req.body.getReader(),parts=[];let size=0;
  while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>limit){await reader.cancel();return null}parts.push(value)}
  const bytes=new Uint8Array(size);let offset=0;for(const part of parts){bytes.set(part,offset);offset+=part.byteLength}
  return bytes;
}
const bearer=req=>req.headers.get('Authorization')?.replace(/^Bearer /,'');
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
      'CREATE INDEX IF NOT EXISTS missed_callee ON missed(callee,created)',
      // Which device took the call, when media first connected, and when the conversation was interrupted.
      "CREATE TABLE IF NOT EXISTS call_state (id TEXT PRIMARY KEY, device TEXT NOT NULL DEFAULT '', connected INTEGER NOT NULL DEFAULT 0, idle INTEGER NOT NULL DEFAULT 0, logged INTEGER NOT NULL DEFAULT 0)",
      'CREATE TABLE IF NOT EXISTS call_devices (room TEXT NOT NULL,user_id TEXT NOT NULL,device TEXT NOT NULL,PRIMARY KEY(room,user_id))',
      'CREATE TABLE IF NOT EXISTS call_handoffs (room TEXT NOT NULL,user_id TEXT NOT NULL,device TEXT NOT NULL,expires INTEGER NOT NULL,PRIMARY KEY(room,user_id))',
      'CREATE TABLE IF NOT EXISTS call_replies (call_id TEXT PRIMARY KEY, code TEXT NOT NULL)',
      'CREATE TABLE IF NOT EXISTS recovery_codes (user_id TEXT PRIMARY KEY, hash TEXT NOT NULL)',
      'CREATE TABLE IF NOT EXISTS account_profiles (user_id TEXT PRIMARY KEY, display_name TEXT NOT NULL)',
      'CREATE TABLE IF NOT EXISTS history_rev (user_id TEXT PRIMARY KEY, rev INTEGER NOT NULL)',
      // owner chose this picture of subject. Your own photo has the same id twice and your contacts see it;
      // a photo you choose for a contact is only for you.
      'CREATE TABLE IF NOT EXISTS photos (owner TEXT NOT NULL, subject TEXT NOT NULL, version TEXT NOT NULL, data BLOB NOT NULL, PRIMARY KEY(owner,subject))'
    ])this.sql.exec(s);
    this.historyTables();this.groups=new Groups(this);
    // Which devices are showing Contacts right now; they ring by themselves.
    this.listening=new Map();
  }
  // Recents: one row per person per call, so deleting yours never touches the other person's.
  historyTables(){
    const fresh=!this.row("SELECT name FROM sqlite_master WHERE type='table' AND name='history'");
    this.run('CREATE TABLE IF NOT EXISTS history (user_id TEXT NOT NULL, call_id TEXT NOT NULL, peer_id TEXT NOT NULL, outgoing INTEGER NOT NULL, video INTEGER NOT NULL, status TEXT NOT NULL, created INTEGER NOT NULL, connected INTEGER NOT NULL DEFAULT 0, ended INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(user_id,call_id))');
    this.run('CREATE INDEX IF NOT EXISTS history_recent ON history(user_id,created DESC,call_id DESC)');
    this.run('CREATE INDEX IF NOT EXISTS history_peer ON history(user_id,peer_id,created DESC,call_id DESC)');
    this.run("CREATE INDEX IF NOT EXISTS history_missed ON history(user_id,created DESC,call_id DESC) WHERE outgoing=0 AND status='missed'");
    // Missed calls were already kept before Recents existed; start with those.
    if(fresh)this.run("INSERT OR IGNORE INTO history(user_id,call_id,peer_id,outgoing,video,status,created) SELECT callee,id,caller,0,video,'missed',created FROM missed");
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
  profile(id){return this.row('SELECT display_name FROM account_profiles WHERE user_id=?',id)?.display_name||''}
  // The photo `viewer` sees for `subject`: the one they chose, otherwise the person's own.
  photo(viewer,subject,fields='owner,version'){
    return this.row('SELECT '+fields+' FROM photos WHERE owner=? AND subject=?',viewer,subject)||this.row('SELECT '+fields+' FROM photos WHERE owner=? AND subject=?',subject,subject)||null;
  }
  photoOf(viewer,subject){const p=this.photo(viewer,subject);return {photo:p?.version||'',photoMine:p?.owner===viewer}}
  // A JPEG of yourself, or of an accepted contact. Nothing is read until the session is checked.
  async savePhoto(req){
    const s=await this.auth(bearer(req));if(!s)return error('Sign in again',401);
    const id=s.user_id,subject=new URL(req.url).searchParams.get('id')||id;
    if(!uuid(subject)||(subject!==id&&this.relationship(id,subject)?.status!=='accepted'))return error('Only you and your contacts can have a photo',403);
    if(!this.rate('photo:'+id,60,3600000))return error('Too many attempts. Try again later.',429);
    const bytes=req.body&&await readBody(req,PHOTO_MAX);
    if(bytes===null)return error('That photo is too large',413);
    if(!bytes||bytes.length<100||bytes[0]!==0xff||bytes[1]!==0xd8||bytes[2]!==0xff)return error('Choose a JPEG photo');
    // The contact may have been removed while the photo was arriving.
    if(subject!==id&&this.relationship(id,subject)?.status!=='accepted')return error('Only you and your contacts can have a photo',403);
    const version=random().slice(0,16);
    this.run('INSERT OR REPLACE INTO photos VALUES(?,?,?,?)',id,subject,version,bytes);
    return json({ok:true,photo:version});
  }
  // Group calls are stored under one of the members, so they are not a call with that person.
  lastCall(user,peer){
    const h=this.row('SELECT video,outgoing,status,created FROM history WHERE user_id=? AND peer_id=? AND call_id NOT IN (SELECT id FROM group_calls) ORDER BY created DESC,call_id DESC LIMIT 1',user,peer);
    return h?{video:!!h.video,outgoing:!!h.outgoing,status:h.status,created:h.created}:null;
  }
  revokeOthers(id,keep=''){
    for(const table of ['sessions','push_subs','fcm_subs'])this.run('DELETE FROM '+table+' WHERE user_id=? AND device_id<>?',id,keep);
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
  async notifyFcm(user,message,ttl=30,device='',except=''){
    if(!this.fcm)return ['unconfigured'];
    return Promise.all(this.fcmSubscribers(user,device).filter(sub=>!except||sub.device_id!==except).map(async sub=>{
      const result=await this.fcm.send(sub,message,ttl).catch(()=> 'failed');
      if(result==='gone')this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=? AND token=?',sub.user_id,sub.device_id,sub.token);
      if(result!=='ok'&&result!=='gone')console.error('FCM delivery failed:',result);
      return result;
    }));
  }
  // Stops the ringing on the called person's phones, except the one that answered.
  cancelFcm(call,reason='ended',except=''){if(call)this.background(this.notifyFcm(call.callee,{type:'cancel',id:call.id,reason},120,'',except))}
  state(id){return this.row('SELECT * FROM call_state WHERE id=?',id)||{id,device:'',connected:0,idle:0,logged:0}}
  setState(id,field,value){this.run('INSERT OR IGNORE INTO call_state(id) VALUES(?)',id);this.run(`UPDATE call_state SET ${field}=? WHERE id=?`,value,id)}
  bump(...users){for(const user of users)this.run('INSERT INTO history_rev VALUES(?,1) ON CONFLICT(user_id) DO UPDATE SET rev=rev+1',user)}
  // Writes the result once for each person. A call that reconnects and ends again only updates its own two rows.
  record(call,mine,theirs,ended){
    const st=this.state(call.id);
    for(const [user,peer,outgoing,status] of [[call.caller,call.callee,1,mine],[call.callee,call.caller,0,theirs]]){
      if(st.logged)this.run('UPDATE history SET status=?,connected=?,ended=? WHERE user_id=? AND call_id=?',status,st.connected,ended,user,call.id);
      else{
        this.run('INSERT OR IGNORE INTO history VALUES(?,?,?,?,?,?,?,?,?)',user,call.id,peer,outgoing,call.video,status,call.created,st.connected,ended);
        this.run('DELETE FROM history WHERE user_id=? AND created<(SELECT created FROM history WHERE user_id=? ORDER BY created DESC,call_id DESC LIMIT 1 OFFSET ?)',user,user,HISTORY_KEEP);
      }
    }
    this.setState(call.id,'logged',1);this.bump(call.caller,call.callee);
  }
  // The only place a call ends. `why` is used when nobody accepted: cancelled, missed, declined or busy.
  finish(call,why,quiet=false){
    if(!call||call.ended)return false;
    const st=this.state(call.id),now=Date.now();
    this.run('UPDATE calls SET ended=1 WHERE id=?',call.id);this.run('DELETE FROM call_devices WHERE room=?',call.id);this.run('DELETE FROM call_handoffs WHERE room=?',call.id);this.run('DELETE FROM push_jobs WHERE id=?',call.id);
    if(call.accepted){const result=st.connected?'completed':'failed';this.record(call,result,result,st.idle||now)}
    else{
      this.record(call,why,why==='declined'?'declined':'missed',now);
      if(why==='declined')this.cancelFcm(call,why);else if(!quiet)this.miss(call);
    }
    return true;
  }
  async room(id,path,body,kind='account:'){
    if(!this.env.ROOM)return null;
    const response=await this.env.ROOM.get(this.env.ROOM.idFromName(kind+id)).fetch('https://internal/internal/'+path,{method:'POST',body:JSON.stringify(body||{})});
    return response.ok?response:null;
  }
  async live(id){try{const r=await this.room(id,'live');return r?(await r.json()).users||[]:[]}catch{return []}}
  // Looks for a call this person is really in right now. The Room is asked, so a crashed call never blocks a new one.
  async current(user,from){
    const rows=this.rows('SELECT * FROM (SELECT * FROM calls WHERE caller=? AND ended=0 UNION ALL SELECT * FROM calls WHERE callee=? AND ended=0) WHERE expires>? ORDER BY created DESC LIMIT 4',user,user,Date.now());
    for(const call of rows){
      if(!call.accepted&&call.caller===from&&call.callee===user){
        // Calling again replaces the previous unanswered call, so two never ring together.
        if(this.finish(call,'cancelled',true)){this.cancelFcm(call,'cancelled');await this.room(call.id,'finish',{reason:'cancelled'}).catch(()=>{})}
        continue;
      }
      if(!call.accepted&&(call.caller!==user||call.created<=Date.now()-RING_LIFE))continue;
      const inside=await this.live(call.id),together=[call.caller,call.callee].includes(from);
      if(inside.includes(user)){
        if(!together)return {busy:true};
        if(!call.accepted)return {join:call};
        if(inside.includes(from))return {busy:true};
      }else{const idle=this.state(call.id).idle;if(!together&&!(idle&&idle<Date.now()-IDLE_LIFE))continue}
      // Left over from a call that dropped: close it so the new one can start.
      const again=this.row('SELECT * FROM calls WHERE id=?',call.id);
      if(again?.accepted&&this.finish(again))await this.room(call.id,'finish',{reason:'ended'}).catch(()=>{});
    }
    return {};
  }
  // One device takes the call. Asking again from the same device is fine; any other device is refused.
  claim(call,device){
    const st=this.state(call.id);
    if(call.accepted)return !st.device||st.device===device;
    this.run('UPDATE calls SET accepted=1 WHERE id=?',call.id);this.run('DELETE FROM push_jobs WHERE id=?',call.id);
    this.setState(call.id,'device',device);this.cancelFcm(call,'answered',device);
    return true;
  }
  ringing(id){
    const now=Date.now();
    return this.row('SELECT c.*,u.username FROM calls c JOIN users u ON u.id=c.caller WHERE c.id=? AND c.ended=0 AND c.accepted=0 AND c.created>?',id,now-RING_LIFE);
  }
  async ring(call){
    const now=Date.now(),away=this.subscribers(call.callee).filter(s=>now-(this.listening.get(s.user_id+s.device_id)||0)>LISTENING);
    await this.notify(away,{type:'call',id:call.id,name:this.profile(call.caller)||call.username,video:!!call.video},20);
  }
  // Called once a call is over without the other person ever joining it.
  miss(call){
    this.run('DELETE FROM push_jobs WHERE id=?',call.id);
    if(this.row('SELECT id FROM missed WHERE id=?',call.id))return;
    this.run('INSERT OR IGNORE INTO missed VALUES(?,?,?,?,?)',call.id,call.callee,call.caller,call.video,call.created);
    this.run('DELETE FROM missed WHERE callee=? AND id NOT IN (SELECT id FROM missed WHERE callee=? ORDER BY created DESC LIMIT 30)',call.callee,call.callee);
    const caller=this.row('SELECT username FROM users WHERE id=?',call.caller);
    const count=this.row('SELECT COUNT(*) AS n FROM missed WHERE callee=?',call.callee).n;
    if(caller){this.background(this.notify(this.subscribers(call.callee),{type:'missed',id:call.id,name:this.profile(call.caller)||caller.username,video:!!call.video,count},DAY/1000));this.background(this.notifyFcm(call.callee,{type:'missed',id:call.id,name:this.profile(call.caller)||caller.username,video:!!call.video},3600));}
  }
  rev(user){return this.row('SELECT rev FROM history_rev WHERE user_id=?',user)?.rev||0}
  async schedule(){
    if(!this.ctx.storage.setAlarm)return;
    const ordinary=this.row('SELECT MIN(due) AS due FROM push_jobs')?.due;
    const next=Math.min(ordinary||Infinity,this.groups.due()||Infinity);
    if(Number.isFinite(next))await this.ctx.storage.setAlarm(next);
  }
  async alarm(){
    const now=Date.now(),work=[];this.groups.sweep(now);
    for(const job of this.rows('SELECT * FROM push_jobs WHERE due<=?',now)){
      if(job.kind==='test'){this.run('DELETE FROM push_jobs WHERE id=?',job.id);work.push(this.notify(this.subscribers(job.user_id,job.device_id),{type:'test',id:'test'},60),this.notifyFcm(job.user_id,{type:'test',id:'test'},60,job.device_id));continue}
      const call=this.ringing(job.id);
      if(!call){
        this.run('DELETE FROM push_jobs WHERE id=?',job.id);
        const old=this.row('SELECT * FROM calls WHERE id=? AND ended=0',job.id);
        // Nobody answered in time, or a device accepted and then never came.
        if(old&&this.finish(old,'missed'))work.push(this.room(old.id,'finish',{reason:old.accepted?'failed':'missed'}));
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
    if(path==='/api/photo'&&method==='POST')return this.savePhoto(req);
    let body={};
    if(method==='POST'){
      if(!req.body)return error('Invalid request');
      const bytes=await readBody(req,8192);if(!bytes)return error('Request too large',413);
      const raw=new TextDecoder().decode(bytes);
      try{body=JSON.parse(raw)}catch{return error('Invalid JSON')}
      if(!body||Array.isArray(body)||typeof body!=='object')return error('Invalid request');
    }
    if(path.startsWith('/internal/group/')&&method==='POST')return this.groups.internal(path.slice('/internal/group/'.length),body);
    if(path==='/internal/authorize'&&method==='POST'){
      const s=await this.auth(body.token);if(!s||!uuid(body.room)||s.device_id!==body.deviceId)return error('Unauthorized',401);
      const room=this.row('SELECT * FROM calls WHERE id=? AND ended=0 AND expires>?',body.room,now);
      if(!room||![room.caller,room.callee].includes(s.user_id)||(room.callee===s.user_id&&!room.accepted&&room.created<=now-RING_LIFE))return error('Call unavailable',403);
      const saved=this.row('SELECT device FROM call_devices WHERE room=? AND user_id=?',room.id,s.user_id)?.device;
      const owner=saved||(room.callee===s.user_id?this.state(room.id).device:'');
      let transferred=false;
      if(owner&&owner!==s.device_id){
        const reservation=this.row('SELECT 1 FROM call_handoffs WHERE room=? AND user_id=? AND device=? AND expires>?',room.id,s.user_id,s.device_id,now);
        if(!reservation||!room.accepted)return error('Answered on another device',409);
        if(room.video&&['wear','tv'].includes(s.platform))return error('This device supports voice calls only',403);
        this.run('DELETE FROM call_handoffs WHERE room=? AND user_id=?',room.id,s.user_id);
        if(room.callee===s.user_id)this.setState(room.id,'device',s.device_id);
        transferred=true;
      }
      if(room.callee===s.user_id){
        if(!this.claim(room,s.device_id))return error('Answered on another device',409);
        this.run('DELETE FROM push_jobs WHERE id=?',room.id);
      }
      this.run('INSERT OR REPLACE INTO call_devices VALUES(?,?,?)',room.id,s.user_id,s.device_id);
      if(this.state(room.id).idle)this.setState(room.id,'idle',0);
      return json({userId:s.user_id,deviceId:s.device_id,transferred});
    }
    if(path==='/internal/finish'&&method==='POST'){
      // Only someone inside the call can finish it, so if nobody accepted, the caller gave up.
      if(uuid(body.room))this.finish(this.row('SELECT * FROM calls WHERE id=?',body.room),'cancelled');
      return json({ok:true});
    }
    // Audio or video is flowing: this starts the clock for the duration in Recents. Reconnecting never restarts it.
    if(path==='/internal/connected'&&method==='POST'){
      const call=uuid(body.room)&&this.row('SELECT * FROM calls WHERE id=? AND ended=0 AND accepted=1',body.room);
      if(call&&!this.state(call.id).connected)this.setState(call.id,'connected',now);
      return json({ok:true});
    }
    // Someone lost the connection, so the talking stopped now. They may come back: the call stays open.
    // Once nobody is left, Recents gets it too.
    if(path==='/internal/idle'&&method==='POST'){
      const call=uuid(body.room)&&this.row('SELECT * FROM calls WHERE id=? AND ended=0 AND accepted=1',body.room);
      if(call){if(!this.state(call.id).idle)this.setState(call.id,'idle',now);const st=this.state(call.id);if(body.empty&&st.connected)this.record(call,'completed','completed',st.idle)}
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
        const display=body.displayName===undefined?'':cleanName(body.displayName);if(!validDisplay(display))return error('Invalid display name');
        if(user)return error('Username unavailable',409);
        if(this.row('SELECT COUNT(*) AS n FROM users').n>=500)return error('Registration capacity reached',503);
        const salt=random(), hash=await passwordHash(password,salt,this.env.ACCOUNT_PEPPER);
        // The hash awaits; another signup could have won the username in the meantime.
        if(this.row('SELECT id FROM users WHERE username=?',name))return error('Username unavailable',409);
        if(this.row('SELECT COUNT(*) AS n FROM users').n>=500)return error('Registration capacity reached',503);
        user={id:crypto.randomUUID(),username:name};
        this.run('INSERT INTO users VALUES(?,?,?,?,?)',user.id,name,salt,hash,now);if(display)this.run('INSERT INTO account_profiles VALUES(?,?)',user.id,display);
      }else{
        const hash=await passwordHash(password,user?.salt||'dummy-salt',this.env.ACCOUNT_PEPPER);
        if(!user||!equal(hash,user.password_hash))return error('Incorrect username or password',401);
      }
      const token=random(), hash=await digest(token);
      if(!signup&&this.row('SELECT password_hash FROM users WHERE id=?',user.id)?.password_hash!==user.password_hash)return error('Incorrect username or password',401);
      if(this.row('SELECT COUNT(*) AS n FROM sessions WHERE user_id=? AND device_id<>?',user.id,device).n>=20)return error('Device limit reached. Remove an old device.',409);
      this.run('INSERT INTO sessions VALUES(?,?,?,?,?,?,?) ON CONFLICT(user_id,device_id) DO UPDATE SET hash=excluded.hash,device_name=excluded.device_name,platform=excluded.platform,expires=excluded.expires,created=excluded.created',hash,user.id,device,deviceName||'Unknown device', ['android','web','wear','tv','windows'].includes(body.platform)?body.platform:'other',now+SESSION_LIFE,now);
      // A browser that changes accounts must not keep getting the previous person's calls.
      this.run('DELETE FROM push_subs WHERE device_id=? AND user_id<>?',device,user.id);
      this.run('DELETE FROM fcm_subs WHERE device_id=?',device);
      return json({token,user:{id:user.id,username:user.username,displayName:this.profile(user.id)}});
    }
    if(path==='/api/recovery/reset'&&method==='POST'){
      const name=username(body.username),code=typeof body.code==='string'?body.code.trim().toLowerCase():'';
      if(!nameOK(name)||!tokenOK(code)||!passwordOK(body.password))return error('Enter your username, recovery code and a new password (8–128 characters).');
      if(!this.rate('recover-ip:'+ip,10,600000)||!this.rate('recover-user:'+name,5,600000))return error('Too many attempts. Try again later.',429);
      const user=this.row('SELECT id,password_hash FROM users WHERE username=?',name),hash=await digest(code);
      const saved=user&&this.row('SELECT hash FROM recovery_codes WHERE user_id=?',user.id);
      if(!saved||!equal(hash,saved.hash))return error('Invalid username or recovery code.',403);
      const salt=random(),updated=await passwordHash(body.password,salt,this.env.ACCOUNT_PEPPER);
      // No await between this recheck and consuming the one-time code.
      if(this.row('SELECT hash FROM recovery_codes WHERE user_id=?',user.id)?.hash!==hash||this.row('SELECT password_hash FROM users WHERE id=?',user.id)?.password_hash!==user.password_hash)return error('Invalid username or recovery code.',403);
      this.run('DELETE FROM recovery_codes WHERE user_id=?',user.id);
      this.run('UPDATE users SET salt=?,password_hash=? WHERE id=?',salt,updated,user.id);
      this.revokeOthers(user.id);
      return json({ok:true});
    }
    const s=await this.auth(bearer(req));
    if(!s)return error('Sign in again',401);
    const id=s.user_id;
    // Using the app keeps you signed in; only a month without opening it signs you out.
    if(s.expires<now+SESSION_LIFE-DAY)this.run('UPDATE sessions SET expires=? WHERE hash=?',now+SESSION_LIFE,s.hash);
    if(!this.rate('user:'+id,180,60000))return error('Too many requests',429);
    if(path.startsWith('/api/groups/'))return this.groups.route(path,method,body,s,req);
    if(['/api/calls/status','/api/calls/accept','/api/calls/end'].includes(path)){
      const roomId=method==='GET'?new URL(req.url).searchParams.get('id'):body.id;
      if(uuid(roomId)&&this.groups.room(roomId))return this.groups.route(path,method,body,s,req);
    }
    if(path==='/api/me'&&method==='GET')return json({id,username:s.username,displayName:this.profile(id),photo:this.photo(id,id)?.version||''});
    if(path==='/api/profile'&&method==='POST'){
      const name=typeof body.displayName==='string'?body.displayName.trim().normalize('NFC'):null;
      if(name===null||name.length>48||/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/u.test(name))return error('Display name must be 48 characters or fewer.');
      if(name)this.run('INSERT OR REPLACE INTO account_profiles VALUES(?,?)',id,name);
      else this.run('DELETE FROM account_profiles WHERE user_id=?',id);
      for(const peer of this.rows('SELECT CASE WHEN a=? THEN b ELSE a END AS id FROM friends WHERE a=? OR b=?',id,id,id))this.bump(peer.id);
      this.bump(id);return json({ok:true,displayName:name});
    }
    if(path==='/api/photo'&&method==='GET'){
      const subject=new URL(req.url).searchParams.get('id')||id;
      if(!uuid(subject)||(subject!==id&&this.relationship(id,subject)?.status!=='accepted'))return error('Photo unavailable',404);
      const found=this.photo(id,subject,'version,data');if(!found)return error('Photo unavailable',404);
      // The address carries the version, so a browser may keep it, but only for this session.
      return new Response(found.data,{headers:{'Content-Type':'image/jpeg','Cache-Control':'private, max-age=604800','Vary':'Authorization','X-Content-Type-Options':'nosniff','Content-Security-Policy':"default-src 'none'"}});
    }
    if(path==='/api/photo/remove'&&method==='POST'){
      const subject=body.id===undefined?id:body.id;if(!uuid(subject))return error('Invalid contact');
      this.run('DELETE FROM photos WHERE owner=? AND subject=?',id,subject);
      return json({ok:true,...this.photoOf(id,subject===id||this.relationship(id,subject)?.status==='accepted'?subject:id)});
    }
    if(path==='/api/security'&&method==='GET')return json({recovery:!!this.row('SELECT hash FROM recovery_codes WHERE user_id=?',id)});
    if((path==='/api/password/change'||path==='/api/recovery/create')&&method==='POST'){
      if(!passwordOK(body.currentPassword)||(path.endsWith('/change')&&!passwordOK(body.newPassword)))return error('Enter your current password and a valid new password.');
      if(!this.rate('security:'+id,8,600000))return error('Too many attempts. Try again later.',429);
      const user=this.row('SELECT salt,password_hash FROM users WHERE id=?',id);
      const checked=await passwordHash(body.currentPassword,user.salt,this.env.ACCOUNT_PEPPER);
      if(!equal(checked,user.password_hash))return error('Current password is incorrect.',403);
      const code=path.endsWith('/create')?random():null;
      const salt=code?null:random(),updated=code?await digest(code):await passwordHash(body.newPassword,salt,this.env.ACCOUNT_PEPPER);
      if(this.row('SELECT password_hash FROM users WHERE id=?',id)?.password_hash!==user.password_hash||!this.row('SELECT hash FROM sessions WHERE hash=? AND expires>?',s.hash,Date.now()))return error('Sign in again',401);
      if(code){this.run('INSERT OR REPLACE INTO recovery_codes VALUES(?,?)',id,updated);return json({code})}
      this.run('UPDATE users SET salt=?,password_hash=? WHERE id=?',salt,updated,id);
      this.run('DELETE FROM recovery_codes WHERE user_id=?',id);
      this.revokeOthers(id,s.device_id);return json({ok:true});
    }
    if(path==='/api/logout'&&method==='POST'){this.run('DELETE FROM sessions WHERE hash=?',s.hash);this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=?',id,s.device_id);this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=?',id,s.device_id);this.listening.delete(id+s.device_id);return json({ok:true})}
    if(path==='/api/devices'&&method==='GET')return json({devices:this.rows('SELECT device_id AS id,device_name AS name,platform,created FROM sessions WHERE user_id=? AND expires>? ORDER BY created DESC',id,now),current:s.device_id});
    if(path==='/api/devices/revoke'&&method==='POST'&&uuid(body.id)){this.run('DELETE FROM sessions WHERE user_id=? AND device_id=?',id,body.id);this.run('DELETE FROM push_subs WHERE user_id=? AND device_id=?',id,body.id);this.run('DELETE FROM fcm_subs WHERE user_id=? AND device_id=?',id,body.id);return json({ok:true})}
    if(path==='/api/search'&&method==='GET'){
      const q=(new URL(req.url).searchParams.get('username')||'').trim().normalize('NFC');if(q.length<3||q.length>48)return json({users:[]});
      const fold=v=>v.normalize('NFD').replace(/\p{M}/gu,'').toLowerCase();const query=fold(q);
      return json({users:this.rows('SELECT u.id,u.username,p.display_name FROM users u LEFT JOIN account_profiles p ON u.id=p.user_id WHERE u.id<>?',id).filter(u=>u.username===q.toLowerCase()||fold(u.display_name||'').includes(query)).slice(0,20).map(u=>{const f=this.relationship(id,u.id);return {id:u.id,username:u.username,displayName:u.display_name||'',status:f?.status||'none',outgoing:f?.requester===id}})});
    }
    if(path==='/api/friends'&&method==='GET'){
      return json({friends:this.rows('SELECT u.id,u.username,p.display_name,f.status,f.requester FROM friends f JOIN users u ON u.id=CASE WHEN f.a=? THEN f.b ELSE f.a END LEFT JOIN account_profiles p ON p.user_id=u.id WHERE f.a=? OR f.b=? ORDER BY u.username',id,id,id).map(u=>({id:u.id,username:u.username,displayName:u.display_name||'',status:u.status,outgoing:u.requester===id,
        // Older apps ignore these. `photo` changes whenever the picture does; `photoMine` means this person chose it.
        ...(u.status==='accepted'?this.photoOf(id,u.id):{}),...(u.status==='accepted'?{last:this.lastCall(id,u.id)}:{})}))});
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
      else if(body.action==='remove'){
        this.run('DELETE FROM friends WHERE a=? AND b=?',f.a,f.b);
        this.run('DELETE FROM photos WHERE (owner=? AND subject=?) OR (owner=? AND subject=?)',f.a,f.b,f.b,f.a);
      }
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
    if(path==='/api/missed/clear'&&method==='POST'){
      if(this.row('SELECT id FROM missed WHERE callee=? LIMIT 1',id)||this.groups.missed(id)){this.run('DELETE FROM missed WHERE callee=?',id);this.groups.clearMissed(id);this.bump(id)}
      return json({ok:true});
    }
    if(path==='/api/history'&&method==='GET'){
      const query=new URL(req.url).searchParams,only=query.get('filter')==='missed'?" AND h.outgoing=0 AND h.status='missed'":'';
      const limit=Math.min(50,Math.max(1,Number.parseInt(query.get('limit'),10)||HISTORY_PAGE));
      const cursor=/^(\d{1,16})_([0-9a-f-]{36})$/i.exec(query.get('before')||'');
      if(query.get('before')&&!cursor)return error('Invalid page');
      const peer=query.get('peer');if(peer&&!uuid(peer))return error('Invalid contact');
      const from=cursor?[Number(cursor[1]),Number(cursor[1]),cursor[2]]:[];
      const found=this.rows('SELECT h.*,u.username,p.display_name FROM history h JOIN users u ON u.id=h.peer_id LEFT JOIN account_profiles p ON p.user_id=u.id WHERE h.user_id=?'+(peer?' AND h.peer_id=? AND h.call_id NOT IN (SELECT id FROM group_calls)':'')+only+(cursor?' AND h.created<=? AND (h.created<? OR h.call_id<?)':'')+' ORDER BY h.created DESC,h.call_id DESC LIMIT ?',id,...(peer?[peer]:[]),...from,limit+1);
      const page=found.slice(0,limit),last=page.at(-1);
      return json({calls:page.map(h=>({id:h.call_id,userId:h.peer_id,username:h.username,displayName:h.display_name||'',...this.groups.history(h.call_id),video:!!h.video,outgoing:!!h.outgoing,status:h.status,created:h.created,connected:h.connected,ended:h.ended,duration:h.connected?Math.max(0,Math.round((h.ended-h.connected)/1000)):0})),
        next:found.length>limit?last.created+'_'+last.call_id:null,rev:this.rev(id)});
    }
    if(path==='/api/history/delete'&&method==='POST'){
      // One call, or the few that the list shows as a single line.
      const ids=Array.isArray(body.ids)?body.ids:[body.id];
      if(!ids.length||ids.length>50||!ids.every(uuid))return error('Invalid call');
      for(const call of ids){this.run('DELETE FROM history WHERE user_id=? AND call_id=?',id,call);this.run('DELETE FROM missed WHERE callee=? AND id=?',id,call);this.groups.clearMissed(id,call)}
      this.bump(id);return json({ok:true});
    }
    if(path==='/api/history/clear'&&method==='POST'){
      this.run('DELETE FROM history WHERE user_id=?',id);this.run('DELETE FROM missed WHERE callee=?',id);this.groups.clearMissed(id);this.bump(id);return json({ok:true});
    }
    if(path==='/api/calls'&&method==='GET'){
      if(new URL(req.url).searchParams.get('groups')==='1')this.groups.enable(s);
      if(this.listening.size>2000)this.listening.clear();
      this.listening.set(id+s.device_id,now);
      return json({calls:[...this.rows('SELECT c.id,c.video,c.created,u.username,c.caller FROM calls c JOIN users u ON c.caller=u.id WHERE c.callee=? AND c.ended=0 AND c.accepted=0 AND c.created>? AND c.expires>? ORDER BY c.created DESC LIMIT 20',id,now-RING_LIFE,now).map(c=>({...c,displayName:this.profile(c.caller)})),...(new URL(req.url).searchParams.get('groups')==='1'?this.groups.inbox(s):[])].sort((a,b)=>b.created-a.created),
        // Lets an open app notice new history without asking for it again and again.
        history:this.rev(id),missed:this.row('SELECT COUNT(*) AS n FROM missed WHERE callee=?',id).n+(new URL(req.url).searchParams.get('groups')==='1'?this.groups.missed(id):0)});
    }
    if(path==='/api/calls/continuation'&&method==='GET'){
      const found=this.row('SELECT c.* FROM calls c JOIN call_devices d ON d.room=c.id JOIN call_state st ON st.id=c.id WHERE d.user_id=? AND d.device<>? AND c.accepted=1 AND c.ended=0 AND c.expires>? AND st.connected>0 AND st.idle=0 ORDER BY c.created DESC LIMIT 1',id,s.device_id,now);
      const can=found&&(!found.video||!['wear','tv'].includes(s.platform));
      const peer=can?(found.caller===id?found.callee:found.caller):null;
      return json({call:can?{id:found.id,video:!!found.video,group:false,username:this.row('SELECT username FROM users WHERE id=?',peer)?.username||'',displayName:this.profile(peer)}:null});
    }
    if(path==='/api/calls/transfer'&&method==='POST'){
      const c=uuid(body.id)&&this.row('SELECT * FROM calls WHERE id=? AND accepted=1 AND ended=0 AND expires>?',body.id,now);
      const owner=c&&this.row('SELECT device FROM call_devices WHERE room=? AND user_id=?',c.id,id)?.device;
      if(!c||!owner||owner===s.device_id||!this.state(c.id).connected||this.state(c.id).idle||c.video&&['wear','tv'].includes(s.platform))return error('No compatible active call on another device',409);
      this.run('INSERT OR REPLACE INTO call_handoffs VALUES(?,?,?,?)',c.id,id,s.device_id,now+120000);
      return json({id:c.id,video:!!c.video,group:false});
    }
    if(path==='/api/calls/status'&&method==='GET'){
      const callId=new URL(req.url).searchParams.get('id');
      if(!uuid(callId))return error('Invalid call');
      const room=this.row('SELECT * FROM calls WHERE id=?',callId);
      if(!room||![room.caller,room.callee].includes(id))return error('Call unavailable',404);
      const active=!room.ended&&room.expires>now&&(room.accepted===1||room.created>now-RING_LIFE),st=this.state(room.id);
      return json({active,state:!active?'ended':st.connected?'connected':room.accepted?'accepted':'ringing',mine:(!this.row('SELECT device FROM call_devices WHERE room=? AND user_id=?',room.id,id)?.device||this.row('SELECT device FROM call_devices WHERE room=? AND user_id=?',room.id,id)?.device===s.device_id)&&(!st.device||st.device===s.device_id||room.caller===id),
        video:!!room.video,incoming:room.callee===id,username:this.row('SELECT username FROM users WHERE id=?',room.caller===id?room.callee:room.caller)?.username||'',displayName:this.profile(room.caller===id?room.callee:room.caller),
        reply:!active&&room.caller===id?this.row('SELECT code FROM call_replies WHERE call_id=?',room.id)?.code||'':'',left:active&&!room.accepted?room.created+RING_LIFE-now:0,outcome:active?null:this.row('SELECT status FROM history WHERE user_id=? AND call_id=?',id,room.id)?.status||null});
    }
    // The called person pressed Accept. Checked here before any microphone or camera is used.
    if(path==='/api/calls/accept'&&method==='POST'){
      this.groups.sweep();if(this.groups.busy(id))return error('Already on a group call',409);
      if(!uuid(body.id))return error('Invalid call');
      const call=this.row('SELECT * FROM calls WHERE id=? AND callee=?',body.id,id);
      if(!call)return error('Call unavailable',404);
      if(call.ended||call.expires<=now||(!call.accepted&&call.created<=now-RING_LIFE))return error('This call has ended.',410);
      if(!this.claim(call,s.device_id))return error('Answered on another device.',409);
      if(!call.accepted){this.run('INSERT OR REPLACE INTO push_jobs VALUES(?,?,?,?,?,?)',call.id,'join',id,s.device_id,now+JOIN_LIFE,0);await this.schedule()}
      return json({ok:true,id:call.id,video:!!call.video});
    }
    if(path==='/api/calls/create'&&method==='POST'){
      const other=body.id;this.groups.sweep();if(this.groups.busy(id)||this.groups.busy(other))return error('Already on a group call',409);if(!uuid(other)||this.relationship(id,other)?.status!=='accepted')return error('Only accepted contacts can be called',403);
      if(!this.rate('calls:'+id,30,3600000))return error('Call limit reached',429);
      const existing=await this.current(other,id);
      if(this.groups.busy(id)||this.groups.busy(other))return error('Already on a group call',409);
      if(this.relationship(id,other)?.status!=='accepted')return error('Only accepted contacts can be called',403);
      // They are calling each other at the same moment: that is one call.
      const waiting=existing.join&&this.row('SELECT * FROM calls WHERE id=? AND ended=0',existing.join.id);
      if(waiting&&this.claim(waiting,s.device_id))return json({id:waiting.id});
      for(const old of this.rows('SELECT * FROM calls WHERE expires<?',now-DAY)){
        if(!old.ended){this.finish(old,'missed',true)}
        this.run('DELETE FROM call_replies WHERE call_id=?',old.id);this.run('DELETE FROM calls WHERE id=?',old.id);this.run('DELETE FROM call_state WHERE id=?',old.id);
      }
      const room=crypto.randomUUID();
      this.run('INSERT INTO calls(id,caller,callee,video,created,expires) VALUES(?,?,?,?,?,?)',room,id,other,body.video===true?1:0,now,now+CALL_LIFE);
      this.run('INSERT INTO call_state(id) VALUES(?)',room);
      if(existing.busy){
        const name=this.row('SELECT username FROM users WHERE id=?',other).username;
        this.finish(this.row('SELECT * FROM calls WHERE id=?',room),'busy');
        return json({error:name[0].toUpperCase()+name.slice(1)+' is on another call.',code:'busy'},409);
      }
      const away=this.subscribers(other).length;
      this.run('INSERT INTO push_jobs VALUES(?,?,?,?,?,?)',room,'ring',other,'',away?now+RING_EVERY:now+RING_LIFE+1000,away?1:RING_TIMES);
      await this.schedule();
      if(away)this.background(this.ring(this.ringing(room)));
      this.background(this.notifyFcm(other,{type:'call',id:room,name:this.profile(id)||s.username,video:body.video===true,created:now},RING_LIFE/1000-30));
      return json({id:room});
    }
    if(path==='/api/calls/end'&&method==='POST'){
      if(!uuid(body.id))return error('Invalid call');
      const room=this.row('SELECT * FROM calls WHERE id=?',body.id);
      if(!room||![room.caller,room.callee].includes(id))return error('Call unavailable',404);
      // Declining on a tablet a moment after answering on the phone must not hang up the phone.
      const st=this.state(room.id);
      const owner=this.row('SELECT device FROM call_devices WHERE room=? AND user_id=?',room.id,id)?.device;
      if(!room.ended&&room.accepted&&((owner&&owner!==s.device_id)||(id===room.callee&&st.device&&st.device!==s.device_id)))return json({ok:true,answered:true});
      const reply=body.reply;
      if(reply!==undefined){
        if(!['reply_work','reply_later','reply_busy','reply_driving'].includes(reply))return error('Invalid quick reply');
        if(room.callee!==id||room.accepted||room.ended||room.expires<=now||room.created<=now-RING_LIFE)return error('This call cannot be replied to',409);
        this.run('INSERT OR REPLACE INTO call_replies VALUES(?,?)',room.id,reply);
      }
      this.finish(room,id===room.caller?'cancelled':'declined');
      await this.room(room.id,'finish',{reason:reply|| (room.accepted?'ended':id===room.caller?'cancelled':'declined')});
      return json({ok:true});
    }
    return error('Not found',404);
  }
}

