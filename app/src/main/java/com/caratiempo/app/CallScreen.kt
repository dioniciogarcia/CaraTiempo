package com.caratiempo.app

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private val Glass=Color(0xFF101A2C).copy(alpha=.72f)
private val Quiet=Color(0xFFDDE7F6)
private val Idle=Color.White.copy(alpha=.17f)

internal class CallActions(val mute:()->Unit,val route:(Int)->Unit,val camera:()->Unit,val flip:()->Unit,val invite:()->Unit,val end:()->Unit)

/** What to say while the call is not connected, in words that don't mention rooms. */
internal fun waitingText(state:CallState,answering:Boolean):String=when{
    state.contact.id=="private"->state.status
    state.status.startsWith("Waiting for")||state.status=="Opening private room…"->if(answering)"Connecting…" else "Calling…"
    else->state.status
}
internal fun clock(seconds:Long)=if(seconds<3600)"%02d:%02d".format(seconds/60,seconds%60) else "%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)

@Composable internal fun CallButton(icon:ImageVector,label:String,container:Color,tint:Color,size:Dp=62.dp,iconSize:Dp=27.dp,enabled:Boolean=true,onClick:()->Unit){
    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.width(maxOf(size,74.dp))){
        Surface(onClick=onClick,enabled=enabled,shape=CircleShape,color=container,modifier=Modifier.size(size).semantics{contentDescription=label}){
            Box(contentAlignment=Alignment.Center){Icon(icon,null,Modifier.size(iconSize),tint=tint)}
        }
        Spacer(Modifier.height(7.dp))
        Label(label,13.sp,color=Color.White,lines=1,align=TextAlign.Center)
    }
}

