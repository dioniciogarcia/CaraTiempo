import {PHOTO_MAX} from './accounts.js';
import {GroupSignal} from './group-signal.js';
export {Accounts} from './accounts.js';
const STUN = [{urls:['stun:stun.cloudflare.com:3478']}];
const MODES = new Set(['auto','direct','relay']);
export const LEASE_MS=65000, PENDING_MS=20000;
const INVITE_MS=30*60*1000, INVITE_SESSION_MS=12*60*60*1000;
const digest=async token=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(token))),v=>v.toString(16).padStart(2,'0')).join('');
const newToken=()=>Array.from(crypto.getRandomValues(new Uint8Array(32)),v=>v.toString(16).padStart(2,'0')).join('');
const deviceIdOf=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x)?x.toLowerCase():null;
export default {
  async fetch(req,env) {
    const url = new URL(req.url);
    if(url.pathname.startsWith('/api/')){
      if(req.headers.get('Origin')&&req.headers.get('Origin')!==url.origin)return new Response('Forbidden',{status:403});
      if(Number(req.headers.get('Content-Length')||0)>(url.pathname==='/api/photo'?PHOTO_MAX:8192))return new Response('Too large',{status:413});
      return env.ACCOUNTS.get(env.ACCOUNTS.idFromName('directory')).fetch(req);
    }
    if(url.pathname==='/socket') return env.ROOM.get(env.ROOM.idFromName('private')).fetch(req);
    const group=url.pathname.match(/^\/group-socket\/([a-f0-9-]{36})$/);
    if(group&&deviceIdOf(group[1]))return env.ROOM.get(env.ROOM.idFromName('group:'+group[1])).fetch(req);
    const match=url.pathname.match(/^\/socket\/([a-f0-9-]{36})$/);
    if(match&&deviceIdOf(match[1]))return env.ROOM.get(env.ROOM.idFromName('account:'+match[1])).fetch(req);
    return env.ASSETS.fetch(req);
  }
};
export class Room {
  constructor(ctx,env){this.ctx=ctx;this.env=env;this.failed=new Map()}
  async fetch(req){
    const group=new URL(req.url).pathname.match(/^\/group-socket\/([a-f0-9-]{36})$/);
    if(group&&deviceIdOf(group[1]))return new GroupSignal(this.ctx,this.env).fetch(req,group[1]);
    if(new URL(req.url).pathname==='/internal/finish'&&req.method==='POST'){
      // The reason lets a waiting caller see "Declined" or "No answer"; older apps only read the code.
      const reason=(await req.json().catch(()=>({}))).reason;
      this.accountEnded=true;await this.ctx.storage?.put('ended',true);for(const p of this.occupied())this.evict(p,'ended',reason);return new Response('OK');
    }
    if(new URL(req.url).pathname==='/internal/roster'&&req.method==='POST'){
      new GroupSignal(this.ctx,this.env).roster((await req.json()).members);return new Response('OK');
    }
    if(new URL(req.url).pathname==='/internal/live'&&req.method==='POST'){
      const now=Date.now();
      return Response.json({users:[...new Set(this.occupied().map(p=>p.deserializeAttachment()).filter(a=>a.principal&&now-a.lastSeen<=LEASE_MS).map(a=>a.principal))]});
    }
    if(req.headers.get('Upgrade')?.toLowerCase()!=='websocket') return new Response('WebSocket required',{status:426});
    const roomId=deviceIdOf(new URL(req.url).pathname.slice('/socket/'.length));
    if(roomId&&(this.accountEnded||await this.ctx.storage?.get('ended')))return new Response('Call ended',{status:410});
    if(!roomId&&!this.env.ROOM_PASSWORD) return new Response('Room not configured',{status:503});
    const origin=req.headers.get('Origin');
    if(origin && origin!==new URL(req.url).origin) return new Response('Forbidden',{status:403});
    const ip=req.headers.get('CF-Connecting-IP')||'unknown';
    this.sweepUnjoined();
    if(this.all().length>=16) return new Response('Busy',{status:503});
    const [client,server]=Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({state:'new',ip,lastSeen:Date.now(),roomId});
    return new Response(null,{status:101,webSocket:client});
  }
  all(){return this.ctx.getWebSockets().filter(s=>s.readyState===1&&s.deserializeAttachment()?.state!=='closed')}
  occupied(except){return this.all().filter(s=>s!==except&&['pending','ready'].includes(s.deserializeAttachment()?.state))}
  sweepUnjoined(){const now=Date.now();for(const p of this.all()){const a=p.deserializeAttachment();if(a?.state==='new'&&(!Number.isFinite(a.lastSeen)||now-a.lastSeen>PENDING_MS))this.evict(p,'expired')}}
  sweepSeats(except){const now=Date.now();for(const p of this.occupied(except)){const a=p.deserializeAttachment();const ttl=a.state==='pending'?PENDING_MS:LEASE_MS;if(!Number.isFinite(a.lastSeen)||now-a.lastSeen>ttl)this.evict(p,'expired')}}
  peers(){return this.all().filter(s=>s.deserializeAttachment()?.state==='ready')}
  send(s,m){try{s.send(JSON.stringify(m))}catch{}}
  reject(s,code){this.send(s,{type:'error',code});this.detach(s);try{s.close(1008,code)}catch{}}
  // `hold` is for a connection that dropped or is being replaced by the same device. When both apps can
  // resume, the other side keeps the pair and its media: 'away' instead of 'left'.
  detach(s,hold=false,quiet=false){
    const a=s.deserializeAttachment(),held=p=>hold&&a?.v===2&&p.deserializeAttachment()?.v===2;
    // Release the seat synchronously, before close delivery or an async operation.
    try{s.serializeAttachment({state:'closed'})}catch{}
    if(a?.inviteHash){
      for(const p of this.occupied(s))if(p.deserializeAttachment()?.guestOf===a.inviteHash&&!held(p))this.evict(p,'inviteEnded');
    }
    if(a?.state==='ready'&&a.pair){
      for(const p of this.peers())if(p!==s&&p.deserializeAttachment()?.pair===a.pair){
        if(held(p)){if(!quiet)this.send(p,{type:'away',pair:a.pair});continue}
        p.serializeAttachment({...p.deserializeAttachment(),pair:null});this.send(p,{type:'left',pair:a.pair});
      }
    }
  }
  account(path,room,more={}){return this.env.ACCOUNTS.get(this.env.ACCOUNTS.idFromName('directory')).fetch('https://internal/internal/'+path,{method:'POST',body:JSON.stringify({room,...more})})}
  // Recents counts from the first moment both people could hear each other.
  async connected(room){
    if(this.reported)return;
    this.reported=true;
    try{if(await this.ctx.storage?.get('connected'))return;await this.account('connected',room);await this.ctx.storage?.put('connected',true)}catch{this.reported=false}
  }
  evict(s,code,reason,hold=false){
    this.send(s,typeof reason==='string'?{type:'error',code,reason}:{type:'error',code});this.detach(s,hold,hold);
    try{s.close(code==='replaced'?4001:4002,code)}catch{}
  }
  async ice(mode){
    if(mode==='direct'||!this.env.TURN_KEY_ID||!this.env.TURN_API_TOKEN)return STUN;
    try{
      const r=await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${this.env.TURN_KEY_ID}/credentials/generate-ice-servers`,{
        method:'POST',headers:{Authorization:`Bearer ${this.env.TURN_API_TOKEN}`,'Content-Type':'application/json'},
        body:JSON.stringify({ttl:86400}),signal:AbortSignal.timeout(6000)
      });
      if(r.ok){const a=(await r.json()).iceServers;if(Array.isArray(a)&&a.length)return a}
    }catch{}
    return STUN;
  }
  async webSocketMessage(s,raw){
    if(s.deserializeAttachment()?.state?.startsWith('group-'))return new GroupSignal(this.ctx,this.env).message(s,raw);
    if(typeof raw!=='string'||raw.length>65536){s.close(1009,'Invalid message');return}
    let m;try{m=JSON.parse(raw)}catch{return}if(!m||typeof m!=='object')return;
    let a=s.deserializeAttachment();if(!a)return;
    if(a.state==='new'){
      const now=Date.now();
      for(const [ip,v] of this.failed)if(v.until<now)this.failed.delete(ip);
      const f=this.failed.get(a.ip);
      if(f?.count>=8)return this.reject(s,'rate');
      let deviceId=deviceIdOf(m.deviceId),principal=null;
      if(a.roomId){
        if(this.accountEnded||await this.ctx.storage?.get('ended'))return this.reject(s,'ended');
        if(m.type!=='join'||!deviceId||typeof m.accountToken!=='string')return this.reject(s,'account');
        const verified=await this.env.ACCOUNTS.get(this.env.ACCOUNTS.idFromName('directory')).fetch('https://internal/internal/authorize',{method:'POST',body:JSON.stringify({room:a.roomId,token:m.accountToken,deviceId})});
        if(s.deserializeAttachment()?.state!=='new')return;
        if(!verified.ok)return this.reject(s,verified.status===409?'deviceBusy':'account');
        const account=await verified.json();if(s.deserializeAttachment()?.state!=='new')return;
        if(this.accountEnded)return this.reject(s,'ended');
        principal=account.userId;deviceId=account.deviceId;
        for(const p of this.occupied(s)){
          const old=p.deserializeAttachment();
          if(old.principal===principal&&old.deviceId!==deviceId){if(!account.transferred)return this.reject(s,'deviceBusy');this.evict(p,'replaced');}
        }
      }
      const passwordOK=!!principal||(!a.roomId&&m.type==='join'&&typeof m.password==='string'&&m.password===this.env.ROOM_PASSWORD);
      let guestOf=null,owner=null;
      if(!passwordOK&&m.type==='join'&&deviceId&&typeof m.invite==='string'&&/^[a-f0-9]{64}$/.test(m.invite)){
        guestOf=await digest(m.invite);
        if(s.deserializeAttachment()?.state!=='new')return;
        owner=this.peers().find(p=>{
          const o=p.deserializeAttachment();
          return o.inviteHash===guestOf&&o.deviceId!==deviceId&&
            (o.guestDevice?o.guestDevice===deviceId&&now<o.inviteSessionUntil:now<o.inviteExpires);
        });
        if(!owner)return this.reject(s,'invite');
      }else if(!passwordOK){
        if(this.failed.size<2048||f)this.failed.set(a.ip,{count:(f?.count||0)+1,until:now+60000});
        return this.reject(s,'password');
      }
      const v=m.v===2?2:1,groups=v===2&&m.groups===true,resume=v===2?deviceIdOf(m.pair):null;
      if(!a.roomId&&passwordOK&&m.reset===true)for(const p of this.occupied(s))this.evict(p,'replaced');
      if(deviceId)for(const p of this.occupied(s)){
        const old=p.deserializeAttachment();
        if(old.deviceId===deviceId&&(a.roomId?old.principal===principal:(passwordOK?!old.guestOf:old.guestOf===guestOf)))this.evict(p,'replaced',undefined,!!resume&&old.pair===resume);
      }
      if(this.occupied(s).length>=2)this.sweepSeats(s);
      if(owner&&owner.deserializeAttachment()?.state!=='ready')return this.reject(s,'invite');
      if(this.occupied(s).length>=2)return this.reject(s,'full');
      if(owner){
        const o=owner.deserializeAttachment();
        if(o.guestDevice&&o.guestDevice!==deviceId)return this.reject(s,'invite');
        owner.serializeAttachment({...o,guestDevice:deviceId});
      }
      const mode=MODES.has(m.mode)?m.mode:'auto';
      s.serializeAttachment({...a,state:'pending',mode,deviceId,guestOf,principal,lastSeen:now});
      const iceServers=await this.ice(mode);
      if(s.readyState!==1||s.deserializeAttachment()?.state!=='pending')return;
      if(a.roomId&&this.accountEnded)return this.reject(s,'ended');
      const relay=iceServers.some(x=>[x.urls].flat().some(u=>typeof u==='string'&&/^turns?:/.test(u)));
      if(mode==='relay'&&!relay)return this.reject(s,'relay');
      if(owner&&owner.deserializeAttachment()?.state!=='ready')return this.reject(s,'inviteEnded');
      const other=this.peers()[0];
      const otherMode=other?.deserializeAttachment()?.mode;
      if((mode==='relay'&&otherMode==='direct')||(mode==='direct'&&otherMode==='relay'))return this.reject(s,'conflict');
      a={state:'ready',mode,pair:null,want:resume,deviceId,guestOf,roomId:a.roomId,principal,v,groups,lastSeen:Date.now()};s.serializeAttachment(a);
      this.send(s,{type:'joined',iceServers,relay});
      if(other){
        const direct=mode==='direct'||otherMode==='direct',o=other.deserializeAttachment();
        // Both still hold the same media connection: carry on with it instead of building a new one.
        const same=!!resume&&o.v===2&&(o.pair||o.want)===resume,pair=same?resume:crypto.randomUUID();
        const upgrade=!!a.roomId&&groups&&!!o.groups;
        // Someone who made an invitation and came back still owns it.
        const owned=!a.roomId&&!guestOf&&o.guestOf?{inviteHash:o.guestOf,inviteExpires:0,inviteSessionUntil:Date.now()+INVITE_SESSION_MS,guestDevice:o.deviceId}:{};
        other.serializeAttachment({...o,pair,want:null});
        s.serializeAttachment({...a,...owned,pair,want:null});
        // Contact calls also say who the other person is, so that nobody is offered twice when adding people.
        this.send(other,{type:same?'resumed':'ready',offer:true,pair,direct,upgrade,...(principal?{peer:principal}:{})});
        this.send(s,{type:same?'resumed':'ready',offer:false,pair,direct,upgrade,...(o.principal?{peer:o.principal}:{})});
      }
      return;
    }
    if(a.state!=='ready')return;
    if(m.type==='invite'){
      if(a.roomId||a.guestOf||!a.deviceId||this.occupied(s).length)return this.send(s,{type:'inviteError',code:'busy'});
      const token=newToken(),hash=await digest(token);
      a=s.deserializeAttachment();
      if(a?.state!=='ready'||a.guestOf||this.occupied(s).length)return this.send(s,{type:'inviteError',code:'busy'});
      const expires=Date.now()+INVITE_MS;
      s.serializeAttachment({...a,inviteHash:hash,inviteExpires:expires,inviteSessionUntil:Date.now()+INVITE_SESSION_MS,guestDevice:null,lastSeen:Date.now()});
      this.send(s,{type:'invited',token,expires});return;
    }
    if(m.type==='promote'&&a.roomId){
      if(this.promoting)return this.send(s,{type:'promoteError',error:'Someone is already being added.'});
      this.promoting=this.promote(s,a,m).finally(()=>{this.promoting=null});
      return this.promoting;
    }
    if(m.type==='leave'){
      // Hanging up while the call was turning into a group leaves the group too.
      if(this.promoting){await this.promoting.catch(()=>{});if(this.promoted)await this.account('group/depart',a.roomId,{userId:a.principal}).catch(()=>{});if(s.readyState!==1||s.deserializeAttachment()?.state!=='ready')return}
      this.detach(s);try{s.close(1000,'left')}catch{}
      if(a.roomId){
        this.accountEnded=true;await this.ctx.storage?.put('ended',true);
        for(const p of this.occupied())this.evict(p,'ended');
        await this.account('finish',a.roomId);
      }
      return;
    }
    // Keep the lease in the hibernatable socket attachment, not process memory.
    if(['ping','offer','answer','ice','restart','media'].includes(m.type)){
      a={...a,lastSeen:Date.now()};s.serializeAttachment(a);
    }
    if(m.type==='ping'){this.send(s,{type:'pong'});return}
    if(m.type==='restart'&&a.pair===m.pair){
      const other=this.peers().find(p=>p!==s&&p.deserializeAttachment()?.pair===a.pair);
      if(!other)return;
      const o=other.deserializeAttachment();
      if(m.ice===true&&a.v===2&&o.v===2){
        // New network paths for the same media connection. If both ask at once, the first one leads.
        if(Date.now()-(o.restartAt||0)<3000)return;
        s.serializeAttachment({...a,restartAt:Date.now()});
        this.send(other,{type:'restart',pair:a.pair,offer:false});this.send(s,{type:'restart',pair:a.pair,offer:true});return;
      }
      const pair=crypto.randomUUID();
      s.serializeAttachment({...a,pair});other.serializeAttachment({...other.deserializeAttachment(),pair});
      const direct=a.mode==='direct'||other.deserializeAttachment()?.mode==='direct';
      const upgrade=!!a.roomId&&!!a.groups&&!!o.groups;
      this.send(s,{type:'ready',offer:true,pair,direct,upgrade,...(o.principal?{peer:o.principal}:{})});this.send(other,{type:'ready',offer:false,pair,direct,upgrade,...(a.principal?{peer:a.principal}:{})});return;
    }
    if((['offer','answer','ice'].includes(m.type)||(m.type==='media'&&typeof m.camera==='boolean'))&&a.pair&&m.pair===a.pair){
      for(const p of this.peers())if(p!==s&&p.deserializeAttachment()?.pair===a.pair)this.send(p,m);
      // Every app announces its camera state as soon as audio and video connect.
      if(m.type==='media'&&a.roomId)await this.connected(a.roomId);
    }
  }
  // Turns this private call into a group with the same id. Both phones keep the connection they already have.
  async promote(s,a,m){
    const fail=error=>this.send(s,{type:'promoteError',error});
    const other=this.peers().find(p=>p!==s&&p.deserializeAttachment()?.pair===a.pair);
    if(!a.pair||!other)return fail('Wait until you are both connected.');
    if(!a.groups||!other.deserializeAttachment().groups)return fail('Both of you need the latest phone app or the website. Watches and TVs can only do one-to-one calls.');
    let made;
    try{
      const r=await this.account('group/promote',a.roomId,{userId:a.principal,ids:m.ids,video:m.video===true});
      made=await r.json();if(!r.ok)return fail(made.error||'Could not add people. Try again.');
    }catch{return fail('Could not add people. Try again.')}
    this.accountEnded=this.promoted=true;await this.ctx.storage?.put('ended',true);
    for(const p of this.occupied()){
      const x=p.deserializeAttachment();
      this.send(p,{type:'promoted',id:a.roomId,video:made.video,pair:a.pair,self:made.people[x.principal],peer:Object.values(made.people).find(u=>u.id!==x.principal),by:a.principal});
      p.serializeAttachment({state:'closed'});try{p.close(1000,'promoted')}catch{}
    }
  }
  async webSocketClose(s){
    if(s.deserializeAttachment()?.state?.startsWith('group-'))return new GroupSignal(this.ctx,this.env).dropped(s);
    const a=s.deserializeAttachment();
    this.detach(s,true);try{s.close()}catch{}
    if(a?.roomId&&a.state==='ready'&&!this.accountEnded)await this.account('idle',a.roomId,{empty:!this.occupied(s).length}).catch(()=>{});
  }
  webSocketError(s){return this.webSocketClose(s)}
}
