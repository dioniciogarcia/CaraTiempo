// FCM HTTP v1. Only the Worker holds a service-account key.
import {b64} from './push.js';
const bytes=s=>new TextEncoder().encode(s);
const part=x=>b64(bytes(JSON.stringify(x)));
export const validFcmToken=t=>typeof t==='string'&&t.length>=20&&t.length<=4096&&/^[A-Za-z0-9:_-]+$/.test(t);
// Do not pass Google's raw error response (or a credential) to a client or log.
export const fcmErrorMessage=code=>({
  unconfigured:'FCM_SERVICE_ACCOUNT is missing on Cloudflare.',
  config:'FCM_SERVICE_ACCOUNT is not a valid service-account JSON/private key.',
  oauth:'Google rejected the Cloudflare service-account credential. Check the key is active.',
  disabled:'Firebase Cloud Messaging API (HTTP v1) is disabled in Google Cloud.',
  permission:'Firebase denied permission to send. Check the service account has Firebase Cloud Messaging API Admin.',
  mismatch:'Firebase project mismatch. Check the Android configuration and Cloudflare service account belong to the same project.',
  gone:'This device notification token has expired. Reopen CaraTiempo to register again.',
  unavailable:'Firebase is temporarily unavailable. Try again.',
  failed:'Firebase rejected the message. Check the FCM configuration.'
}[code]||'Firebase delivery failed.');
class FcmError extends Error{constructor(code){super(code);this.code=code}}
export class Fcm {
  constructor(secret){this.secret=secret;this.cached=null;this.pending=null}
  async access(){
    if(this.cached&&this.cached.until>Date.now()+60000)return this.cached.token;
    if(!this.pending)this.pending=this.exchange().finally(()=>{this.pending=null});
    return this.pending;
  }
  async exchange(){
    let s;try{s=JSON.parse(this.secret)}catch{throw new FcmError('config')}
    if(!s||!/^[a-z0-9][a-z0-9-]{2,62}$/.test(s.project_id)||typeof s.client_email!=='string'||typeof s.private_key!=='string')throw new FcmError('config');
    const now=Math.floor(Date.now()/1000);
    const jwt=part({alg:'RS256',typ:'JWT'})+'.'+part({iss:s.client_email,scope:'https://www.googleapis.com/auth/firebase.messaging',aud:'https://oauth2.googleapis.com/token',iat:now,exp:now+3600});
    let key;try{key=await crypto.subtle.importKey('pkcs8',Uint8Array.from(atob(s.private_key.replace(/-----[^-]+-----|\s/g,'')),c=>c.charCodeAt(0)),{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'},false,['sign'])}catch{throw new FcmError('config')}
    const signature=await crypto.subtle.sign('RSASSA-PKCS1-v1_5',key,bytes(jwt));
    const response=await fetch('https://oauth2.googleapis.com/token',{method:'POST',redirect:'error',signal:AbortSignal.timeout(8000),body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion:jwt+'.'+b64(signature)})});
    if(!response.ok)throw new FcmError(response.status>=500?'unavailable':'oauth');
    const result=await response.json();
    if(typeof result.access_token!=='string')throw new FcmError('oauth');
    this.project=s.project_id;this.cached={token:result.access_token,until:Date.now()+Math.min(3600,Number(result.expires_in)||3600)*1000};
    return this.cached.token;
  }
  async send(sub,data,ttl=30){
    let access;try{access=await this.access()}catch(e){return e instanceof FcmError?e.code:'unavailable'}
    const payload={message:{token:sub.token,data:Object.fromEntries(Object.entries({...data,binding:sub.hash}).map(([k,v])=>[k,String(v)])),android:{priority:data.type==='cancel'?'NORMAL':'HIGH',ttl:ttl+'s'}}};
    const response=await fetch('https://fcm.googleapis.com/v1/projects/'+this.project+'/messages:send',{method:'POST',redirect:'error',signal:AbortSignal.timeout(8000),headers:{Authorization:'Bearer '+access,'Content-Type':'application/json'},body:JSON.stringify(payload)});
    if(response.ok){await response.body?.cancel();return 'ok'}
    if(response.status===401)this.cached=null;
    const result=await response.json().catch(()=>({}));
    const details=Array.isArray(result.error?.details)?result.error.details:[];
    if(details.some(d=>d.errorCode==='UNREGISTERED'))return 'gone';
    if(details.some(d=>d.errorCode==='SENDER_ID_MISMATCH'))return 'mismatch';
    if(details.some(d=>d.reason==='SERVICE_DISABLED'))return 'disabled';
    if(response.status===403)return 'permission';
    if(response.status===401)return 'oauth';
    if(response.status>=500||response.status===429)return 'unavailable';
    return 'failed';
  }
}