/** Draws every call. The video pictures are passed in so the layout can be tested without a camera. */
@Composable internal fun CallScreen(state:CallState,answering:Boolean,remoteVisible:Boolean,localVisible:Boolean,actions:CallActions,
    remoteVideo:@Composable (fill:Boolean)->Unit,localVideo:@Composable (small:Boolean)->Unit){
    var controls by remember{mutableStateOf(true)}
    var details by remember{mutableStateOf(false)}
    var fill by remember{mutableStateOf(true)}
    val name=if(state.contact.id=="private")"Call by link" else displayName(state.contact.name)
    LaunchedEffect(remoteVisible){controls=true}
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF080D18))){
        val compact=maxHeight<480.dp
        val ownPictureFull=!remoteVisible&&localVisible&&!state.connected
        val ownPictureSmall=localVisible&&!ownPictureFull
        val shown=controls||!remoteVisible
        when{
            remoteVisible->remoteVideo(fill)
            ownPictureFull->localVideo(false)
            else->Night(.5f)
        }
        if(remoteVisible)Box(Modifier.fillMaxSize().clickable(remember{MutableInteractionSource()},indication=null,onClickLabel=if(controls)"Hide call controls" else "Show call controls"){controls=!controls})
        if(ownPictureFull)Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(if(compact)120.dp else 240.dp).background(Brush.verticalGradient(listOf(Color(0xB3080E1E),Color.Transparent))))

        Box(Modifier.fillMaxSize().safeDrawingPadding()){
            if(!remoteVisible){
                Column(Modifier.align(Alignment.TopCenter).padding(top=if(compact)2.dp else 34.dp,start=64.dp,end=64.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Label(name,if(compact)26.sp else 40.sp,FontWeight.Bold,Color.White,lines=1,modifier=Modifier.semantics{heading()})
                    if(state.connected)Elapsed(state.started,18.sp) else Label(waitingText(state,answering),18.sp,color=Color(0xFFE6EEFA),align=TextAlign.Center)
                }
            }
            val voiceLayout=!remoteVisible&&!localVisible&&!compact
            if(!remoteVisible&&!ownPictureFull&&!compact)Column(Modifier.fillMaxSize()){
                Spacer(Modifier.weight(.62f));Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
                    val size=if(this@BoxWithConstraints.maxHeight<680.dp)112.dp else 168.dp
                    if(state.contact.id=="private")Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha=.16f)),contentAlignment=Alignment.Center){Icon(Icons.Rounded.Link,null,Modifier.size(size*.4f),tint=Color.White)}
                    else InitialAvatar(name,size,Color.White.copy(alpha=.16f),Color.White)
                };Spacer(Modifier.weight(1f))
            }
            if(!remoteVisible)RoundButton(Icons.Rounded.Info,"Call details",Modifier.align(Alignment.TopEnd).padding(end=16.dp,top=6.dp),container=Idle,tint=Color.White){details=!details}

            val smallPicture:@Composable (Modifier)->Unit={place->
                Box(place.size(if(compact)92.dp else 116.dp,if(compact)116.dp else 164.dp).shadow(14.dp,RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Color(0xFF141D2E))){
                    localVideo(true)
                    if(shown)RoundButton(Icons.Rounded.Cameraswitch,"Flip camera",Modifier.align(Alignment.BottomEnd).padding(6.dp),container=Glass,tint=Color.White,iconSize=20.dp,enabled=!state.switchingCamera,onClick=actions.flip)
                }
            }
            // Sideways there is room beside the controls; upright it sits above them.
            if(ownPictureSmall&&compact)smallPicture(Modifier.align(Alignment.BottomEnd).padding(end=16.dp,bottom=12.dp))
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max=460.dp).fillMaxWidth().padding(horizontal=14.dp).padding(bottom=if(compact)6.dp else 12.dp)){
                if(ownPictureSmall&&!compact)smallPicture(Modifier.align(Alignment.End).padding(end=2.dp,bottom=if(shown)14.dp else 0.dp))
                if(shown){
                    if(details)Surface(color=Glass,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().padding(bottom=10.dp)){
                        Column(Modifier.padding(horizontal=18.dp,vertical=14.dp)){
                            Label("Video quality target",13.sp,color=Quiet);Label(state.quality.ifBlank{"Not set"},15.sp,FontWeight.SemiBold,Color.White)
                            Spacer(Modifier.height(8.dp))
                            Label("Connection",13.sp,color=Quiet);Label(state.metrics.ifBlank{"Measuring…"},15.sp,FontWeight.SemiBold,Color.White,tabular=true)
                            if(state.audioDiagnostics.isNotEmpty()){Spacer(Modifier.height(8.dp));Label("Audio",13.sp,color=Quiet);Label(state.audioDiagnostics,15.sp,FontWeight.SemiBold,Color.White,tabular=true)}
                            if(state.remoteCamera){Spacer(Modifier.height(8.dp));Label("A/V sync estimate",13.sp,color=Quiet);Label(state.avSync.ifBlank{"Measuring…"},15.sp,FontWeight.SemiBold,Color.White,tabular=true)}
                        }
                    }
                    if(state.connected&&state.status!="Connected")Surface(color=Glass,shape=RoundedCornerShape(50),modifier=Modifier.align(Alignment.CenterHorizontally).padding(bottom=10.dp)){
                        Label(state.status,14.sp,color=Color.White,modifier=Modifier.padding(horizontal=16.dp,vertical=9.dp),align=TextAlign.Center)
                    }
                    if(state.canInvite)PillButton("Share link",Modifier.align(Alignment.CenterHorizontally).padding(bottom=12.dp),Icons.Rounded.Share,Color.White,CallInk,48.dp,15.sp,onClick=actions.invite)
                    if(voiceLayout)Column(Modifier.widthIn(max=330.dp).fillMaxWidth().align(Alignment.CenterHorizontally).padding(bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){
                            SpeakerButton(state,actions,76.dp);CameraButton(state,actions,76.dp);MuteButton(state,actions,76.dp)
                        }
                        Spacer(Modifier.height(24.dp))
                        CallButton(Icons.Rounded.CallEnd,"End",EndRed,Color.White,76.dp,34.dp,onClick=actions.end)
                    }else Surface(color=Glass,shape=RoundedCornerShape(38.dp),modifier=Modifier.fillMaxWidth()){
                        Column(Modifier.padding(horizontal=8.dp,vertical=14.dp)){
                            if(remoteVisible)Row(Modifier.padding(start=10.dp,end=4.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    InitialAvatar(name,44.dp,Color.White.copy(alpha=.2f),Color.White);Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)){
                                        Label(name,18.sp,FontWeight.Bold,Color.White,lines=1)
                                        if(state.connected)Elapsed(state.started,15.sp) else Label(waitingText(state,answering),15.sp,color=Quiet,lines=1)
                                    }
                                    RoundButton(if(fill)Icons.Rounded.FitScreen else Icons.Rounded.Fullscreen,if(fill)"Show the whole video" else "Fill the screen",container=Color.Transparent,tint=Color.White){fill=!fill}
                                RoundButton(Icons.Rounded.Info,"Call details",container=Color.Transparent,tint=Color.White){details=!details}
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){
                                if(ownPictureFull)CallButton(Icons.Rounded.Cameraswitch,"Flip",Idle,Color.White,enabled=!state.switchingCamera,onClick=actions.flip)
                                else SpeakerButton(state,actions)
                                CameraButton(state,actions);MuteButton(state,actions)
                                CallButton(Icons.Rounded.CallEnd,"End",EndRed,Color.White,iconSize=30.dp,onClick=actions.end)
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun MuteButton(state:CallState,actions:CallActions,size:Dp=62.dp)=
    CallButton(if(state.muted)Icons.Rounded.MicOff else Icons.Rounded.Mic,if(state.muted)"Unmute" else "Mute",if(state.muted)Color.White else Idle,if(state.muted)CallInk else Color.White,size,size*.44f,onClick=actions.mute)
@Composable private fun CameraButton(state:CallState,actions:CallActions,size:Dp=62.dp)=
    CallButton(if(state.camera)Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,"Camera",if(state.camera)Color.White else Idle,if(state.camera)CallInk else Color.White,size,size*.44f,onClick=actions.camera)
@Composable private fun SpeakerButton(state:CallState,actions:CallActions,size:Dp=62.dp){
    var menu by remember{mutableStateOf(false)}
    val on=state.route=="Speaker"
    val icon=when(state.route){"Earpiece"->Icons.Rounded.PhoneInTalk;"Bluetooth"->Icons.Rounded.BluetoothAudio;"Headphones"->Icons.Rounded.Headphones;else->Icons.AutoMirrored.Rounded.VolumeUp}
    Box{
        CallButton(icon,state.route,if(on)Color.White else Idle,if(on)CallInk else Color.White,size,size*.44f){menu=true}
        DropdownMenu(menu,{menu=false},containerColor=Color(0xFF1B2740),shape=RoundedCornerShape(20.dp)){
            state.routes.forEach{(id,label)->DropdownMenuItem(text={Label(label,16.sp,color=Color.White)},
                trailingIcon={if(label==state.route)Icon(Icons.Rounded.Check,"Selected",tint=DarkPalette.accent)},onClick={actions.route(id);menu=false})}
        }
    }
}
@Composable private fun Elapsed(start:Long,size:TextUnit){
    fun now()=if(start==0L)0L else ((System.currentTimeMillis()-start)/1000).coerceAtLeast(0)
    var elapsed by remember(start){mutableLongStateOf(now())}
    LaunchedEffect(start){while(true){elapsed=now();delay(1000)}}
    Label(clock(elapsed),size,color=Quiet,tabular=true)
}

@Composable internal fun FullVideo(track:VideoTrack,mirror:Boolean,fill:Boolean){
    val egl=Calls.engine?.egl?.eglBaseContext?:return
    val context=LocalContext.current
    fun scaling(all:Boolean)=if(all)RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_FIT
    val view=remember(track,egl){SurfaceViewRenderer(context).apply{init(egl,null);setMirror(mirror);setScalingType(scaling(fill))}}
    DisposableEffect(track,view){runCatching{track.addSink(view)};onDispose{runCatching{track.removeSink(view)};view.release()}}
    // The same track survives camera flips; update the renderer, not its identity.
    key(view){AndroidView(factory={view},modifier=Modifier.fillMaxSize(),update={it.setMirror(mirror);it.setScalingType(scaling(fill))})}
}

/** Small own-camera picture. A TextureView, because a SurfaceView cannot have rounded corners above another video. */
@Composable internal fun SmallVideo(track:VideoTrack,mirror:Boolean){
    val egl=Calls.engine?.egl?.eglBaseContext?:return
    val context=LocalContext.current
    val view=remember(track,egl){TextureVideoView(context).apply{start(egl);setMirror(mirror)}}
    DisposableEffect(track,view){runCatching{track.addSink(view)};onDispose{runCatching{track.removeSink(view)};view.release()}}
    key(view){AndroidView(factory={view},modifier=Modifier.fillMaxSize(),update={it.setMirror(mirror)})}
}
private class TextureVideoView(context:Context):TextureView(context),VideoSink,TextureView.SurfaceTextureListener{
    private val renderer=EglRenderer("SmallVideo")
    init{surfaceTextureListener=this}
    fun start(egl:EglBase.Context)=renderer.init(egl,EglBase.CONFIG_PLAIN,GlRectDrawer())
    fun setMirror(value:Boolean)=renderer.setMirror(value)
    fun release()=renderer.release()
    override fun onFrame(frame:VideoFrame)=renderer.onFrame(frame)
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        super.onLayout(changed,left,top,right,bottom)
        if(bottom>top)renderer.setLayoutAspectRatio((right-left)/(bottom-top).toFloat())
    }
    override fun onSurfaceTextureAvailable(surface:SurfaceTexture,width:Int,height:Int)=renderer.createEglSurface(surface)
    override fun onSurfaceTextureSizeChanged(surface:SurfaceTexture,width:Int,height:Int){}
    override fun onSurfaceTextureUpdated(surface:SurfaceTexture){}
    override fun onSurfaceTextureDestroyed(surface:SurfaceTexture):Boolean{
        val done=CountDownLatch(1)
        renderer.releaseEglSurface{done.countDown()}
        done.await(1,TimeUnit.SECONDS)
        return true
    }
}
