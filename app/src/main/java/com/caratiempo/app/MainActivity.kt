package com.caratiempo.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val Ink=Color(0xFF080B10)
private val Panel=Color(0xFF151A22)
private val Mint=Color(0xFF8EE5CB)
private val Quiet=Color(0xFFA7AFBC)
private val Paper=Color(0xFFF4F6F8)
private val CallGlass=Color(0xFF151820).copy(alpha=.78f)
class MainActivity:ComponentActivity(){
    private var pending:CallLaunch?=null
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val p=pending;pending=null
        if(p!=null&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            launchCall(p)
        }else {
            Calls.update{it.copy(status="Microphone permission is required")}
            if(p!=null&&p.room.isNotEmpty())lifecycleScope.launch{
                runCatching{AccountApi.request("calls/end",p.credential,org.json.JSONObject().put("id",p.room))}
            }
        }
    }
    private fun launchCall(call:CallLaunch){
        startForegroundService(Intent(this,CallService::class.java).putExtra("password",call.credential).putExtra("video",call.video).putExtra("room",call.room).putExtra("name",call.name))
    }
    private fun start(call:CallLaunch){
        pending=call
        val needed=mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA,Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=needed.filter{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isEmpty()){pending=null;launchCall(call)}
        else permissions.launch(missing.toTypedArray())
    }
    private fun applyCallWindow(active:Boolean){
        if(active){
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.insetsController?.apply{
                systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        }else{
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.insetsController?.show(WindowInsets.Type.systemBars())
        }
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)applyCallWindow(Calls.state.value.active)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        window.statusBarColor=android.graphics.Color.TRANSPARENT
        window.navigationBarColor=android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window,window.decorView).apply{
            isAppearanceLightStatusBars=false
            isAppearanceLightNavigationBars=false
        }
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Mint,onPrimary=Ink,background=Ink,surface=Panel,onSurface=Paper,onBackground=Paper,secondary=Quiet)){
                val state by Calls.state.collectAsStateWithLifecycle()
                var settings by remember{mutableStateOf(false)}
                var legacy by remember{mutableStateOf(false)}
                var password by remember{mutableStateOf(SecretStore.read(this@MainActivity))}
                var rememberPassword by remember{mutableStateOf(password.isNotEmpty())}
                var showPassword by remember{mutableStateOf(false)}
                var video by remember{mutableStateOf(false)}
                DisposableEffect(state.active){
                    applyCallWindow(state.active)
                    onDispose{applyCallWindow(false)}
                }
                LaunchedEffect(state.invite){
                    val url=state.invite
                    if(url!=null&&state.active){
                        Calls.update{it.copy(invite=null)}
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Join my private call: "+url),"Share private invite"))
                    }
                }
                Surface(modifier=Modifier.fillMaxSize(),color=Ink){
                    if(state.active){
                        ImmersiveCall(
                            state=state,
                            onCamera={
                                if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)Calls.engine?.toggleCamera()
                                else Calls.update{it.copy(status="Enable camera permission before your next call")}
                            },
                            onEnd={startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}
                        )
                    }else Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=24.dp,vertical=16.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text(if(settings)"Settings" else "CaraTiempo",fontSize=29.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.7).sp)
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick={settings=!settings},modifier=Modifier.background(Panel,CircleShape)){
                                Icon(if(settings)Icons.Rounded.Close else Icons.Rounded.Settings,if(settings)"Close settings" else "Settings")
                            }
                        }
                        if(settings)SettingsScreen(onForget={SecretStore.clear(this@MainActivity);password="";rememberPassword=false}) else if(!legacy){
                            AccountsPanel(onCall={start(it)},onLegacy={legacy=true})
                        } else {
                            TextButton(onClick={legacy=false}){Text("Back to contacts")}
                            Spacer(Modifier.height(32.dp))
                            Text("Invite anyone by link",color=Quiet,fontSize=14.sp)
                            Spacer(Modifier.height(14.dp))
                            Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(26.dp),modifier=Modifier.fillMaxWidth(),border=BorderStroke(1.dp,Color(0xFF252B35))){
                                Column(Modifier.padding(24.dp).fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                                    Spacer(Modifier.height(4.dp))
                                    Box(Modifier.size(96.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF294C48),Color(0xFF142A2C)))),contentAlignment=Alignment.Center){Icon(Icons.Rounded.Lock,"Private room",tint=Mint,modifier=Modifier.size(42.dp))}
                                    Spacer(Modifier.height(16.dp));Text("Private Room",fontSize=30.sp,fontWeight=FontWeight.SemiBold)
                                    Text("Invite by private link",color=Quiet,fontSize=14.sp)
                                    Spacer(Modifier.height(26.dp))
                                    Button(onClick={video=false;showPassword=true},modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(17.dp)){
                                        Icon(Icons.Rounded.Call,null);Spacer(Modifier.width(10.dp));Text("Call",fontSize=18.sp)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedButton(onClick={video=true;showPassword=true},modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(17.dp),border=BorderStroke(1.dp,Color(0xFF414A58))){
                                        Icon(Icons.Rounded.Videocam,null);Spacer(Modifier.width(10.dp));Text("Video call",fontSize=18.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(24.dp));Text(state.status,color=Quiet,modifier=Modifier.align(Alignment.CenterHorizontally))
                            Spacer(Modifier.weight(1f))
                            Row(Modifier.align(Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
                                Icon(Icons.Rounded.Lock,null,tint=Quiet,modifier=Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Encrypted peer-to-peer media",fontSize=12.sp,color=Quiet)
                            }
                        }
                    }
                }
                if(showPassword)AlertDialog(onDismissRequest={showPassword=false},title={Text("Open your room")},text={
                    Column{Text("Enter your existing room password. Guests won't need it.");Spacer(Modifier.height(12.dp));OutlinedTextField(value=password,onValueChange={password=it},label={Text("Room password")},singleLine=true,visualTransformation=PasswordVisualTransformation());Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=rememberPassword,onCheckedChange={rememberPassword=it});Text("Remember on this phone")}}
                },confirmButton={TextButton(enabled=password.isNotBlank(),onClick={showPassword=false;settings=false;if(rememberPassword)SecretStore.save(this@MainActivity,password)else SecretStore.clear(this@MainActivity);start(CallLaunch(password,video));if(!rememberPassword)password=""}){Text("Continue")}},dismissButton={TextButton(onClick={showPassword=false}){Text("Cancel")}})
            }
        }
    }
}
@Composable private fun Avatar(initial:String,size:Int){
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF294C48),Color(0xFF142A2C)))),contentAlignment=Alignment.Center){Text(initial,fontSize=(size/2).sp,fontWeight=FontWeight.Light,color=Mint)}
}
@Composable private fun ImmersiveCall(state:CallState,onCamera:()->Unit,onEnd:()->Unit){
    var controls by remember{mutableStateOf(true)}
    var details by remember{mutableStateOf(false)}
    var routeMenu by remember{mutableStateOf(false)}
    var fillVideo by remember{mutableStateOf(true)}
    val remoteVisible=state.remoteCamera&&state.remote!=null
    val previewVisible=state.camera&&state.local!=null
    LaunchedEffect(remoteVisible){if(!remoteVisible)controls=true}
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)){
        val compact=maxHeight<420.dp
        val previewWidth=if(compact)100.dp else 114.dp
        val previewHeight=if(compact)118.dp else 164.dp
        if(remoteVisible){
            VideoSurface(state.remote!!,mirror=false,overlay=false,fill=fillVideo,modifier=Modifier.fillMaxSize())
        }else if(previewVisible&&!state.connected){
            VideoSurface(state.local!!,mirror=state.cameraFront,overlay=false,fill=true,modifier=Modifier.fillMaxSize())
        }else{
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF151B25),Ink,Color(0xFF0D131B)))))
            Column(Modifier.align(Alignment.Center).padding(bottom=if(compact)30.dp else 70.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Avatar(state.contact.name.take(1).uppercase(),if(compact)70 else 112)
                Spacer(Modifier.height(16.dp))
                Text(state.contact.name,color=Paper,fontSize=30.sp,fontWeight=FontWeight.SemiBold)
                Text(if(state.connected)"Voice call" else state.status,color=Quiet,fontSize=14.sp)
            }
        }
        // Tap the video to temporarily hide or restore controls; they stay visible by default.
        Box(Modifier.fillMaxSize().clickable(enabled=remoteVisible){controls=!controls})
        if(controls||!remoteVisible){
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(if(compact)100.dp else 190.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.85f),Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if(compact)108.dp else 220.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.9f)))))
        }
        if(previewVisible&&(state.connected||remoteVisible)){
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(top=if(compact)58.dp else 86.dp,end=16.dp)
                .size(previewWidth,previewHeight).clip(RoundedCornerShape(14.dp)).background(Panel)){
                VideoSurface(state.local!!,mirror=state.cameraFront,overlay=true,fill=true,modifier=Modifier.fillMaxSize())
                if(controls||!remoteVisible)IconButton(onClick={Calls.engine?.flip()},enabled=!state.switchingCamera,
                    modifier=Modifier.align(Alignment.BottomEnd).padding(6.dp).size(34.dp).background(CallGlass,CircleShape)){
                    Icon(Icons.Rounded.Cameraswitch,"Flip camera",tint=Color.White,modifier=Modifier.size(19.dp))
                }
            }
        }
        if(controls||!remoteVisible){
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(start=18.dp,end=18.dp,top=10.dp,bottom=12.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(state.contact.name,color=Color.White,fontSize=24.sp,fontWeight=FontWeight.SemiBold)
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(7.dp).background(if(state.connected)Mint else Quiet,CircleShape))
                            Spacer(Modifier.width(6.dp))
                            if(state.connected)CallDuration(state.started) else Text(state.status,color=Paper,fontSize=13.sp,maxLines=1)
                        }
                    }
                    if(state.canInvite)OverlayIcon(Icons.Rounded.Share,"Share new invite"){Calls.engine?.invite()}
                    if(remoteVisible)OverlayIcon(if(fillVideo)Icons.Rounded.FitScreen else Icons.Rounded.Fullscreen,if(fillVideo)"Fit entire video" else "Fill screen"){fillVideo=!fillVideo}
                    OverlayIcon(Icons.Rounded.Info,"Call details"){details=!details}
                }
                if(details)Surface(color=CallGlass,shape=RoundedCornerShape(16.dp),modifier=Modifier.padding(top=10.dp)){
                    Column(Modifier.padding(12.dp)){
                        Text(state.quality,color=Paper,fontSize=13.sp)
                        Text(state.metrics.ifBlank{"Measuring connection…"},color=Quiet,fontSize=12.sp)
                        Text("Opus · WebRTC",color=Quiet,fontSize=12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                if(previewVisible&&!state.connected&&!remoteVisible){
                    Row(Modifier.fillMaxWidth().padding(bottom=12.dp),horizontalArrangement=Arrangement.End){
                        OverlayIcon(Icons.Rounded.Cameraswitch,"Flip camera",enabled=!state.switchingCamera){Calls.engine?.flip()}
                    }
                }
                if(state.status!="Connected"&&state.connected)Text(state.status,color=Paper,fontSize=13.sp,modifier=Modifier.align(Alignment.CenterHorizontally).padding(bottom=10.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                    Surface(color=CallGlass,shape=RoundedCornerShape(32.dp),border=BorderStroke(1.dp,Color.White.copy(alpha=.13f))){
                        Row(Modifier.padding(horizontal=8.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(if(compact)10.dp else 6.dp),verticalAlignment=Alignment.CenterVertically){
                            Action(if(state.muted)Icons.Rounded.MicOff else Icons.Rounded.Mic,if(state.muted)"Unmute" else "Mute",state.muted){Calls.engine?.mute()}
                            Box{
                                Action(Icons.Rounded.VolumeUp,state.route,state.route=="Speaker"){routeMenu=true}
                                DropdownMenu(expanded=routeMenu,onDismissRequest={routeMenu=false}){
                                    state.routes.forEach{(id,label)->DropdownMenuItem(text={Text(label)},onClick={Calls.engine?.route(id);routeMenu=false})}
                                }
                            }
                            Action(if(state.camera)Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,"Camera",state.camera,onClick=onCamera)
                            Action(Icons.Rounded.CallEnd,"End",true,red=true,onClick=onEnd)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun OverlayIcon(icon:ImageVector,label:String,enabled:Boolean=true,onClick:()->Unit){
    IconButton(onClick=onClick,enabled=enabled,modifier=Modifier.padding(start=6.dp).size(42.dp).background(CallGlass,CircleShape)){
        Icon(icon,label,tint=Color.White,modifier=Modifier.size(21.dp))
    }
}
@Composable private fun Action(icon:ImageVector,label:String,active:Boolean,red:Boolean=false,onClick:()->Unit){
    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.width(66.dp)){
        FilledIconButton(onClick=onClick,modifier=Modifier.size(50.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=if(red)Color(0xFFE54A56)else if(active)Color(0xFFECEFF3) else Color.White.copy(alpha=.12f),contentColor=if(red)Color.White else if(active)Ink else Color.White)){
            Icon(icon,label,modifier=Modifier.size(25.dp))
        };Spacer(Modifier.height(5.dp));Text(label,fontSize=10.sp,color=Paper,maxLines=1)
    }
}
@Composable private fun CallDuration(start:Long){
    var elapsed by remember(start){mutableLongStateOf(0)}
    LaunchedEffect(start){while(true){elapsed=if(start==0L)0 else (System.currentTimeMillis()-start)/1000;delay(1000)}}
    Text("%02d:%02d".format(elapsed/60,elapsed%60),color=Paper,fontSize=13.sp)
}
@Composable private fun VideoSurface(track:VideoTrack,mirror:Boolean,overlay:Boolean,fill:Boolean,modifier:Modifier){
    val egl=Calls.engine?.egl?.eglBaseContext?:return
    val context=LocalContext.current
    val view=remember(track,egl,overlay){SurfaceViewRenderer(context).apply{
        if(overlay)setZOrderMediaOverlay(true)
        init(egl,null)
        setMirror(mirror)
        setScalingType(if(fill)org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL else org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
    }}
    DisposableEffect(track,view){runCatching{track.addSink(view)};onDispose{runCatching{track.removeSink(view)};view.release()}}
    AndroidView(factory={view},modifier=modifier,update={
        // The same track survives camera flips; update the renderer, not its identity.
        it.setMirror(mirror)
        it.setScalingType(if(fill)org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL else org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
    })
}
@Composable private fun SettingsScreen(onForget:()->Unit){
    val c=LocalContext.current
    var wifi by remember{mutableStateOf(Preferences.quality(c,true))}
    var mobile by remember{mutableStateOf(Preferences.quality(c,false))}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
        Spacer(Modifier.height(20.dp));Text("Video & audio quality",fontSize=20.sp,fontWeight=FontWeight.SemiBold)
        Text("Quality changes apply automatically when the network changes. Real FPS and resolution adapt to device and network conditions.",color=Quiet,fontSize=14.sp)
        QualityPicker("Wi-Fi (unmetered)",wifi){wifi=it;Preferences.setQuality(c,true,it)}
        QualityPicker("Mobile data / metered Wi-Fi",mobile){mobile=it;Preferences.setQuality(c,false,it)}
        Spacer(Modifier.height(20.dp));Text("Audio",fontSize=18.sp,fontWeight=FontWeight.SemiBold);Text("High-quality Opus with echo cancellation. Uncompressed PCM is not enabled in this first native build.",color=Quiet)
        Spacer(Modifier.height(28.dp));TextButton(onClick=onForget){Text("Forget saved room password")};Text("CaraTiempo 0.1.2",color=Quiet)
    }
}
@Composable private fun QualityPicker(label:String,selected:Quality,onPick:(Quality)->Unit){
    Spacer(Modifier.height(24.dp));Text(label,fontWeight=FontWeight.SemiBold)
    Quality.entries.forEach{q->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=q==selected,onClick={onPick(q)});Text(q.label)}}
}
