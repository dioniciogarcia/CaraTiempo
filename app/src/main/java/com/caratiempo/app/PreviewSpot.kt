package com.caratiempo.app

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class Spot(val x:Float=1f,val y:Float=1f)
internal data class Frame(val left:Int,val top:Int,val right:Int,val bottom:Int)

/**
 * Where your own picture floats. The place is kept as a fraction of the free room, not as pixels, so it stays in
 * the same relative place when the phone turns, the window changes or another call starts. Same rules as the website.
 */
internal object PreviewSpot{
    fun read(value:String?):Spot{
        val parts=value.orEmpty().split(",").mapNotNull{it.toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(0f,1f)}
        return if(parts.size==2)Spot(parts[0],parts[1]) else Spot()
    }
    fun save(spot:Spot)="${spot.x},${spot.y}"
    fun toPixels(spot:Spot,area:Frame,width:Int,height:Int):Pair<Int,Int>{
        val w=(area.right-area.left-width).coerceAtLeast(0);val h=(area.bottom-area.top-height).coerceAtLeast(0)
        return (area.left+w*spot.x).roundToInt() to (area.top+h*spot.y).roundToInt()
    }
    fun toSpot(left:Int,top:Int,area:Frame,width:Int,height:Int):Spot{
        val w=area.right-area.left-width;val h=area.bottom-area.top-height
        return Spot(if(w>0)((left-area.left)/w.toFloat()).coerceIn(0f,1f) else 1f,if(h>0)((top-area.top)/h.toFloat()).coerceIn(0f,1f) else 1f)
    }
    /** Keeps a picture that is being dragged completely inside. */
    fun inside(left:Int,top:Int,area:Frame,width:Int,height:Int):Pair<Int,Int> =
        left.coerceIn(area.left,maxOf(area.left,area.right-width)) to top.coerceIn(area.top,maxOf(area.top,area.bottom-height))
    /** Moves the picture off anything it would cover, by the shortest way that still fits on the screen. */
    fun avoid(at:Pair<Int,Int>,width:Int,height:Int,area:Frame,blocks:List<Frame>,gap:Int):Pair<Int,Int>{
        var spot=inside(at.first,at.second,area,width,height)
        for(b in blocks){
            val (left,top)=spot
            if(left>=b.right+gap||left+width<=b.left-gap||top>=b.bottom+gap||top+height<=b.top-gap)continue
            listOf(left to b.top-gap-height,b.right+gap to top,b.left-gap-width to top,left to b.bottom+gap)
                .filter{inside(it.first,it.second,area,width,height)==it}
                .minByOrNull{abs(it.first-left)+abs(it.second-top)}?.let{spot=it}
        }
        return spot
    }
}