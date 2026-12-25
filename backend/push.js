// Standard Web Push (RFC 8291 + RFC 8292) with the platform's own crypto: no
// Firebase project, no paid service and no dependencies. Each browser hands us an
// address at its maker's push service; messages are encrypted for that browser.
const encoder=new TextEncoder();
const join=(...parts)=>{const out=new Uint8Array(parts.reduce((n,p)=>n+p.length,0));let i=0;for(const p of parts){out.set(p,i);i+=p.length}return out};
export const b64=bytes=>btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');
export function unb64(text){try{return Uint8Array.from(atob(text.replace(/-/g,'+').replace(/_/g,'/')),c=>c.charCodeAt(0))}catch{return new Uint8Array()}}
const EC={name:'ECDH',namedCurve:'P-256'},SIGN={name:'ECDSA',namedCurve:'P-256'};

// Only the browsers' own push services may be contacted, never an address a client made up.
const SERVICES=[/^fcm\.googleapis\.com$/,/^jmt\d+\.google\.com$/,/\.push\.apple\.com$/,/\.push\.services\.mozilla\.com$/,/\.notify\.windows\.com$/];
export function validSubscription(s){
  if(!s||typeof s.endpoint!=='string'||s.endpoint.length>1024||typeof s.p256dh!=='string'||typeof s.auth!=='string')return false;
  let url;try{url=new URL(s.endpoint)}catch{return false}
  if(url.protocol!=='https:'||url.port||url.username||url.password||!SERVICES.some(r=>r.test(url.hostname)))return false;
  const key=unb64(s.p256dh);
  return key.length===65&&key[0]===4&&unb64(s.auth).length===16;
}
export async function createKeys(){
  const pair=await crypto.subtle.generateKey(SIGN,true,['sign','verify']);
  return {publicKey:b64(await crypto.subtle.exportKey('raw',pair.publicKey)),privateKey:JSON.stringify(await crypto.subtle.exportKey('jwk',pair.privateKey))};
}
async function hkdf(secret,salt,info,length){
  const key=await crypto.subtle.importKey('raw',secret,'HKDF',false,['deriveBits']);
  return new Uint8Array(await crypto.subtle.deriveBits({name:'HKDF',hash:'SHA-256',salt,info},key,length*8));
}
// `fixed` lets the tests replay the example published in RFC 8291.
export async function encrypt(text,{p256dh,auth},fixed){
  const receiver=unb64(p256dh),salt=fixed?.salt||crypto.getRandomValues(new Uint8Array(16));
  const pair=fixed?.pair||await crypto.subtle.generateKey(EC,true,['deriveBits']);
  const sender=new Uint8Array(await crypto.subtle.exportKey('raw',pair.publicKey));
  const peer=await crypto.subtle.importKey('raw',receiver,EC,false,[]);
  const shared=new Uint8Array(await crypto.subtle.deriveBits({name:'ECDH',public:peer},pair.privateKey,256));
  const secret=await hkdf(shared,unb64(auth),join(encoder.encode('WebPush: info\0'),receiver,sender),32);
  const key=await hkdf(secret,salt,encoder.encode('Content-Encoding: aes128gcm\0'),16);
  const nonce=await hkdf(secret,salt,encoder.encode('Content-Encoding: nonce\0'),12);
  const aes=await crypto.subtle.importKey('raw',key,'AES-GCM',false,['encrypt']);
  const body=new Uint8Array(await crypto.subtle.encrypt({name:'AES-GCM',iv:nonce},aes,join(encoder.encode(text),new Uint8Array([2]))));
  return join(salt,new Uint8Array([0,0,16,0,sender.length]),sender,body);
}
export async function authorization(endpoint,keys,subject,now=Date.now()){
  const part=value=>b64(encoder.encode(JSON.stringify(value)));
  const text=part({typ:'JWT',alg:'ES256'})+'.'+part({aud:new URL(endpoint).origin,exp:Math.floor(now/1000)+12*3600,sub:subject});
  const key=await crypto.subtle.importKey('jwk',JSON.parse(keys.privateKey),SIGN,false,['sign']);
  const signature=await crypto.subtle.sign({name:'ECDSA',hash:'SHA-256'},key,encoder.encode(text));
  return 'vapid t='+text+'.'+b64(signature)+', k='+keys.publicKey;
}
// Returns the push service's status; 404 and 410 mean this browser no longer wants messages.
export async function sendPush(subscription,message,{keys,subject,ttl}){
  const response=await fetch(subscription.endpoint,{method:'POST',redirect:'manual',signal:AbortSignal.timeout(8000),
    headers:{Authorization:await authorization(subscription.endpoint,keys,subject),'Content-Encoding':'aes128gcm','Content-Type':'application/octet-stream',TTL:String(ttl),Urgency:'high'},
    body:await encrypt(JSON.stringify(message),subscription)});
  await response.body?.cancel().catch(()=>{});
  return response.status;
}
