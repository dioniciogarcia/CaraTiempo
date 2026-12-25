// One SQLite Durable Object for a small account directory; media never touches it.
const DAY=86400000, CALL_LIFE=12*60*60*1000, RING_LIFE=10*60*1000;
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
    this.ctx=ctx;this.env=env;this.sql=ctx.storage.sql;
    for(const s of [
      'CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, salt TEXT NOT NULL, password_hash TEXT NOT NULL, created INTEGER NOT NULL)',
      'CREATE TABLE IF NOT EXISTS sessions (hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, device_id TEXT NOT NULL, device_name TEXT NOT NULL, platform TEXT NOT NULL, expires INTEGER NOT NULL, created INTEGER NOT NULL, UNIQUE(user_id,device_id))',
      'CREATE INDEX IF NOT EXISTS sessions_user ON sessions(user_id)',
      'CREATE TABLE IF NOT EXISTS friends (a TEXT NOT NULL,b TEXT NOT NULL, requester TEXT NOT NULL, status TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(a,b))',
      'CREATE TABLE IF NOT EXISTS calls (id TEXT PRIMARY KEY, caller TEXT NOT NULL, callee TEXT NOT NULL, video INTEGER NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0, accepted INTEGER NOT NULL DEFAULT 0)',
      'CREATE INDEX IF NOT EXISTS calls_callee ON calls(callee,created)',
      'CREATE INDEX IF NOT EXISTS calls_caller ON calls(caller,created)',
      'CREATE TABLE IF NOT EXISTS rates (key TEXT PRIMARY KEY, count INTEGER NOT NULL, until_ms INTEGER NOT NULL)'
    ])this.sql.exec(s);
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
      if(room.callee===s.user_id)this.run('UPDATE calls SET accepted=1 WHERE id=?',room.id);
      return json({userId:s.user_id,deviceId:s.device_id});
    }
    if(path==='/internal/finish'&&method==='POST'){
      if(uuid(body.room))this.run('UPDATE calls SET ended=1 WHERE id=?',body.room);return json({ok:true});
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
      this.run('INSERT INTO sessions VALUES(?,?,?,?,?,?,?) ON CONFLICT(user_id,device_id) DO UPDATE SET hash=excluded.hash,device_name=excluded.device_name,platform=excluded.platform,expires=excluded.expires,created=excluded.created',hash,user.id,device,deviceName||'Unknown device', ['android','web','wear','tv','windows'].includes(body.platform)?body.platform:'other',now+30*DAY,now);
      return json({token,user:{id:user.id,username:user.username}});
    }
    const s=await this.auth(req.headers.get('Authorization')?.replace(/^Bearer /,''));
    if(!s)return error('Sign in again',401);
    const id=s.user_id;
    if(!this.rate('user:'+id,180,60000))return error('Too many requests',429);
    if(path==='/api/me'&&method==='GET')return json({id,username:s.username});
    if(path==='/api/logout'&&method==='POST'){this.run('DELETE FROM sessions WHERE hash=?',s.hash);return json({ok:true})}
    if(path==='/api/devices'&&method==='GET')return json({devices:this.rows('SELECT device_id AS id,device_name AS name,platform,created FROM sessions WHERE user_id=? AND expires>? ORDER BY created DESC',id,now),current:s.device_id});
    if(path==='/api/devices/revoke'&&method==='POST'&&uuid(body.id)){this.run('DELETE FROM sessions WHERE user_id=? AND device_id=?',id,body.id);return json({ok:true})}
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
    if(path==='/api/calls'&&method==='GET'){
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
      return json({id:room});
    }
    if(path==='/api/calls/end'&&method==='POST'){
      if(!uuid(body.id))return error('Invalid call');
      const room=this.row('SELECT * FROM calls WHERE id=?',body.id);
      if(!room||![room.caller,room.callee].includes(id))return error('Call unavailable',404);
      this.run('UPDATE calls SET ended=1 WHERE id=?',room.id);
      if(this.env.ROOM)await this.env.ROOM.get(this.env.ROOM.idFromName('account:'+room.id)).fetch('https://internal/internal/finish',{method:'POST'});
      return json({ok:true});
    }
    return error('Not found',404);
  }
}
