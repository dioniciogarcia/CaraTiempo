package com.caratiempo.app

/** One rung of video quality. [rate] is the most it may send, in bits per second. */
internal data class VideoStep(val width:Int,val height:Int,val fps:Int,val rate:Int){
    val label get()="${height}p · $fps FPS"
}
internal val VIDEO_LADDER=listOf(
    VideoStep(1920,1080,60,25_000_000),VideoStep(1920,1080,30,12_000_000),VideoStep(1280,720,30,3_000_000),
    VideoStep(1280,720,24,2_200_000),VideoStep(848,480,24,800_000),VideoStep(848,480,15,500_000))
/** Where the quality chosen in Settings sits on the ladder. It is a ceiling: nothing here ever goes above it. */
internal val Quality.rung get()=when(this){Quality.MAX->0;Quality.HD->1;Quality.BALANCED->2;Quality.SAVER->4}

internal enum class HeatSensitivity(val label:String,val detail:String){
    EARLY("Cooler phone","Lowers video sooner"),BALANCED("Balanced","Recommended"),LATE("Best video","Lowers video later")
}
/** What the phone reports. [headroom] is Android's forecast, where 1.0 is the point of severe throttling. */
internal data class HeatSample(val status:Int,val headroom:Float?=null,val battery:Float?=null,val encoderBusy:Boolean=false)

/**
 * Lowers video step by step while the phone is warm and brings it back slowly once it has cooled down. It never
 * works against Android's own protection: it only asks for less, and earlier. Bad networks are not its business;
 * WebRTC already adapts to those by itself.
 */
internal class HeatGovernor(var enabled:Boolean=true,var sensitivity:HeatSensitivity=HeatSensitivity.BALANCED){
    private var heat=0
    private var load=0
    private var changedAt=Long.MIN_VALUE/2
    private var warm=0
    private var coolSince=-1L
    private var restoredAt=Long.MIN_VALUE/2
    private var patience=RESTORE
    private var busy=0
    private var easySince=-1L
    private var loadChangedAt=Long.MIN_VALUE/2
    private var loadPatience=RESTORE

    /** The rung that the phone's temperature asks for right now. */
    internal fun wanted(s:HeatSample):Int{
        // Without the setting only Android's critical warning counts.
        if(!enabled)return if(s.status>=4)4 else 0
        val shift=when(sensitivity){HeatSensitivity.EARLY->1;HeatSensitivity.BALANCED->0;HeatSensitivity.LATE->-1}
        val status=when{s.status>=5->5;s.status>=4->4;s.status<=0->0;else->(s.status+shift).coerceIn(0,4)}
        val h=(s.headroom?:0f).let{if(it.isNaN())0f else it}+shift*.06f
        val forecast=when{h>=1f->3;h>=.93f->2;h>=.85f->1;else->0}
        val t=(s.battery?:0f)+shift*1.5f
        val battery=when{t>=46f->3;t>=43f->2;t>=41f->1;else->0}
        return maxOf(status,forecast,battery)
    }
    fun take(s:HeatSample,now:Long):Int{
        val target=wanted(s)
        if(target>heat){
            coolSince=-1;warm++
            val urgent=s.status>=3
            // One warm reading is not a trend, and changing the picture too often is worse than waiting.
            if(urgent||(warm>=2&&now-changedAt>=SPACING)){
                if(now-restoredAt<RELAPSE)patience=minOf(patience*2,LONGEST)
                heat=if(urgent)target else heat+1;changedAt=now;warm=0
            }
        }else{
            warm=0
            if(target==heat||heat==0)coolSince=-1
            else{
                if(coolSince<0)coolSince=now
                if(now-coolSince>=patience&&now-changedAt>=SPACING){heat--;changedAt=now;restoredAt=now;coolSince=now}
            }
            if(heat==0&&now-restoredAt>=RELAPSE)patience=RESTORE
        }
        // An encoder that cannot keep up drops frames and wastes energy; one step less often fixes both.
        if(s.encoderBusy){
            easySince=-1;busy++
            if(busy>=3&&load<3&&now-loadChangedAt>=SPACING){load++;loadChangedAt=now;busy=0;loadPatience=minOf(loadPatience*2,LONGEST)}
        }else{
            busy=0
            if(load>0){if(easySince<0)easySince=now;if(now-easySince>=loadPatience){load--;loadChangedAt=now;easySince=now}}
        }
        return maxOf(heat,load).coerceAtMost(VIDEO_LADDER.lastIndex)
    }
    /** True when the picture is smaller than chosen because of heat, not because of the encoder. */
    fun cooling(preferred:Int)=heat>preferred
    private companion object{const val SPACING=10_000L;const val RESTORE=45_000L;const val RELAPSE=120_000L;const val LONGEST=180_000L}
}

/** Notices when the phone cannot compress the camera picture fast enough. Slow networks do not count. */
internal class EncoderLoad{
    private var frames=-1.0
    private var time=0.0
    fun reset(){frames=-1.0}
    fun busy(out:Map<String,Any>?,source:Map<String,Any>?):Boolean{
        fun number(m:Map<String,Any>?,key:String)=(m?.get(key) as? Number)?.toDouble()
        val reason=out?.get("qualityLimitationReason") as? String
        val count=number(out,"framesEncoded");val total=number(out,"totalEncodeTime")
        if(count==null||total==null){reset();return false}
        val before=frames;val spent=total-time;frames=count;time=total
        if(before<0||count<=before)return reason=="cpu"
        val each=spent/(count-before);val made=number(source,"framesPerSecond");val sent=number(out,"framesPerSecond")
        return reason=="cpu"||(made!=null&&made>=10&&each>2.5/made)||(reason!="bandwidth"&&made!=null&&sent!=null&&made>=15&&sent<made*.6)
    }
}
