package com.caratiempo.tv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val Mint=Color(0xFF91E6CD)
private val Ink=Color(0xFF050909)
private val Panel=Color(0xFF182524)
private val Quiet=Color(0xFFB0C2BD)
private val Red=Color(0xFFFF6868)
private data class Dial(val token:String,val name:String,val contact:String="",val room:String="")

class MainActivity:ComponentActivity(){
    private var pending:Dial?=null
    private var error by mutableStateOf("")
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val dial=pending;pending=null
        if(dial!=null&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)launch(dial)
        else error="Allow microphone access to call."
    }
    private fun launch(dial:Dial){
        try{
            startForegroundService(Intent(this,CallService::class.java).putExtra("token",dial.token).putExtra("name",dial.name).putExtra("contact",dial.contact).putExtra("room",dial.room))
        }catch(_:Exception){error="Open CaraTiempo and try again."}
    }
    private fun dial(dial:Dial){
        if(Calls.state.value.active||pending!=null)return
        error=""
        val required=mutableListOf(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=31)required.add(Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)required.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=required.filter{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isEmpty())launch(dial)else{pending=dial;permissions.launch(missing.toTypedArray())}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        CallDiagnostics.recover(this)
        // Voice calls continue without keeping the television display awake.
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Mint,onPrimary=Ink,background=Ink,surface=Panel,onSurface=Color.White,error=Red)){
                val state by Calls.state.collectAsStateWithLifecycle()
                var microphoneTest by remember{mutableStateOf(false)}
                LaunchedEffect(state.active){if(state.active)microphoneTest=false}
                Surface(Modifier.fillMaxSize(),color=Ink){
                    if(state.active)CallPage(state){startService(Intent(this,CallService::class.java).setAction("end"))}
                    else if(microphoneTest)MicTestScreen{microphoneTest=false}
                    else Home(state.status,error,::dial){microphoneTest=true}
                }
            }
        }
    }
    @Composable private fun Home(callStatus:String,permissionError:String,onCall:(Dial)->Unit,onMicTest:()->Unit){
        val scope=rememberCoroutineScope()
        var token by remember{mutableStateOf(SecretStore.read(this,"account_session"))}
        var username by remember{mutableStateOf("")}
        var password by remember{mutableStateOf("")}
        var message by remember{mutableStateOf("")}
        var busy by remember{mutableStateOf(false)}
        var friends by remember{mutableStateOf(emptyList<JSONObject>())}
        var incoming by remember{mutableStateOf(emptyList<JSONObject>())}
        var continuation by remember{mutableStateOf<JSONObject?>(null)}
        suspend fun refresh(credential:String){
            val me=AccountApi.request("me",credential).getString("username")
            val contacts=AccountApi.request("friends",credential).optJSONArray("friends").objects().filter{it.optString("status")=="accepted"}
            val calls=AccountApi.request("calls",credential).optJSONArray("calls").objects().filter{it.optInt("video")==0}
            val active=runCatching{AccountApi.request("calls/continuation",credential).optJSONObject("call")}.getOrNull()
            if(token==credential){username=me;friends=contacts;incoming=calls;continuation=active}
        }
        fun action(block:suspend ()->Unit){
            if(busy)return
            busy=true;message=""
            scope.launch{
                try{block()}catch(e:CancellationException){throw e}
                catch(e:Exception){
                    if(e is AccountError&&e.status==401){SecretStore.clear(this@MainActivity,"account_session");token="";friends=emptyList();incoming=emptyList()}
                    message=e.message?:"Could not reach server"
                }finally{busy=false}
            }
        }
        LaunchedEffect(token){if(token.isNotEmpty())action{refresh(token)}}
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(token,lifecycle){
            if(token.isNotBlank())lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
                while(true){
                    delay(5000)
                    val credential=token
                    try{
                        val calls=AccountApi.request("calls",credential).optJSONArray("calls").objects().filter{it.optInt("video")==0}
                        val active=runCatching{AccountApi.request("calls/continuation",credential).optJSONObject("call")}.getOrNull()
                        if(token==credential){incoming=calls;continuation=active}
                    }catch(e:CancellationException){throw e}catch(_:Exception){}
                }
            }
        }
        val focus=remember(token){FocusRequester()}
        Row(Modifier.fillMaxSize().padding(horizontal=48.dp,vertical=32.dp),horizontalArrangement=Arrangement.spacedBy(40.dp)){
            Column(Modifier.weight(0.85f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("CaraTiempo",fontWeight=FontWeight.SemiBold,fontSize=36.sp,color=Mint)
                Text("Voice calls",fontSize=23.sp,color=Color.White)
                Text("Direct, encrypted audio with your contacts.",fontSize=16.sp,color=Quiet)
                TvButton("Microphone test",Modifier.fillMaxWidth(),onClick=onMicTest)
                Spacer(Modifier.weight(1f))
                Text("Connect a compatible headset or microphone in your TV’s settings.",fontSize=14.sp,color=Quiet)
                val diagnostic=CallDiagnostics.report(this@MainActivity)
                if(diagnostic.isNotEmpty())Text("Last call: "+diagnostic,color=Quiet,fontSize=13.sp)
                Text("TV preview · v"+BuildConfig.VERSION_NAME,color=Quiet,fontSize=12.sp)
            }
            Column(Modifier.weight(1.4f).fillMaxHeight().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                if(token.isEmpty()){
                    Text("Sign in",fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                    Text("Use your existing CaraTiempo account.",color=Quiet,fontSize=16.sp)
                    OutlinedTextField(username,{username=it.trim()},label={Text("Username")},singleLine=true,modifier=Modifier.fillMaxWidth().focusRequester(focus))
                    OutlinedTextField(password,{password=it},label={Text("Password")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                    TvButton("Sign in",enabled=!busy&&username.length>=3&&password.length>=8){
                        action{
                            val response=AccountApi.login(this@MainActivity,username,password,false)
                            val session=response.getString("token")
                            if(!SecretStore.save(this@MainActivity,session,"account_session"))throw IllegalStateException("Could not save login securely")
                            token=session;password="";refresh(session)
                        }
                    }
                }else{
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("Contacts",fontWeight=FontWeight.SemiBold,fontSize=26.sp,modifier=Modifier.weight(1f))
                        TvButton("Refresh",Modifier.focusRequester(focus),enabled=!busy){action{refresh(token)}}
                        TvButton("Sign out",enabled=!busy){action{AccountApi.request("logout",token,JSONObject());SecretStore.clear(this@MainActivity,"account_session");token="";username="";friends=emptyList();incoming=emptyList()}}
                    }
                    Text("@"+username,color=Quiet,fontSize=16.sp)
                    continuation?.takeIf{!it.optBoolean("video")}?.let{c->TvButton("Continue call on TV",Modifier.fillMaxWidth(),enabled=!busy,accent=true){action{
                        AccountApi.request("calls/transfer",token,JSONObject().put("id",c.getString("id")))
                        onCall(Dial(token,c.optString("displayName").ifBlank{c.optString("username")},room=c.getString("id")))
                    }}}
                    if(incoming.isNotEmpty()){
                        Text("Incoming voice calls",fontSize=19.sp,color=Mint)
                        incoming.forEach{c->TvButton("Answer "+c.getString("username"),Modifier.fillMaxWidth(),enabled=!busy,accent=true){onCall(Dial(token,c.getString("username"),room=c.getString("id")))}}
                    }
                    if(friends.isEmpty()&&!busy)Text("Add contacts on your phone or website.",fontSize=17.sp,color=Quiet)
                    friends.forEach{f->TvButton(f.getString("username")+"   ·   Call",Modifier.fillMaxWidth(),enabled=!busy){onCall(Dial(token,f.getString("username"),contact=f.getString("id"))) }}
                }
                if(busy)CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                val info=permissionError.ifBlank{message.ifBlank{if(callStatus=="Ready")"" else callStatus}}
                if(info.isNotBlank())Text(info,color=Quiet,fontSize=16.sp)
            }
        }
        LaunchedEffect(token){runCatching{focus.requestFocus()}}
    }
}

@Composable private fun TvButton(label:String,modifier:Modifier=Modifier,enabled:Boolean=true,accent:Boolean=false,danger:Boolean=false,onClick:()->Unit){
    var focused by remember{mutableStateOf(false)}
    val shape=RoundedCornerShape(12.dp)
    Button(onClick=onClick,enabled=enabled,shape=shape,
        modifier=modifier.heightIn(min=52.dp).onFocusChanged{focused=it.hasFocus}.border(2.dp,if(focused)Color.White else Color.Transparent,shape),
        colors=ButtonDefaults.buttonColors(containerColor=if(danger)Red else if(focused||accent)Mint else Panel,contentColor=if(danger||focused||accent)Ink else Color.White)){
        Text(label,fontSize=17.sp)
    }
}
@Composable private fun CallPage(state:CallState,onEnd:()->Unit){
    var routes by remember{mutableStateOf(false)}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    val focus=remember{FocusRequester()}
    LaunchedEffect(Unit){runCatching{focus.requestFocus()}}
    LaunchedEffect(state.connected,state.started){while(state.connected){now=System.currentTimeMillis();delay(1000)}}
    val seconds=((now-state.started)/1000).coerceAtLeast(0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(40.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
        Box(Modifier.size(88.dp).background(Color(0xFF2B4F47),CircleShape),contentAlignment=Alignment.Center){
            Text(state.contact.name.take(1).uppercase(),color=Mint,fontSize=44.sp,fontWeight=FontWeight.Medium)
        }
        Text(state.contact.name,fontWeight=FontWeight.SemiBold,fontSize=32.sp,maxLines=1)
        Text(if(state.connected)String.format("%02d:%02d",seconds/60,seconds%60)else state.status,color=Mint,fontSize=22.sp)
        if(state.metrics.isNotEmpty())Text(state.metrics,color=Quiet,fontSize=16.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){
            TvButton(if(state.muted)"Unmute" else "Mute",enabled=Calls.engine!=null,accent=state.muted){Calls.engine?.mute()}
            TvButton(state.route){routes=!routes}
            TvButton("End call",Modifier.focusRequester(focus),danger=true,onClick=onEnd)
        }
        if(routes){
            state.routes.forEach{(id,name)->TvButton(name){Calls.engine?.route(id);routes=false}}
        }
        if(state.audioInfo.isNotBlank())Text(state.audioInfo,color=Quiet,fontSize=16.sp,textAlign=TextAlign.Center)
    }
}
