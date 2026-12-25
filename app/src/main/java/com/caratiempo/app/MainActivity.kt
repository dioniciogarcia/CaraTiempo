package com.caratiempo.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val Ink=Color(0xFF101F24)
private val Panel=Color(0xFF1B3035)
private val Mint=Color(0xFFA1E9D0)
private val Quiet=Color(0xFFB3C6C7)
private val Paper=Color(0xFFF1F8F8)
class MainActivity:ComponentActivity(){
    private var pending:Pair<String,Boolean>?=null
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val p=pending;pending=null
        if(p!=null&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            startForegroundService(Intent(this,CallService::class.java).putExtra("password",p.first).putExtra("video",p.second))
        }else Calls.update{it.copy(status="Microphone permission is required")}
    }
    private fun start(pass:String,video:Boolean){
        pending=pass to video
        val needed=mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA,Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=needed.filter{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isEmpty()){pending=null;startForegroundService(Intent(this,CallService::class.java).putExtra("password",pass).putExtra("video",video))}
        else permissions.launch(missing.toTypedArray())
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Mint,onPrimary=Ink,background=Ink,surface=Panel,onSurface=Paper,onBackground=Paper,secondary=Quiet)){
                val state by Calls.state.collectAsStateWithLifecycle()
                var settings by remember{mutableStateOf(false)}
                var password by remember{mutableStateOf(SecretStore.read(this@MainActivity))}
                var rememberPassword by remember{mutableStateOf(password.isNotEmpty())}
                var showPassword by remember{mutableStateOf(false)}
                var video by remember{mutableStateOf(false)}
                var routeMenu by remember{mutableStateOf(false)}
                LaunchedEffect(state.invite){
                    val url=state.invite
                    if(url!=null&&state.active){
                        Calls.update{it.copy(invite=null)}
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Join my private call: "+url),"Invite Lucy"))
                    }
                }
                Surface(modifier=Modifier.fillMaxSize(),color=Ink){
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=20.dp,vertical=10.dp)){
                        if(!state.active){
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Text(if(settings)"Settings" else "CaraTiempo",fontSize=27.sp,fontWeight=FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick={settings=!settings}){Icon(if(settings)Icons.Rounded.Close else Icons.Rounded.Settings,if(settings)"Close settings" else "Settings")}
                            }
                            if(settings)SettingsScreen(onForget={SecretStore.clear(this@MainActivity);password="";rememberPassword=false}) else {
                                Spacer(Modifier.height(28.dp))
                                Text("Your private calls",fontSize=15.sp,color=Quiet)
                                Spacer(Modifier.height(16.dp))
                                Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(30.dp),modifier=Modifier.fillMaxWidth()){
                                    Column(Modifier.padding(24.dp).fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                                        Avatar("L",104)
                                        Spacer(Modifier.height(16.dp));Text("Lucy",fontSize=32.sp,fontWeight=FontWeight.SemiBold)
                                        Text("Invite by private link",color=Quiet,fontSize=14.sp)
                                        Spacer(Modifier.height(26.dp))
                                        Button(onClick={video=false;showPassword=true},modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(18.dp)){
                                            Icon(Icons.Rounded.Call,null);Spacer(Modifier.width(10.dp));Text("Call",fontSize=18.sp)
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        OutlinedButton(onClick={video=true;showPassword=true},modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,Color(0xFF4D6D70))){
                                            Icon(Icons.Rounded.Videocam,null);Spacer(Modifier.width(10.dp));Text("Video call",fontSize=18.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(24.dp));Text(state.status,color=Quiet,modifier=Modifier.align(Alignment.CenterHorizontally))
                                Spacer(Modifier.weight(1f))
                                Text("Encrypted peer-to-peer media",fontSize=13.sp,color=Quiet,modifier=Modifier.align(Alignment.CenterHorizontally))
                            }
                        }else{
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){Text(state.contact.name,fontSize=24.sp,fontWeight=FontWeight.SemiBold);Text(state.status,color=Quiet,fontSize=14.sp)}
                                if(state.canInvite)IconButton(onClick={Calls.engine?.invite()}){Icon(Icons.Rounded.Share,"Share new invite")}
                                IconButton(onClick={settings=!settings}){Icon(Icons.Rounded.Info,"Call details")}
                            }
                            if(settings){Text(state.quality,color=Quiet);Text(state.metrics.ifBlank{"Measuring connection…"},color=Quiet);Text("Opus audio · WebRTC",color=Quiet)}
                            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical=16.dp).clip(RoundedCornerShape(30.dp)).background(Panel),contentAlignment=Alignment.Center){
                                if(state.remoteCamera&&state.remote!=null)VideoSurface(state.remote!!,false,Modifier.fillMaxSize())
                                else Column(horizontalAlignment=Alignment.CenterHorizontally){
                                    Avatar("L",118);Spacer(Modifier.height(20.dp))
                                    Text(if(state.connected)"Lucy" else "Waiting for Lucy",fontSize=23.sp,fontWeight=FontWeight.Medium)
                                    if(state.connected)Duration(state.started)
                                }
                                if(state.camera&&state.local!=null)Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(116.dp,164.dp).clip(RoundedCornerShape(18.dp))){VideoSurface(state.local!!,true,Modifier.fillMaxSize())}
                                if(state.camera)IconButton(onClick={Calls.engine?.flip()},modifier=Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Ink.copy(alpha=.8f),CircleShape)){Icon(Icons.Rounded.Cameraswitch,"Flip camera")}
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.Top){
                                Action(if(state.muted)Icons.Rounded.MicOff else Icons.Rounded.Mic,if(state.muted)"Unmute" else "Mute",state.muted){Calls.engine?.mute()}
                                Box{
                                    Action(Icons.Rounded.VolumeUp,state.route,state.route=="Speaker"){routeMenu=true}
                                    DropdownMenu(expanded=routeMenu,onDismissRequest={routeMenu=false}){
                                        state.routes.forEach{(id,label)->DropdownMenuItem(text={Text(label)},onClick={Calls.engine?.route(id);routeMenu=false})}
                                    }
                                }
                                Action(if(state.camera)Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,"Camera",state.camera){
                                    if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)Calls.engine?.toggleCamera()
                                    else Calls.update{it.copy(status="Enable camera permission before your next call")}
                                }
                                Action(Icons.Rounded.CallEnd,"End",true,red=true){startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
                if(showPassword)AlertDialog(onDismissRequest={showPassword=false},title={Text("Open your room")},text={
                    Column{Text("Enter your existing room password. Lucy won't need it.");Spacer(Modifier.height(12.dp));OutlinedTextField(value=password,onValueChange={password=it},label={Text("Room password")},singleLine=true,visualTransformation=PasswordVisualTransformation());Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=rememberPassword,onCheckedChange={rememberPassword=it});Text("Remember on this phone")}}
                },confirmButton={TextButton(enabled=password.isNotBlank(),onClick={showPassword=false;settings=false;if(rememberPassword)SecretStore.save(this@MainActivity,password)else SecretStore.clear(this@MainActivity);start(password,video);if(!rememberPassword)password=""}){Text("Continue")}},dismissButton={TextButton(onClick={showPassword=false}){Text("Cancel")}})
            }
        }
    }
}
@Composable private fun Avatar(initial:String,size:Int){
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF366B70),Color(0xFF234A50)))),contentAlignment=Alignment.Center){Text(initial,fontSize=(size/2).sp,fontWeight=FontWeight.Light,color=Mint)}
}
@Composable private fun Action(icon:ImageVector,label:String,active:Boolean,red:Boolean=false,onClick:()->Unit){
    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.width(74.dp)){
        FilledIconButton(onClick=onClick,modifier=Modifier.size(59.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=if(red)Color(0xFFD84B5B)else if(active)Mint else Panel,contentColor=if(red)Color.White else if(active)Ink else Paper)){
            Icon(icon,label,modifier=Modifier.size(27.dp))
        };Spacer(Modifier.height(6.dp));Text(label,fontSize=12.sp,color=Quiet,maxLines=1)
    }
}
@Composable private fun Duration(start:Long){
    var elapsed by remember(start){mutableLongStateOf(0)}
    LaunchedEffect(start){while(true){elapsed=if(start==0L)0 else (System.currentTimeMillis()-start)/1000;delay(1000)}}
    Text("%02d:%02d".format(elapsed/60,elapsed%60),color=Quiet,modifier=Modifier.padding(top=8.dp))
}
@Composable private fun VideoSurface(track:VideoTrack,mirror:Boolean,modifier:Modifier){
    val egl=Calls.engine?.egl?.eglBaseContext?:return
    val context=LocalContext.current
    val view=remember(track,egl){SurfaceViewRenderer(context).apply{init(egl,null);setMirror(mirror);setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT);if(mirror)setZOrderMediaOverlay(true)}}
    DisposableEffect(track,view){runCatching{track.addSink(view)};onDispose{runCatching{track.removeSink(view)};view.release()}}
    AndroidView(factory={view},modifier=modifier)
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
        Spacer(Modifier.height(28.dp));TextButton(onClick=onForget){Text("Forget saved room password")};Text("CaraTiempo 0.1.1",color=Quiet)
    }
}
@Composable private fun QualityPicker(label:String,selected:Quality,onPick:(Quality)->Unit){
    Spacer(Modifier.height(24.dp));Text(label,fontWeight=FontWeight.SemiBold)
    Quality.entries.forEach{q->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=q==selected,onClick={onPick(q)});Text(q.label)}}
}
