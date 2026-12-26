package com.caratiempo.app

import kotlin.math.abs
import kotlin.math.roundToLong

/** Estimated RTP playout timestamps in sender NTP milliseconds. A positive delta
 * means audio is ahead; this is not a measured end-to-end speaker/display delay. */
internal fun avSyncEstimate(audio:Any?,video:Any?):Long?{
    val a=(audio as? Number)?.toDouble()?:return null
    val v=(video as? Number)?.toDouble()?:return null
    if(!a.isFinite()||!v.isFinite()||a<=0||v<=0)return null
    return (a-v).roundToLong()
}
internal fun avSyncLabel(delta:Long?):String=when{
    delta==null->"Waiting for reliable timing"
    abs(delta)<30->"Near sync · ${abs(delta)} ms"
    delta>0->"Audio ahead · $delta ms"
    else->"Video ahead · ${abs(delta)} ms"
}

/** Ignore frozen media/stale clock estimates, then report the median of three consistent deltas. */
internal class AvSyncTracker {
    private data class Sample(val aid:String?,val vid:String?,val audio:Double,val video:Double)
    private var previous:Sample?=null
    private val values=ArrayDeque<Long>()
    fun reset(){previous=null;values.clear()}
    fun sample(aid:String?,vid:String?,audio:Map<String,Any>?,video:Map<String,Any>?):Long?{
        val delta=avSyncEstimate(audio?.get("estimatedPlayoutTimestamp"),video?.get("estimatedPlayoutTimestamp"))
        val a=((audio?.get("jitterBufferEmittedCount")?:audio?.get("totalSamplesReceived")) as? Number)?.toDouble()
        val v=((video?.get("framesDecoded")?:video?.get("jitterBufferEmittedCount")) as? Number)?.toDouble()
        if(delta==null||a==null||v==null||!a.isFinite()||!v.isFinite()){reset();return null}
        val old=previous;previous=Sample(aid,vid,a,v)
        if(old==null||old.aid!=aid||old.vid!=vid||a<=old.audio||v<=old.video){values.clear();return null}
        values.addLast(delta);if(values.size>3)values.removeFirst()
        if(values.size<3||values.max()-values.min()>250)return null
        return values.sorted()[1]
    }
}

/** Interval average jitter-buffer residence time, not total mouth-to-ear delay. */
internal class AudioBufferTracker {
    private data class Sample(val id:String?,val delay:Double,val count:Double)
    private var previous:Sample?=null
    fun reset(){previous=null}
    fun sample(id:String?,stats:Map<String,Any>?):Long?{
        val delay=(stats?.get("jitterBufferDelay") as? Number)?.toDouble()
        val count=(stats?.get("jitterBufferEmittedCount") as? Number)?.toDouble()
        if(id==null||delay==null||count==null||!delay.isFinite()||!count.isFinite()||delay<0||count<0){reset();return null}
        val old=previous;previous=Sample(id,delay,count)
        if(old==null||old.id!=id||delay<old.delay||count<=old.count)return null
        val ms=1000*(delay-old.delay)/(count-old.count)
        return if(ms.isFinite()&&ms>=0)ms.roundToLong() else null
    }
}
