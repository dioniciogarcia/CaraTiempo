import assert from 'node:assert/strict';
import {Room,LEASE_MS,PENDING_MS} from '../worker.js';
const clients=[];const room=new Room({getWebSockets:()=>clients},{ROOM_PASSWORD:'test'});
const ids=['00000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000002','00000000-0000-4000-8000-000000000003'];
function socket(){
 let a={state:'new',ip:'127.0.0.1',lastSeen:Date.now()};
 const s={readyState:1,messages:[],serializeAttachment(x){a=structuredClone(x)},deserializeAttachment(){return a},send(m){this.messages.push(JSON.parse(m))},close(code,reason){this.code=code;this.reason=reason;/* deliberately defer readyState change to model ghost socket */}};
 clients.push(s);return s
}
const join=(s,id,reset=false,password='test')=>room.webSocketMessage(s,JSON.stringify({type:'join',password,deviceId:id,reset,mode:'auto'}));
const a=socket(),b=socket(),c=socket();
await join(a,ids[0]);await join(b,ids[1]);assert.equal(room.peers().length,2);
await join(c,ids[2]);assert.equal(c.messages.at(-1).code,'full');assert.equal(room.peers().length,2);
// A reconnect from the same browser supersedes its old session; stale close callback must not break the new pair.
const a2=socket();await join(a2,ids[0]);assert.equal(a.messages.at(-1).code,'replaced');assert.equal(a.code,4001);assert.equal(room.peers().length,2);
const newPair=a2.deserializeAttachment().pair;room.webSocketClose(a);assert.equal(b.deserializeAttachment().pair,newPair);
// Fresh heartbeat protects live participant when another participant is stale.
b.serializeAttachment({...b.deserializeAttachment(),lastSeen:Date.now()-LEASE_MS-1});
await room.webSocketMessage(a2,JSON.stringify({type:'ping'}));
const c2=socket();await join(c2,ids[2]);assert.equal(b.messages.at(-1).code,'expired');assert.equal(b.code,4002);assert.equal(room.peers().length,2);assert.equal(c2.deserializeAttachment().state,'ready');
// Wrong password cannot reset the room.
const intruder=socket();await join(intruder,ids[1],true,'wrong');assert.equal(intruder.messages.at(-1).code,'password');assert.equal(room.peers().length,2);
// Explicit authorized reset clears both seats even if both are healthy and sockets never close.
const reset=socket();await join(reset,ids[1],true);assert.equal(a2.messages.at(-1).code,'replaced');assert.equal(c2.messages.at(-1).code,'replaced');assert.equal(room.peers().length,1);
const d=socket();await join(d,ids[2]);assert.equal(room.peers().length,2);
await room.webSocketMessage(d,JSON.stringify({type:'leave'}));assert.equal(room.peers().length,1);
const e=socket();await join(e,ids[0]);assert.equal(room.peers().length,2);
const pair=e.deserializeAttachment().pair;room.webSocketClose(d);assert.equal(reset.deserializeAttachment().pair,pair);
// Old version seat with no heartbeat is reclaimed when a third authenticated client tries to join.
e.serializeAttachment({state:'ready',mode:'auto',pair});const legacyRecovery=socket();await join(legacyRecovery,ids[2]);assert.equal(e.messages.at(-1).code,'expired');assert.equal(room.peers().length,2);
// Abandoned, unauthenticated socket can be swept before capacity check.
const abandoned=socket();abandoned.serializeAttachment({state:'new',ip:'x',lastSeen:Date.now()-PENDING_MS-5});room.sweepUnjoined();assert.equal(abandoned.deserializeAttachment().state,'closed');
console.log('Room lease tests passed: stale seats, duplicate same-browser join, live room limit, explicit authenticated reset, immediate leave, stale close callback, old-version seat.');
