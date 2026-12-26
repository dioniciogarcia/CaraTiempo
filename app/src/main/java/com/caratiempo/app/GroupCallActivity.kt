package com.caratiempo.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray
import org.webrtc.SurfaceViewRenderer
import org.webrtc.RendererCommon

/** The activity is only a view; the foreground service owns the call and all of its media. */
class GroupCallActivity:ComponentActivity(){
    companion object{
        internal val active:Boolean get()=NativeGroups.state.value.room.isNotEmpty()
        internal fun intent(c:Context,room:String="",video:Boolean=false)=Intent(c,GroupCallActivity::class.java).putExtra("room",room).putExtra("video",video)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val room=intent.getStringExtra("room").orEmpty()
        val token=SecretStore.read(this,"account_session")
        if(Calls.state.value.active||token.isEmpty()||(!active&&!room.matches(Regex("[0-9a-fA-F-]{36}")))){finish();return}
        if(!active){
            if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){finish();return}
            NativeGroups.state.value=NativeGroupState(room=room,video=intent.getBooleanExtra("video",false))
            startForegroundService(Intent(this,GroupCallService::class.java).putExtra("room",room).putExtra("video",intent.getBooleanExtra("video",false)))
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor=android.graphics.Color.rgb(13,17,27);window.navigationBarColor=window.statusBarColor
        setContent{
            CaraTheme(dark=true){
                val state by NativeGroups.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.room){if(state.room.isEmpty())finish()}
                BackHandler{moveTaskToBack(true)}
                GroupScreen(state,token,{moveTaskToBack(true)},{startService(Intent(this,GroupCallService::class.java).setAction("end"))})
            }
        }
    }
}

@Composable private fun GroupScreen(state:NativeGroupState,token:String,minimize:()->Unit,end:()->Unit){
    val scope=rememberCoroutineScope()
    var invite by remember{mutableStateOf(false)}
    var choices by remember{mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by remember{mutableStateOf(setOf<String>())}
    var space by remember{mutableIntStateOf(0)}
    var message by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var audioRoutes by remember{mutableStateOf(false)}
    val engine=NativeGroups.engine
    Column(Modifier.fillMaxSize().background(Color(0xFF0D111B)).safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(if(state.video)"Group video call" else "Group voice call",style=MaterialTheme.typography.titleLarge,color=Color.White)
                Text(state.status,color=Color(0xFFAEBBD0))
            }
            TextButton(onClick=minimize){Text("Minimize")}
        }
        Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
            val tiles=state.tiles
            if(tiles.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
            else tiles.chunked(2).forEach{row->
                Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    row.forEach{ tile->key(tile.id){
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Color(0xFF233047)).then(if(state.speaker==tile.id)Modifier.border(3.dp,Color(0xFF8DEBC1),RoundedCornerShape(20.dp))else Modifier),contentAlignment=Alignment.Center){
                            val track=tile.track
                            val egl=engine?.egl?.eglBaseContext
                            if(track!=null&&tile.camera&&egl!=null){
                                val context=LocalContext.current
                                val renderer=remember(track,egl){SurfaceViewRenderer(context).apply{init(egl,null);setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)}}
                                DisposableEffect(track,renderer){runCatching{track.addSink(renderer)};onDispose{runCatching{track.removeSink(renderer)};renderer.release()}}
                                AndroidView(factory={renderer},modifier=Modifier.fillMaxSize(),update={it.setMirror(tile.local&&state.front)})
                            }else Text(tile.name.take(1).uppercase(),style=MaterialTheme.typography.displayMedium,color=Color(0xFFBFD4F8))
                            Text(tile.name+(if(state.speaker==tile.id)" · Speaking" else ""),Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0xDD0D111B),RoundedCornerShape(8.dp)).padding(6.dp),color=Color.White)
                        }
                    }}
                }
            }
        }
        if(message.isNotBlank())Text(message,color=Color(0xFFFFB5A8))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={engine?.mute()},modifier=Modifier.weight(1f)){Text(if(state.muted)"Unmute" else "Mute")}
            if(state.video)OutlinedButton(onClick={engine?.toggleCamera()},modifier=Modifier.weight(1f)){Text(if(state.camera)"Camera off" else "Camera on")}
            OutlinedButton(onClick={audioRoutes=true},modifier=Modifier.weight(1f)){Text(state.route.ifBlank{"Audio"})}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(state.camera)OutlinedButton(onClick={engine?.flip()}){Text("Flip")}
            Button(enabled=!busy,onClick={
                busy=true;message=""
                scope.launch{
                    try{
                        val roster=AccountApi.request("groups/info?id="+state.room,token).optJSONArray("members").objects()
                        space=4-roster.size
                        if(space<=0){message="Group limit is four people";return@launch}
                        choices=AccountApi.request("friends",token).optJSONArray("friends").objects().filter{p->p.optString("status")=="accepted"&&roster.none{it.optString("id")==p.optString("id")}}
                        selected=emptySet();invite=true
                    }catch(e:Exception){message=e.message?:"Could not load contacts"}finally{busy=false}
                }
            },modifier=Modifier.weight(1f)){Text("Add people")}
            Button(onClick=end,colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFBF394B)),modifier=Modifier.weight(1f)){Text("Leave")}
        }
    }
    if(audioRoutes)AlertDialog(onDismissRequest={audioRoutes=false},title={Text("Audio output")},text={Column{state.routes.forEach{(id,name)->TextButton(onClick={engine?.route(id);audioRoutes=false}){Text(name)}}}},confirmButton={TextButton(onClick={audioRoutes=false}){Text("Close")}})
    if(invite)AlertDialog(onDismissRequest={if(!busy)invite=false},title={Text("Invite contacts")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            Text("You can add $space more.")
            if(choices.isEmpty())Text("No other contacts available")
            choices.forEach{p->
                val id=p.optString("id")
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(id in selected,onCheckedChange={on->if(on&&selected.size<space)selected=selected+id else if(!on)selected=selected-id});Text(p.optString("displayName").ifBlank{p.optString("username")})}
            }
            if(message.isNotBlank())Text(message,color=Color(0xFFFFB5A8))
        }
    },confirmButton={TextButton(enabled=selected.isNotEmpty()&&!busy,onClick={
        busy=true;message=""
        scope.launch{try{AccountApi.request("groups/invite",token,JSONObject().put("id",state.room).put("ids",JSONArray(selected.toList())));invite=false;message="Invitations sent"}catch(e:Exception){message=e.message?:"Could not invite contacts"}finally{busy=false}}
    }){Text("Invite")}},dismissButton={TextButton(enabled=!busy,onClick={invite=false}){Text("Cancel")}})
}
