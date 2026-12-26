package com.caratiempo.app

/** Android thermal levels: 2 moderate, 3 severe, 4 critical or worse.
 * Quality ranks run MAX, HD, BALANCED, SAVER. Never exceed the user's limit.
 * Restore one level after 30 seconds at a cooler status; throttle immediately.
 */
internal class ThermalQualityPolicy {
    private var cap=0
    private var coolSince:Long?=null
    var limited=false;private set
    fun select(preferred:Int,thermal:Int,now:Long):Int {
        val target=when { thermal>=4->3;thermal>=3->2;thermal>=2->1;else->0 }
        if(target>cap){cap=target;coolSince=null}
        else if(target==cap)coolSince=null
        else{
            val since=coolSince?:now.also{coolSince=it}
            if(now-since>=30_000){cap--;coolSince=null}
        }
        limited=cap>preferred
        return maxOf(preferred,cap)
    }
}
