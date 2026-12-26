import assert from 'node:assert/strict';
import {Recovery,signalDelay} from '../public/recovery.js';
import {readSpot,toPixels,toSpot,inside,avoid,HOME} from '../public/preview-spot.js';
const run=(r,from,to,ready=()=>true)=>{const out=[];for(let t=from;t<=to;t+=1000){const s=r.step(t,ready(t));if(s!=='wait')out.push([(t-from)/1000,s])}return out};
let r=new Recovery();
assert.deepEqual(run(r,0,20000),[],'a healthy call is left alone');
r.broken(1000);assert.equal(r.step(2000,true),'wait');assert.equal(r.healthy(),true,'a short gap heals by itself');assert.equal(r.healthy(),false);
// A failure: new paths three times, further and further apart, then a new connection, and an end.
r.broken(0,true);const all=run(r,0,70000);
assert.deepEqual(all.filter(x=>x[1]!=='lost'),[[0,'restart'],[4,'restart'],[10,'restart'],[18,'rebuild'],[28,'rebuild'],[38,'rebuild'],[48,'rebuild'],[58,'rebuild']]);
assert.equal(all.find(x=>x[1]==='lost')[0],60);
// No attempts are spent while there is nobody to ask; the first one goes out as soon as there is.
r=new Recovery();r.broken(0,true);assert.deepEqual(run(r,0,30000,t=>t>=25000),[[25,'restart'],[29,'restart']]);
// Changing network while sound still arrives looks for new paths once and never counts as an interruption.
r=new Recovery();r.networkChanged(5000);assert.equal(r.step(5000,false),'wait');assert.equal(r.step(6000,true),'restart');assert.equal(r.step(7000,true),'wait');assert.equal(r.active,false);
// Changing network during an interruption tries at once.
r=new Recovery();r.broken(0);r.step(3000,true);r.networkChanged(3500);assert.equal(r.step(4000,true),'restart');
// A new connection has time to come up.
r=new Recovery();r.begin(0);assert.equal(r.step(14000,true),'wait');assert.equal(r.step(15000,true),'restart');
// Building it again during an interruption does not start the clock over.
r=new Recovery();r.broken(0,true);r.step(0,true);r.begin(30000);assert.equal(r.step(44000,true),'wait');assert.equal(r.step(45000,true),'restart');assert.equal(r.step(60000,true),'lost');
r=new Recovery();r.broken(0,true);r.underway(1000);assert.equal(r.step(4000,true),'wait','the other side is on it');assert.equal(r.step(5000,true),'restart');
assert.deepEqual([0,1,2,3,4,5,9].map(n=>signalDelay(n,.5)),[500,1000,2000,4000,8000,15000,15000]);assert.ok(signalDelay(3,0)<signalDelay(3,1));
// The floating picture.
const phone={left:16,top:40,right:374,bottom:600},turned={left:60,top:16,right:780,bottom:360},size={width:116,height:164};
assert.deepEqual(toPixels(HOME,phone,size),{left:258,top:436});
const spot=toSpot(100,200,phone,size);assert.deepEqual(toPixels(spot,phone,size),{left:100,top:200},'it stays exactly where it was left, not in a corner');
const t=toPixels(spot,turned,size);assert.ok(t.left>=60&&t.left+116<=780&&t.top>=16&&t.top+164<=360);assert.ok(Math.abs(toSpot(t.left,t.top,turned,size).x-spot.x)<.01);
assert.deepEqual(inside(-500,9999,phone,size),{left:16,top:436});assert.deepEqual(inside(0,0,{left:0,top:0,right:50,bottom:50},size),{left:0,top:0});
// Call controls push it aside by the shortest way, and only while they are there.
const panel={left:14,top:560,right:376,bottom:800},all2={left:16,top:40,right:374,bottom:810};
assert.deepEqual(avoid({left:258,top:646},size,all2,[panel]),{left:258,top:560-12-164});
assert.deepEqual(avoid({left:20,top:60},size,all2,[panel]),{left:20,top:60});
assert.deepEqual(avoid({left:300,top:300},{width:150,height:104},{left:16,top:16,right:784,bottom:344},[{left:14,top:200,right:434,bottom:350}]),{left:446,top:240},'sideways it goes beside the controls and stays inside');
assert.deepEqual(readSpot({x:.25,y:7}),{x:.25,y:1});for(const v of [null,{},{x:'a',y:1},{x:NaN,y:0}])assert.deepEqual(readSpot(v),HOME);
console.log('Recovery and floating picture passed: grace, backoff, limits, waiting for signaling, network changes, free placement, turning the phone and saved places.');
