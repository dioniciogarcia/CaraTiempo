package com.caratiempo.app

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import kotlin.math.max
import kotlin.math.min

/** Coordinates are in the upright, unmirrored camera image, not screen pixels. */
internal data class CameraPoint(val x:Float,val y:Float)
internal object PointerMath {
    fun valid(x:Float,y:Float)=x.isFinite()&&y.isFinite()&&x in 0f..1f&&y in 0f..1f
    private fun image(w:Float,h:Float,aspect:Float,fill:Boolean):Pair<Float,Float>{
        val height=if(fill)max(h,w/aspect) else min(h,w/aspect)
        return height*aspect to height
    }
    fun fromScreen(x:Float,y:Float,w:Float,h:Float,aspect:Float,fill:Boolean):CameraPoint?{
        if(w<=0||h<=0||aspect<=0||!aspect.isFinite())return null
        val (iw,ih)=image(w,h,aspect,fill)
        val nx=(x-(w-iw)/2)/iw;val ny=(y-(h-ih)/2)/ih
        return if(valid(nx,ny))CameraPoint(nx,ny) else null
    }
    fun toScreen(p:CameraPoint,w:Float,h:Float,aspect:Float,fill:Boolean,mirror:Boolean):Offset{
        val (iw,ih)=image(w,h,aspect,fill)
        return Offset((w-iw)/2+iw*(if(mirror)1-p.x else p.x),(h-ih)/2+ih*p.y)
    }
}
internal object CallPointer {
    val sent=MutableStateFlow<CameraPoint?>(null)
    val received=MutableStateFlow<CameraPoint?>(null)
    private val main=Handler(Looper.getMainLooper())
    private val clearSent=Runnable{sent.value=null}
    private val clearReceived=Runnable{received.value=null}
    fun flash(p:CameraPoint,incoming:Boolean){
        val state=if(incoming)received else sent
        val clear=if(incoming)clearReceived else clearSent
        state.value=p;main.removeCallbacks(clear);main.postDelayed(clear,3500)
    }
    fun clear(){main.removeCallbacks(clearSent);main.removeCallbacks(clearReceived);sent.value=null;received.value=null}
}
@Composable internal fun cameraAspect(track:VideoTrack?):Float{
    val aspect=remember(track){MutableStateFlow(0f)}
    DisposableEffect(track){
        val sink=VideoSink { frame ->
            if(frame.rotatedHeight>0)aspect.value=frame.rotatedWidth.toFloat()/frame.rotatedHeight
        }
        track?.let{runCatching{it.addSink(sink)}}
        onDispose{track?.let{runCatching{it.removeSink(sink)}}}
    }
    return aspect.collectAsState().value
}
@Composable internal fun PointerMark(point:CameraPoint?,aspect:Float,fill:Boolean,mirror:Boolean,modifier:Modifier=Modifier){
    if(point==null||aspect<=0)return
    Canvas(modifier.fillMaxSize()){
        val center=PointerMath.toScreen(point,size.width,size.height,aspect,fill,mirror)
        if(center.x !in 0f..size.width||center.y !in 0f..size.height)return@Canvas
        drawCircle(Color.Black.copy(alpha=.75f),radius=20.dp.toPx(),center=center,style=Stroke(6.dp.toPx()))
        drawCircle(Color(0xFF38E8FF),radius=20.dp.toPx(),center=center,style=Stroke(3.dp.toPx()))
        drawCircle(Color(0xFF38E8FF),radius=4.dp.toPx(),center=center)
    }
}
