package com.caratiempo.app

import org.json.JSONObject

/** One incoming call. `until` is when it stops ringing, on this phone's clock. `test` is a simulation that never leaves the phone. */
internal data class Ringing(val id:String,val username:String,val video:Boolean,val until:Long=Long.MAX_VALUE,val test:Boolean=false,val group:Boolean=false,val alias:String=""){val label get()=alias.ifBlank{displayName(username)}}

/** What the server says about a call that a push message announced. */
internal sealed interface RingCheck{
    data class Live(val username:String,val video:Boolean,val left:Long,val group:Boolean=false,val alias:String=""):RingCheck
    /** Over, answered on another device, or not this person's call. */
    data class Over(val missed:Boolean):RingCheck
    /** No connection just now. */
    data object Unknown:RingCheck
}

internal object RingRules{
    const val LIFE=90_000L
    /** Without a server answer, only a message this fresh may ring; accepting still asks the server first. */
    private const val FRESH=30_000L

    fun read(o:JSONObject):RingCheck{
        // Website versions before 0.6.0 only say whether the call is active.
        val state=o.optString("state",if(o.optBoolean("active"))"ringing" else "ended")
        if(state!="ringing"||!o.optBoolean("incoming",true))return RingCheck.Over(state=="ended"&&o.optString("outcome")=="missed")
        return RingCheck.Live(o.optString("username"),o.optBoolean("video"),o.optLong("left",LIFE).coerceIn(1_000,LIFE),o.optBoolean("group"),o.optString("displayName"))
    }
    /** Decides whether a pushed call rings, and until when. Null keeps the phone quiet. */
    fun decide(pushed:Ringing,check:RingCheck,age:Long,now:Long):Ringing?=when(check){
        is RingCheck.Live->pushed.copy(username=check.username.ifEmpty{pushed.username},video=if(check.username.isEmpty())pushed.video else check.video,until=now+check.left,group=check.group||pushed.group,alias=check.alias)
        is RingCheck.Over->null
        RingCheck.Unknown->{val old=age.coerceAtLeast(0);if(old<FRESH)pushed.copy(until=now+LIFE-old) else null}
    }
}

/** Calls that are finished for this phone. A push that arrives late or in the wrong order must never ring again. */
internal class CallLedger(saved:String="",private val keep:Int=80){
    private val ids=LinkedHashSet(saved.split(',').filter{it.isNotEmpty()})
    fun closed(id:String)=id in ids
    fun close(id:String):Boolean{
        if(!ids.add(id))return false
        while(ids.size>keep)ids.remove(ids.first())
        return true
    }
    fun save()=ids.joinToString(",")
}
