// FCM HTTP v1. Only the Worker holds a service-account key.
import {b64} from './push.js';
const bytes=s=>new TextEncoder().encode(s);
const part=x=>b64(bytes(JSON.stringify(x)));
export const validFcmToken=t=>typeof t==='string'&&t.length>=20&&t.length<=4096&&/^[A-Za-z0-9:_-]+$/.test(t);
export class Fcm {
  constructor(secret){this.secret=secret;this.cached=null;this.pending=null}
  async access(){
    if(this.cached&&this.cached.until>Date.now()+60000)return this.cached.token;
    if(!this.pending)this.pending=this.exchange().finally(()=>{this.pending=null});
    return this.pending;
  }
  async exchange(){
    const s=JSON.parse(this.secret);
    if(!/^[a-z0-9][a-z0-9-]{2,62}$/.test(s.project_id)||!s.client_email||!s.private_key)throw Error('Invalid FCM configuration');
    const now=Math.floor(Date.now()/1000);
    const jwt=part({alg:'RS256',typ:'JWT'})+'.'+part({iss:s.client_email,scope:'https://www.googleapis.com/auth/firebase.messaging',aud:'https://oauth2.googleapis.com/token',iat:now,exp:now+3600});
    const key=await crypto.subtle.importKey('pkcs8',Uint8Array.from(atob(s.private_key.replace(/-----[^-]+-----|\s/g,'')),c=>c.charCodeAt(0)),{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'},false,['sign']);
    const signature=await crypto.subtle.sign('RSASSA-PKCS1-v1_5',key,bytes(jwt));
    const response=await fetch('https://oauth2.googleapis.com/token',{method:'POST',redirect:'error',signal:AbortSignal.timeout(8000),body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion:jwt+'.'+b64(signature)})});
    if(!response.ok)throw Error('FCM authorization failed');
    const result=await response.json();
    if(typeof result.access_token!=='string')throw Error('Missing FCM access token');
    this.project=s.project_id;this.cached={token:result.access_token,until:Date.now()+Math.min(3600,Number(result.expires_in)||3600)*1000};
    return this.cached.token;
  }
  async send(sub,data,ttl=30){
    const access=await this.access();
    const payload={message:{token:sub.token,data:Object.fromEntries(Object.entries({...data,binding:sub.hash}).map(([k,v])=>[k,String(v)])),android:{priority:data.type==='cancel'?'NORMAL':'HIGH',ttl:ttl+'s'}}};
    const response=await fetch('https://fcm.googleapis.com/v1/projects/'+this.project+'/messages:send',{method:'POST',redirect:'error',signal:AbortSignal.timeout(8000),headers:{Authorization:'Bearer '+access,'Content-Type':'application/json'},body:JSON.stringify(payload)});
    if(response.ok){await response.body?.cancel();return 'ok'}
    if(response.status===401)this.cached=null;
    const result=await response.json().catch(()=>({}));
    if(result.error?.details?.some(d=>d.errorCode==='UNREGISTERED'))return 'gone';
    return 'failed';
  }
}
