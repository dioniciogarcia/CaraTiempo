package com.caratiempo.wear

/**
 * When to repair a call and when to stop trying. Rules only: no timers, sockets or media here.
 * The website follows the same rules (recovery.js); the watch and TV apps have a copy.
 *
 * One policy belongs to one media connection and is asked once a second what to do. Because it is asked
 * instead of scheduling anything, two repairs of the same connection can never overlap.
 */
internal class RecoveryPolicy(private val grace:Long=2_500,private val window:Long=60_000,private val restarts:Int=3){
    enum class Step{WAIT,RESTART,REBUILD,LOST}
    private var since=-1L
    private var attempts=0
    private var nextAt=0L
    private var refresh=false
    val active get()=since>=0
    fun reset(){since=-1;attempts=0;nextAt=0;refresh=false}
    /** A new connection gets time to come up by itself. Building it again does not start the clock over. */
    fun begin(now:Long,patience:Long=15_000){
        if(since<0){reset();since=now}
        refresh=false;nextAt=now+patience
    }
    /** The other side is already repairing it. */
    fun underway(now:Long){nextAt=maxOf(nextAt,now+4_000)}
    /** Media stopped. Short gaps heal by themselves, so only a real failure is repaired at once. */
    fun broken(now:Long,failed:Boolean){
        if(since<0){since=now;attempts=0;nextAt=now+if(failed)0 else grace}
        else if(failed&&attempts==0)nextAt=minOf(nextAt,now)
    }
    /** Media flows. True when this ended an interruption. */
    fun healthy():Boolean{val was=active;since=-1;attempts=0;return was}
    /** Another network, or the same one with a new address: find new paths now, even if sound still arrives. */
    fun networkChanged(now:Long){nextAt=now;if(since<0)refresh=true}
    /** [ready] means that the other side can be asked: signaling is up and they are there. */
    fun step(now:Long,ready:Boolean):Step{
        if(since>=0&&now-since>=window)return Step.LOST
        if(!ready)return Step.WAIT
        if(since<0){if(!refresh)return Step.WAIT;refresh=false;return Step.RESTART}
        if(now<nextAt)return Step.WAIT
        refresh=false
        val n=attempts++
        nextAt=now+minOf(10_000L,4_000L+2_000L*n)
        // New paths for the same connection first; only then a new connection.
        return if(n<restarts)Step.RESTART else Step.REBUILD
    }
}
/** Pause before trying the signaling server again: 0.5, 1, 2, 4, 8, 15, 15… seconds, a little apart for each device. */
internal fun signalDelay(attempt:Int,random:Double=Math.random()):Long=
    (minOf(15_000.0,500.0*(1 shl attempt.coerceIn(0,5)))*(.8+.4*random)).toLong()
