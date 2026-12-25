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
    delta==null->"Not reported by device"
    abs(delta)<30->"Near sync · ${abs(delta)} ms"
    delta>0->"Audio ahead · $delta ms"
    else->"Video ahead · ${abs(delta)} ms"
}
