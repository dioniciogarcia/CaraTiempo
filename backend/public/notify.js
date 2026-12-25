// Call notifications for this device: the browser's own Web Push, sent by our server.
const KEY='vr2.push';
const agent=navigator.userAgent;
const apple=/iPhone|iPad|iPod/.test(agent)||(/Macintosh/.test(agent)&&navigator.maxTouchPoints>1);
const installed=()=>matchMedia('(display-mode: standalone)').matches||navigator.standalone===true;
const supported='serviceWorker'in navigator&&'PushManager'in window&&'Notification'in window;
const wanted=()=>{try{return localStorage.getItem(KEY)==='true'}catch{return false}};
const want=on=>{try{localStorage.setItem(KEY,String(on))}catch{}};
// install: iPhone needs the Home Screen icon first. none: this browser cannot do it.
export function notifyState(){
 if(!supported)return apple&&!installed()?'install':'none';
 if(Notification.permission==='denied')return 'blocked';
 return Notification.permission==='granted'&&wanted()?'on':'off';
}
export function startWorker(){return 'serviceWorker'in navigator?navigator.serviceWorker.register('/sw.js').catch(()=>null):Promise.resolve(null)}
const bytes=text=>Uint8Array.from(atob(text.replace(/-/g,'+').replace(/_/g,'/')),c=>c.charCodeAt(0));
async function subscribe(api,lang){
 await startWorker();
 const {pushManager}=await navigator.serviceWorker.ready;
 const {key}=await api('push/key');
 const options={userVisibleOnly:true,applicationServerKey:bytes(key)};
 let sub=await pushManager.getSubscription();
 const used=sub?.options?.applicationServerKey;
 if(used&&String(new Uint8Array(used))!==String(options.applicationServerKey)){await sub.unsubscribe();sub=null}
 sub||=await pushManager.subscribe(options);
 const {endpoint,keys}=sub.toJSON();
 await api('push/subscribe',{endpoint,keys,lang});
}
// Must be the first thing a tap does: iPhone only shows the question during a tap.
export async function turnOn(api,lang){
 if(await Notification.requestPermission()!=='granted')return false;
 await subscribe(api,lang);want(true);return true;
}
export async function turnOff(api){
 want(false);await api('push/unsubscribe',{});
 const sub=await (await navigator.serviceWorker.ready).pushManager.getSubscription();await sub?.unsubscribe();
}
// Browsers may replace the address at any time, so confirm it whenever the app opens.
export async function keepOn(api,lang){if(notifyState()==='on')await subscribe(api,lang)}
export async function clearShown(){
 try{navigator.clearAppBadge?.().catch(()=>{});const reg=await navigator.serviceWorker?.getRegistration();for(const n of await reg?.getNotifications()||[])n.close()}catch{}
}

// Remove this browser's opt-in and local subscription even when logout cannot reach the server.
export async function forgetNotifications(){
 want(false);
 await clearShown();
 try{const reg=await navigator.serviceWorker?.getRegistration();const sub=await reg?.pushManager?.getSubscription();await sub?.unsubscribe()}catch{}
}
