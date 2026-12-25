import assert from 'node:assert/strict';
import {Room} from '../worker.js';
const clients=[];
const room=new Room({getWebSockets:()=>clients},{ROOM_PASSWORD:'test-secret'});
function socket(ip='127.0.0.1'){
 let attachment={state:'new',ip};
 const s={readyState:1,messages:[],serializeAttachment(a){attachment=structuredClone(a)},deserializeAttachment(){return attachment},send(m){this.messages.push(JSON.parse(m))},close(){this.readyState=3}};
 clients.push(s);return s
}
const send=(s,m)=>room.webSocketMessage(s,JSON.stringify(m));
const join=(s,password='test-secret',mode='auto')=>send(s,{type:'join',password,mode});
const a=socket(),b=socket(),c=socket(),wrong=socket(),relay=socket();
await join(wrong,'bad');assert.equal(wrong.messages.at(-1).code,'password');
await join(relay,'test-secret','relay');assert.equal(relay.messages.at(-1).code,'relay');
await join(a);assert.equal(a.messages.at(-1).type,'joined');assert.equal(a.messages.at(-1).relay,false);
await join(b);assert.equal(a.messages.at(-1).offer,true);assert.equal(b.messages.at(-1).offer,false);
const pair=a.messages.at(-1).pair;assert.equal(pair,b.messages.at(-1).pair);
await join(c);assert.equal(c.messages.at(-1).code,'full');
await send(a,{type:'offer',pair,sdp:{type:'offer',sdp:'mock'}});assert.equal(b.messages.at(-1).type,'offer');
await send(b,{type:'answer',pair,sdp:{type:'answer',sdp:'mock'}});assert.equal(a.messages.at(-1).type,'answer');
await send(a,{type:'ping'});assert.equal(a.messages.at(-1).type,'pong');
const count=b.messages.length;await send(a,{type:'ice',pair:'wrong',candidate:{}});assert.equal(b.messages.length,count);
await send(a,{type:'restart',pair});const next=a.messages.at(-1).pair;assert.notEqual(next,pair);assert.equal(b.messages.at(-1).pair,next);
await send(a,{type:'ice',pair,candidate:{}});assert.equal(b.messages.at(-1).type,'ready');
b.close();room.webSocketClose(b);assert.equal(a.messages.at(-1).type,'left');
const d=socket();await join(d);assert.equal(a.messages.at(-1).type,'ready');assert.equal(d.messages.at(-1).pair,a.messages.at(-1).pair);
const x=socket('bad');await join(x,'no');for(let i=0;i<7;i++)await join(socket('bad'),'no');const limited=socket('bad');await join(limited);assert.equal(limited.messages.at(-1).code,'rate');
// Simulate simultaneous second joins while TURN credential retrieval is pending.
let resolve;globalThis.fetch=()=>new Promise(r=>{resolve=r});
const peers=[];const turnRoom=new Room({getWebSockets:()=>peers},{ROOM_PASSWORD:'x',TURN_KEY_ID:'id',TURN_API_TOKEN:'token'});
function turnSocket(){const s=socket();peers.push(s);return s}
const t1=turnSocket(),t2=turnSocket(),t3=turnSocket();
const p1=turnRoom.webSocketMessage(t1,JSON.stringify({type:'join',password:'x',mode:'auto'}));
await turnRoom.webSocketMessage(t2,JSON.stringify({type:'join',password:'x',mode:'direct'}));
await turnRoom.webSocketMessage(t3,JSON.stringify({type:'join',password:'x',mode:'auto'}));assert.equal(t3.messages.at(-1).code,'full');
resolve({ok:true,json:async()=>({iceServers:[{urls:['stun:example','turn:example'],username:'u',credential:'p'}]})});
await p1;assert.equal(t1.messages[0].relay,true);assert.equal(t1.messages.at(-1).pair,t2.messages.at(-1).pair);
console.log('Signaling tests passed: auth, capacity, relay unavailable, offer/answer, stale ICE rejection, restart, leave/rejoin, rate limit, concurrent TURN joins.');
