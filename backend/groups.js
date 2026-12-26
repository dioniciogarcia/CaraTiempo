// Four-seat authenticated group rooms. Only signaling and call metadata live here.
const LIMIT=4,RING=90_000,LIFE=12*60*60*1000,LEASE=65_000;
const uuid=x=>typeof x==='string'&&/^[0-9a-f-]{36}$/i.test(x);
const ok=(data,status=200)=>Response.json(data,{status,headers:{'Cache-Control':'no-store'}});
const bad=(error,status=400)=>ok({error},status);
const HERE=['invited','accepted','joined'];
export class Groups{
 constructor(a){this.a=a;this.changed=new Set();for(const q of [
  'CREATE TABLE IF NOT EXISTS group_calls (id TEXT PRIMARY KEY, creator TEXT NOT NULL, video INTEGER NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL)',
  'CREATE TABLE IF NOT EXISTS group_members (room TEXT NOT NULL, user_id TEXT NOT NULL, inviter TEXT NOT NULL, status TEXT NOT NULL, device TEXT NOT NULL DEFAULT \'\', invited INTEGER NOT NULL, joined INTEGER NOT NULL DEFAULT 0, seen INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(room,user_id))',
  'CREATE INDEX IF NOT EXISTS group_member_user ON group_members(user_id,status)',
  'CREATE TABLE IF NOT EXISTS group_missed (room TEXT NOT NULL,user_id TEXT NOT NULL,PRIMARY KEY(room,user_id))',
  'CREATE TABLE IF NOT EXISTS group_devices (user_id TEXT NOT NULL, device TEXT NOT NULL, PRIMARY KEY(user_id,device))',
  'CREATE TABLE IF NOT EXISTS group_handoffs (room TEXT NOT NULL,user_id TEXT NOT NULL,device TEXT NOT NULL,expires INTEGER NOT NULL,PRIMARY KEY(room,user_id))'
 ])a.run(q)}
 room(id){return this.a.row('SELECT * FROM group_calls WHERE id=?',id)}
 member(room,user){return this.a.row('SELECT * FROM group_members WHERE room=? AND user_id=?',room,user)}
 members(room){return this.a.rows('SELECT * FROM group_members WHERE room=? ORDER BY invited,user_id',room)}
 person(id){const u=this.a.row('SELECT id,username FROM users WHERE id=?',id);return u?{...u,displayName:this.a.profile(id)}:null}
 // People who declined, missed or left no longer take one of the four places, and can be invited again.
 here(room){return this.members(room).filter(m=>HERE.includes(m.status))}
 roster(room){return this.members(room).map(m=>({...this.person(m.user_id),status:m.status,origin:m.inviter===m.user_id}))}
 // Tells the people in the call, once per change, who was invited, declined or did not answer.
 tell(room){
  if(this.changed.has(room))return;this.changed.add(room);
  queueMicrotask(()=>{this.changed.delete(room);this.a.background(this.a.room(room,'roster',{members:this.roster(room)},'group:'))});
 }
 supported(s){return ['android','web'].includes(s.platform)}
 enable(s){if(this.supported(s))this.a.run('INSERT OR IGNORE INTO group_devices VALUES(?,?)',s.user_id,s.device_id)}
 enabled(user,device){return !!this.a.row('SELECT 1 FROM group_devices WHERE user_id=? AND device=?',user,device)}
 record(r,m,status,now){
  const other=this.members(r.id).find(x=>x.user_id!==m.user_id);
  if(!other)return;
  this.a.run('INSERT INTO history VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(user_id,call_id) DO UPDATE SET status=excluded.status,connected=excluded.connected,ended=excluded.ended',m.user_id,r.id,other.user_id,m.user_id===r.creator?1:0,r.video,status,m.invited,m.joined,now);
  this.a.run('DELETE FROM history WHERE user_id=? AND created<(SELECT created FROM history WHERE user_id=? ORDER BY created DESC,call_id DESC LIMIT 1 OFFSET 2000)',m.user_id,m.user_id);this.a.bump(m.user_id);
 }
 leave(r,m,status,now=Date.now()){
  if(!m||!HERE.includes(m.status))return;
  this.tell(r.id);this.a.run('UPDATE group_members SET status=? WHERE room=? AND user_id=?',status,r.id,m.user_id);
  this.a.run('DELETE FROM group_handoffs WHERE room=? AND user_id=?',r.id,m.user_id);
  this.record(r,m,m.joined?'completed':status==='left'?'cancelled':status,now);
  if(status==='missed'){
   this.a.run('INSERT OR IGNORE INTO group_missed VALUES(?,?)',r.id,m.user_id);
   const p=this.person(m.inviter);if(p){
    const payload={type:'missed',id:r.id,name:p.displayName||p.username,video:!!r.video,group:true};
    this.a.background(this.a.notify(this.a.subscribers(m.user_id).filter(x=>this.enabled(m.user_id,x.device_id)),payload,3600));
    for(const sub of this.a.fcmSubscribers(m.user_id).filter(x=>this.enabled(m.user_id,x.device_id)))this.a.background(this.a.notifyFcm(m.user_id,payload,3600,sub.device_id));
   }
  }else if(m.status==='invited')this.a.background(this.a.notifyFcm(m.user_id,{type:'cancel',id:r.id,reason:'ended'},120));
 }
 sweep(now=Date.now()){
  for(const m of this.a.rows("SELECT * FROM group_members WHERE status IN ('invited','accepted','joined')")){
   const r=this.room(m.room);if(!r)continue;
   if(r.expires<=now||m.status==='invited'&&now-m.invited>=RING||m.status==='accepted'&&now-m.seen>=LEASE||m.status==='joined'&&now-m.seen>=LEASE*2)
    this.leave(r,m,m.status==='invited'?'missed':'left',now);
  }
  // If nobody is present or connecting, do not leave invitations ringing.
  for(const r of this.a.rows('SELECT * FROM group_calls WHERE expires>?',now)){
   const members=this.members(r.id);
   if(!members.some(m=>['accepted','joined'].includes(m.status))){
    for(const m of members)this.leave(r,m,'cancelled',now);
    this.a.run('UPDATE group_calls SET expires=? WHERE id=?',now,r.id);
   }
  }
 }
 due(){return this.a.row("SELECT MIN(CASE status WHEN 'invited' THEN invited+90000 WHEN 'accepted' THEN seen+65000 ELSE seen+130000 END) AS due FROM group_members WHERE status IN ('invited','accepted','joined')")?.due}
 busy(user){return !!this.a.row("SELECT 1 FROM group_members m JOIN group_calls g ON g.id=m.room WHERE m.user_id=? AND m.status IN ('accepted','joined') AND g.expires>?",user,Date.now())}
 inbox(s){if(!this.supported(s)||!this.enabled(s.user_id,s.device_id))return [];
  this.sweep();return this.a.rows("SELECT g.id,g.video,m.invited AS created,u.username,m.inviter FROM group_members m JOIN group_calls g ON g.id=m.room JOIN users u ON u.id=m.inviter WHERE m.user_id=? AND m.status='invited' AND g.expires>? ORDER BY m.invited DESC",s.user_id,Date.now()).map(c=>({...c,displayName:this.a.profile(c.inviter),group:true}))}
 async ring(r,user,inviter){
  const p=this.person(inviter),payload={type:'call',id:r.id,name:p.displayName||p.username,video:!!r.video,group:true,created:Date.now()};
  const a=this.a;const subs=a.subscribers(user).filter(x=>this.enabled(user,x.device_id));
  a.background(a.notify(subs,payload,60));
  // Send only to devices which have advertised group support. Wear/TV and old phones are excluded.
  for(const sub of a.fcmSubscribers(user).filter(x=>this.enabled(user,x.device_id)))a.background(a.notifyFcm(user,payload,60,sub.device_id));
 }
 // Why these people cannot join the ones already there, or null. `people` is asked again after waiting.
 async unfit(people,inviter,ids){
  if(!Array.isArray(ids)||!ids.length||ids.length>3||new Set(ids).size!==ids.length||ids.some(id=>!uuid(id)||id===inviter||this.a.relationship(inviter,id)?.status!=='accepted'||people().includes(id)))return bad('Choose accepted contacts who are not already in this group',403);
  if(people().length+ids.length>LIMIT)return bad('Group limit is four people',409);
  if(ids.some(id=>this.busy(id)))return bad('A contact is already in a group call',409);
  for(const id of ids){if((await this.a.current(id,inviter)).busy)return bad('A contact is on another call',409)}
  // Recheck after awaiting the one-to-one room lookup.
  if(people().length+ids.length>LIMIT||ids.some(id=>this.busy(id)||people().includes(id)||this.a.relationship(inviter,id)?.status!=='accepted'))return bad('Group unavailable or full',409);
  return null;
 }
 async invite(r,inviter,ids){
  const now=Date.now();
  for(const id of ids){this.a.run("INSERT INTO group_members(room,user_id,inviter,status,invited) VALUES(?,?,?,'invited',?) ON CONFLICT(room,user_id) DO UPDATE SET inviter=excluded.inviter,status='invited',device='',invited=excluded.invited",r.id,id,inviter,now);this.ring(r,id,inviter)}
  this.tell(r.id);await this.a.schedule();return ok({id:r.id,group:true});
 }
 async add(r,inviter,ids){
  const problem=await this.unfit(()=>this.here(r.id).map(m=>m.user_id),inviter,ids);if(problem)return problem;
  if(this.room(r.id)?.expires<=Date.now())return bad('Group unavailable or full',409);
  return this.invite(r,inviter,ids);
 }
 // Two people already talking become a group with the same call id, so their devices keep the connection
 // they have. The clock keeps running from when they first heard each other.
 async promote({room,userId,ids,video}){
  const now=Date.now(),call=()=>this.a.row('SELECT * FROM calls WHERE id=? AND accepted=1 AND ended=0 AND expires>?',room,Date.now());
  const c=uuid(room)&&call();if(!c||![c.caller,c.callee].includes(userId)||this.room(room))return bad('This call has ended.',410);
  const seats=()=>[c.caller,c.callee].map(user=>this.a.row('SELECT d.user_id,d.device,s.platform FROM call_devices d JOIN sessions s ON s.user_id=d.user_id AND s.device_id=d.device WHERE d.room=? AND d.user_id=?',room,user));
  if(seats().some(x=>!x||!this.supported(x)))return bad('Watches and TVs can only do one-to-one calls.',409);
  if(!this.a.state(room).connected)return bad('Wait until the call is connected.',409);
  if(!this.a.rate('calls:'+userId,30,3600000))return bad('Call limit reached',429);
  const problem=await this.unfit(()=>[c.caller,c.callee],userId,ids);if(problem)return problem;
  const here=seats(),started=this.a.state(room).connected;
  if(!call()||this.room(room)||here.some(x=>!x||!this.supported(x)))return bad('This call has ended.',410);
  // From here to the invitations nothing waits, so the call is never in both places or in neither.
  this.a.run('INSERT INTO group_calls VALUES(?,?,?,?,?)',room,c.caller,video===true?1:0,c.created,c.expires);
  for(const x of here){
   this.a.run("INSERT INTO group_members(room,user_id,inviter,status,device,invited,joined,seen) VALUES(?,?,?,'joined',?,?,?,?)",room,x.user_id,x.user_id,x.device,c.created,started,now);
   this.a.run('INSERT OR IGNORE INTO group_devices VALUES(?,?)',x.user_id,x.device);
  }
  this.a.run('UPDATE calls SET ended=1 WHERE id=?',room);
  for(const [table,key] of [['call_devices','room'],['call_handoffs','room'],['push_jobs','id'],['history','call_id']])this.a.run('DELETE FROM '+table+' WHERE '+key+'=?',room);
  await this.invite(this.room(room),userId,ids);
  return ok({id:room,video:video===true,people:Object.fromEntries(here.map(x=>[x.user_id,this.person(x.user_id)]))});
 }
 async route(path,method,body,s,req){
  if(!this.supported(s))return bad('Group calls are only available on phones and the website',403);
  const user=s.user_id,now=Date.now();this.sweep();this.enable(s);
  if(path==='/api/groups/continuation'&&method==='GET'){
   const m=this.a.row("SELECT m.room,g.video FROM group_members m JOIN group_calls g ON g.id=m.room WHERE m.user_id=? AND m.status='joined' AND m.device<>? AND g.expires>? LIMIT 1",user,s.device_id,now);
   return ok({call:m?{id:m.room,video:!!m.video,group:true}:null});
  }
  if(path==='/api/groups/transfer'&&method==='POST'){
   const r=uuid(body.id)&&this.room(body.id),m=r&&this.member(r.id,user);
   if(!m||m.status!=='joined'||r.expires<=now||m.device===s.device_id)return bad('No active group call on another device',409);
   // Reserve the destination, without taking the source off the call. Only the authenticated
   // destination's next join can consume this reservation; it expires if media permission fails.
   this.a.run('INSERT OR REPLACE INTO group_handoffs VALUES(?,?,?,?)',r.id,user,s.device_id,now+60_000);
   return ok({id:r.id,video:!!r.video,group:true});
  }
  if(path==='/api/groups/create'&&method==='POST'){
   const ids=body.ids;if(!Array.isArray(ids)||ids.length<2||ids.length>3||new Set(ids).size!==ids.length||ids.some(id=>!uuid(id)||id===user||this.a.relationship(user,id)?.status!=='accepted'))return bad('Choose two or three accepted contacts',403);
   if(!this.a.rate('calls:'+user,30,3600000))return bad('Call limit reached',429);
   if(this.busy(user)||(await this.a.current(user,'' )).busy)return bad('You are already on a call',409);
   if(this.busy(user))return bad('You are already on a call',409);
   const id=crypto.randomUUID();this.a.run('INSERT INTO group_calls VALUES(?,?,?,?,?)',id,user,body.video===true?1:0,now,now+LIFE);
   this.a.run("INSERT INTO group_members(room,user_id,inviter,status,device,invited,seen) VALUES(?,?,?,'accepted',?,?,?)",id,user,user,s.device_id,now,now);
   const result=await this.add(this.room(id),user,ids);
   if(!result.ok){this.a.run('DELETE FROM group_members WHERE room=?',id);this.a.run('DELETE FROM group_calls WHERE id=?',id)}
   return result;
  }
  const id=method==='GET'?new URL(req.url).searchParams.get('id'):body.id;
  const r=uuid(id)&&this.room(id),m=r&&this.member(id,user);
  if(!r||!m)return bad('Call unavailable',404);
  if(path==='/api/calls/status'){
   const p=this.person(m.inviter),active=r.expires>now&&['invited','accepted','joined'].includes(m.status);
   return ok({active,state:!active?'ended':m.status==='invited'?'ringing':m.status==='joined'?'connected':'accepted',mine:!m.device||m.device===s.device_id,video:!!r.video,incoming:user!==r.creator,username:p?.username||'',displayName:p?.displayName||'',group:true,left:active&&m.status==='invited'?Math.max(0,m.invited+RING-now):0,outcome:active?null:m.status});
  }
  if(path==='/api/calls/accept'&&method==='POST'){
   if(r.expires<=now||!['invited','accepted','joined'].includes(m.status))return bad('This call has ended.',410);
   if(m.device&&m.device!==s.device_id)return bad('Answered on another device.',409);
   if(m.status==='invited'){
    if(this.busy(user)||(await this.a.current(user,m.inviter)).busy)return bad('You are already on another call',409);
    const latest=this.member(id,user);if(latest.status!=='invited')return bad('Call already answered',409);
    this.a.run("UPDATE group_members SET status='accepted',device=?,seen=? WHERE room=? AND user_id=?",s.device_id,now,id,user);
    this.tell(id);this.a.background(this.a.notifyFcm(user,{type:'cancel',id,reason:'answered'},120,'',s.device_id));await this.a.schedule();
   }
   return ok({id,group:true,video:!!r.video});
  }
  if(path==='/api/calls/end'&&method==='POST'){
   if(m.device&&m.device!==s.device_id)return ok({ok:true,answered:true});
   this.leave(r,m,m.status==='invited'?'declined':'left');this.sweep();await this.a.schedule();return ok({ok:true});
  }
  const reserved=this.a.row('SELECT 1 FROM group_handoffs WHERE room=? AND user_id=? AND device=? AND expires>?',id,user,s.device_id,now);
  if(!['accepted','joined'].includes(m.status)||r.expires<=now||m.device!==s.device_id&&!(reserved&&path==='/api/groups/info'))return bad('Call unavailable',403);
  if(path==='/api/groups/info'&&method==='GET')return ok({id,video:!!r.video,mine:user,members:this.roster(id)});
  if(path==='/api/groups/invite'&&method==='POST'){if(m.status!=='joined')return bad('Join the call first',409);return this.add(r,user,body.ids)}
  return bad('Not found',404);
 }
 async internal(path,body){
  // These two come from the private call's own room, which already checked who is asking.
  if(path==='promote')return this.promote(body);
  if(path==='depart'){const r=this.room(body.room);if(r){this.leave(r,this.member(r.id,body.userId),'left');this.sweep();await this.a.schedule()}return ok({ok:true})}
  this.sweep();const s=await this.a.auth(body.token),r=this.room(body.room);
  if(!s||!r||!this.supported(s)||s.device_id!==body.deviceId||r.expires<=Date.now())return bad('Unauthorized',403);
  let m=this.member(r.id,s.user_id);if(!m||!['accepted','joined'].includes(m.status))return bad('Call unavailable',403);
  let transferred=false;
  if(m.device!==s.device_id){
   const handoff=path==='join'&&this.a.row('SELECT 1 FROM group_handoffs WHERE room=? AND user_id=? AND device=? AND expires>?',r.id,s.user_id,s.device_id,Date.now());
   if(!handoff)return bad('Call unavailable',403);
   this.a.run('UPDATE group_members SET device=? WHERE room=? AND user_id=?',s.device_id,r.id,s.user_id);
   this.a.run('DELETE FROM group_handoffs WHERE room=? AND user_id=?',r.id,s.user_id);transferred=true;
  }
  const now=Date.now();
  if(path==='leave'){this.leave(r,m,'left',now);this.sweep();await this.a.schedule();return ok({ok:true})}
  if(path==='connected'&&!m.joined)this.a.run('UPDATE group_members SET joined=? WHERE room=? AND user_id=?',now,r.id,s.user_id);
  this.a.run("UPDATE group_members SET status='joined',seen=? WHERE room=? AND user_id=?",now,r.id,s.user_id);
  await this.a.schedule();return ok({userId:s.user_id,deviceId:s.device_id,...this.person(s.user_id),video:!!r.video,transferred,...(path==='join'?{members:this.roster(r.id)}:{})});
 }
 missed(user){return this.a.row('SELECT COUNT(*) AS n FROM group_missed WHERE user_id=?',user).n}
 clearMissed(user,id){if(id)this.a.run('DELETE FROM group_missed WHERE user_id=? AND room=?',user,id);else this.a.run('DELETE FROM group_missed WHERE user_id=?',user)}
 history(id){const r=this.room(id);return r?{group:true,participants:this.members(id).map(m=>this.person(m.user_id)).filter(Boolean)}:{}}
}
