// When to repair a call, and when to stop trying. Rules only: no timers, sockets or media here.
// The Android apps follow the same rules (RecoveryPolicy.kt).
//
// One Recovery belongs to one media connection and is asked once a second what to do. Because it is
// asked instead of scheduling anything, two repairs of the same connection can never overlap.
export const WINDOW=60000;
export class Recovery{
 constructor({grace=2500,window=WINDOW,restarts=3}={}){this.grace=grace;this.window=window;this.restarts=restarts;this.reset()}
 reset(){this.since=null;this.attempts=0;this.nextAt=0;this.refresh=false}
 get active(){return this.since!==null}
 // A new connection gets time to come up by itself.
 begin(now,patience=15000){if(this.since===null){this.reset();this.since=now}this.refresh=false;this.nextAt=now+patience}
 // The other side is already repairing it.
 underway(now){this.nextAt=Math.max(this.nextAt,now+4000)}
 // Media stopped. Short gaps heal by themselves, so only a real failure is repaired at once.
 broken(now,failed=false){
  if(this.since===null){this.since=now;this.attempts=0;this.nextAt=now+(failed?0:this.grace)}
  else if(failed&&this.attempts===0)this.nextAt=Math.min(this.nextAt,now);
 }
 // Media flows. True when this ended an interruption.
 healthy(){const was=this.active;this.since=null;this.attempts=0;return was}
 // Another network, or the same one with a new address: find new paths now, even if sound still arrives.
 networkChanged(now){this.nextAt=now;if(this.since===null)this.refresh=true}
 // `ready` means that the other side can be asked: signaling is up and they are there.
 step(now,ready){
  if(this.since!==null&&now-this.since>=this.window)return 'lost';
  if(!ready)return 'wait';
  if(this.since===null){if(!this.refresh)return 'wait';this.refresh=false;return 'restart'}
  if(now<this.nextAt)return 'wait';
  this.refresh=false;
  const n=this.attempts++;this.nextAt=now+Math.min(10000,4000+2000*n);
  // New paths for the same connection first; only then a new connection.
  return n<this.restarts?'restart':'rebuild';
 }
}
// Pause before trying the signaling server again: 0.5, 1, 2, 4, 8, 15, 15… seconds, a little apart for each device.
export const signalDelay=(attempt,random=Math.random())=>Math.round(Math.min(15000,500*2**Math.min(attempt,5))*(.8+.4*random));
