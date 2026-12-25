package com.caratiempo.wear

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
        val required=mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)required.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=required.filter{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isEmpty())launch(dial)else{pending=dial;permissions.launch(missing.toTypedArray())}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        CallDiagnostics.recover(this)
        // Do not force the watch screen to stay awake; the voice service owns the call.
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
        suspend fun refresh(credential:String){
            val me=AccountApi.request("me",credential).getString("username")
            val contacts=AccountApi.request("friends",credential).optJSONArray("friends").objects().filter{it.optString("status")=="accepted"}
            val calls=AccountApi.request("calls",credential).optJSONArray("calls").objects().filter{it.optInt("video")==0}
            if(token==credential){username=me;friends=contacts;incoming=calls}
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=23.dp,vertical=25.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("CaraTiempo",fontWeight=FontWeight.Bold,fontSize=18.sp,color=Mint)
            if(token.isEmpty()){
                Text("Sign in",fontSize=17.sp,fontWeight=FontWeight.Medium)
                OutlinedTextField(username,{username=it.trim()},label={Text("Username",fontSize=11.sp)},singleLine=true,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(password,{password=it},label={Text("Password",fontSize=11.sp)},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                Button(enabled=!busy&&username.length>=3&&password.length>=8,onClick={action{
                    val response=AccountApi.login(this@MainActivity,username,password,false)
                    val session=response.getString("token")
                    if(!SecretStore.save(this@MainActivity,session,"account_session"))throw IllegalStateException("Could not save login securely")
                    token=session;password="";refresh(session)
                }},modifier=Modifier.fillMaxWidth()){Text("Sign in")}
            }else{
                Text("@"+username,color=Quiet,fontSize=12.sp)
                if(incoming.isNotEmpty()){
                    Text("Incoming voice calls",fontSize=12.sp,color=Mint)
                    incoming.forEach{c->Button(enabled=!busy,onClick={onCall(Dial(token,c.getString("username"),room=c.getString("id")))},modifier=Modifier.fillMaxWidth()){Text("Join "+c.getString("username"),maxLines=1)}}
                }
                Text("Contacts",fontWeight=FontWeight.Medium)
                if(friends.isEmpty()&&!busy)Text("Add contacts on your phone.",fontSize=12.sp,textAlign=TextAlign.Center,color=Quiet)
                friends.forEach{f->
                    Button(enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=Panel,contentColor=Color.White),
                        onClick={onCall(Dial(token,f.getString("username"),contact=f.getString("id")))},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(26.dp).background(Color(0xFF2C5148),CircleShape),contentAlignment=Alignment.Center){Text(f.getString("username").take(1).uppercase(),color=Mint,fontSize=13.sp)}
                            Spacer(Modifier.width(8.dp));Text(f.getString("username"),modifier=Modifier.weight(1f),maxLines=1)
                            Text("Call",fontSize=11.sp,color=Mint)
                        }
                    }
                }
                OutlinedButton(enabled=!busy,onClick={action{refresh(token)}},modifier=Modifier.fillMaxWidth()){Text("Refresh")}
                TextButton(enabled=!busy,onClick={action{AccountApi.request("logout",token,JSONObject());SecretStore.clear(this@MainActivity,"account_session");token="";username="";friends=emptyList();incoming=emptyList()}}){Text("Sign out",fontSize=12.sp)}
                Text("No incoming call alerts",color=Quiet,fontSize=10.sp)
            }
            OutlinedButton(onClick=onMicTest,modifier=Modifier.fillMaxWidth()){Text("Test mic")}
            if(busy)CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
            val info=permissionError.ifBlank{message.ifBlank{if(callStatus=="Ready")"" else callStatus}}
            if(info.isNotBlank())Text(info,color=Quiet,fontSize=12.sp,textAlign=TextAlign.Center)
            val diagnostic=CallDiagnostics.report(this@MainActivity)
            if(diagnostic.isNotEmpty())Text("Last call: "+diagnostic,color=Quiet,fontSize=11.sp,textAlign=TextAlign.Center)
            Text("v"+BuildConfig.VERSION_NAME,color=Quiet,fontSize=10.sp)
        }
    }
}

@Composable private fun CallPage(state:CallState,onEnd:()->Unit){
    var routes by remember{mutableStateOf(false)}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(state.connected,state.started){while(state.connected){now=System.currentTimeMillis();delay(1000)}}
    val seconds=((now-state.started)/1000).coerceAtLeast(0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=21.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
        Box(Modifier.size(42.dp).background(Color(0xFF2B4F47),CircleShape),contentAlignment=Alignment.Center){
            Text(state.contact.name.take(1).uppercase(),color=Mint,fontSize=23.sp,fontWeight=FontWeight.Medium)
        }
        Text(state.contact.name,fontWeight=FontWeight.SemiBold,fontSize=18.sp,maxLines=1)
        Text(if(state.connected)String.format("%02d:%02d",seconds/60,seconds%60)else state.status,color=Mint,fontSize=13.sp,textAlign=TextAlign.Center)
        if(state.metrics.isNotEmpty())Text(state.metrics,color=Quiet,fontSize=11.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            Button(onClick={Calls.engine?.mute()},enabled=Calls.engine!=null,modifier=Modifier.weight(1f).heightIn(min=44.dp),
                colors=ButtonDefaults.buttonColors(containerColor=if(state.muted)Mint else Panel,contentColor=if(state.muted)Ink else Color.White),contentPadding=PaddingValues(4.dp)){
                Text(if(state.muted)"Unmute" else "Mute",fontSize=12.sp)
            }
            Button(onClick={routes=!routes},modifier=Modifier.weight(1f).heightIn(min=44.dp),colors=ButtonDefaults.buttonColors(containerColor=Panel,contentColor=Color.White),contentPadding=PaddingValues(4.dp)){
                Text(state.route,fontSize=11.sp,maxLines=1)
            }
        }
        if(routes){
            state.routes.forEach{(id,name)->OutlinedButton(onClick={Calls.engine?.route(id);routes=false},modifier=Modifier.fillMaxWidth()){Text(name)}}
            if(state.routes.isEmpty())Text("No route available",fontSize=11.sp)
        }
        Button(onClick=onEnd,modifier=Modifier.fillMaxWidth().heightIn(min=46.dp),
            shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=Red,contentColor=Ink)){Text("End call",fontWeight=FontWeight.Bold)}
    }
}
