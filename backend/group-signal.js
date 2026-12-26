// Mesh signaling: each socket is one authorized device. No media is relayed.
// Version 2 clients keep their media connection when only this socket drops, so they are told that
// someone is "away" instead of "left", and they can restart ICE inside the same session.
const LEASE=65_000;
const uuid=x=>typeof x==='string'&&/^[0-9a-f-]{36}$/i.test(x);
export class GroupSignal {
 constructor(ctx,env){this.ctx=ctx;this.env=env}
 peers(){return this.ctx.getWebSockets().filter(s=>s.readyState===1&&s.deserializeAttachment()?.state==='group-ready')}
 send(s,m){try{s.send(JSON.stringify(m))}catch{}}
 gone(s,code,hold=false){
  const a=s.deserializeAttachment();s.serializeAttachment({state:'group-closed'});
  if(a?.state==='group-ready')for(const p of this.peers())this.send(p,{type:hold&&a.v===2&&p.deserializeAttachment()?.v===2?'away':'left',id:a.userId});
  try{s.close(code?4002:1000,code||'left')}catch{}
 }
 // The connection dropped without a goodbye.
 dropped(s){return this.gone(s,null,true)}
 reject(s,code){this.send(s,{type:'error',code});this.gone(s,code)}
 async auth(a,m,action){const res=await this.env.ACCOUNTS.get(this.env.ACCOUNTS.idFromName('directory')).fetch('https://internal/internal/group/'+action,{method:'POST',body:JSON.stringify({room:a.roomId,token:m.token,deviceId:m.deviceId})});return res.ok?res.json():null}
 // Who was invited, who declined and who did not answer. Sent once when it changes; nobody has to ask.
 roster(members){for(const p of this.peers())if(p.deserializeAttachment().v===2)this.send(p,{type:'roster',members})}
 async fetch(req,id){
  if(req.headers.get('Upgrade')?.toLowerCase()!=='websocket')return new Response('WebSocket required',{status:426});
  if(req.headers.get('Origin')&&req.headers.get('Origin')!==new URL(req.url).origin)return new Response('Forbidden',{status:403});
  const now=Date.now();for(const p of this.ctx.getWebSockets()){const a=p.deserializeAttachment();if(now-(a?.seen||0)>LEASE)this.gone(p,'expired',true)}
  if(this.ctx.getWebSockets().filter(s=>s.readyState===1).length>=12)return new Response('Busy',{status:503});
  const [client,server]=Object.values(new WebSocketPair());this.ctx.acceptWebSocket(server);server.serializeAttachment({state:'group-new',roomId:id,seen:now});return new Response(null,{status:101,webSocket:client});
 }
 identity(a){return {id:a.userId,username:a.username,displayName:a.displayName,v:a.v||1}}
 async message(s,raw){
  if(typeof raw!=='string'||raw.length>65536)return this.reject(s,'invalid');
  let m;try{m=JSON.parse(raw)}catch{return}if(!m||typeof m!=='object')return;
  let a=s.deserializeAttachment();if(!a)return;
  if(a.state==='group-new'){
   if(m.type!=='join')return this.reject(s,'account');
   s.serializeAttachment({...a,state:'group-auth'});
   const found=await this.auth(a,m,'join').catch(()=>null);
   if(s.deserializeAttachment()?.state!=='group-auth'||s.readyState!==1)return;
   if(!found)return this.reject(s,'account');
   const {members,...user}=found,v=m.v===2?2:1;
   for(const p of this.peers()){
    const old=p.deserializeAttachment();
    if(Date.now()-old.seen>LEASE)this.gone(p,'expired',true);
    else if(old.userId===user.userId){
     if(old.deviceId!==user.deviceId&&!user.transferred)return this.reject(s,'deviceBusy');
     this.send(p,{type:'error',code:user.transferred?'transferred':'replaced'});
     // The same device coming back keeps its media; moving to another device starts it again.
     this.gone(p,user.transferred?'transferred':'replaced',!user.transferred&&v===2);
    }
   }
   const others=this.peers();if(others.length>=4)return this.reject(s,'full');
   a={...a,...user,v,state:'group-ready',seen:Date.now()};s.serializeAttachment(a);
   this.send(s,{type:'joined',self:this.identity(a),video:a.video,members,peers:others.map(p=>this.identity(p.deserializeAttachment())),iceServers:[{urls:['stun:stun.cloudflare.com:3478']}]});
   for(const p of others)this.send(p,{type:'peer',peer:this.identity(a)});return;
  }
  if(a.state!=='group-ready')return;
  if(['ping','leave','connected'].includes(m.type)){
   if(m.deviceId!==a.deviceId)return this.reject(s,'account');
   const user=await this.auth(a,m,m.type==='ping'?'authorize':m.type).catch(()=>null);
   if(s.deserializeAttachment()?.state!=='group-ready')return;
   if(!user||user.userId!==a.userId){this.gone(s,m.type==='leave'?null:'ended');return}
   if(m.type==='leave'){this.gone(s);return}
   const updated={...a,seen:Date.now(),displayName:user.displayName};s.serializeAttachment(updated);
   if(updated.displayName!==a.displayName)for(const p of this.peers())this.send(p,{type:'profile',peer:this.identity(updated)});
   this.send(s,{type:'pong'});return;
  }
  const session=uuid(m.session)?m.session:undefined;
  if(!['offer','answer','ice','media','resume','renew','restart'].includes(m.type))return;
  const target=this.peers().find(p=>p!==s&&p.deserializeAttachment()?.userId===m.to);
  if(!target)return;
  if(['resume','renew','restart'].includes(m.type)){
   if(a.v===2&&target.deserializeAttachment().v===2&&session)this.send(target,{type:m.type,from:a.userId,session});
   return;
  }
  if(m.type==='offer'||m.type==='answer'){
   if(m.sdp?.type!==m.type||typeof m.sdp.sdp!=='string'||m.sdp.sdp.length>60000)return;
  }else if(m.type==='ice'&&(!m.candidate||typeof m.candidate.candidate!=='string'))return;
  else if(m.type==='media'&&typeof m.camera!=='boolean')return;
  this.send(target,{type:m.type,from:a.userId,session,sdp:m.sdp,candidate:m.candidate,camera:m.camera});
 }
}
