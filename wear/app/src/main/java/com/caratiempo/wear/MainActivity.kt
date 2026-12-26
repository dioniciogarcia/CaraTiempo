package com.caratiempo.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Who is on screen; [room] is set when answering a call instead of placing one. */
private data class Dial(val token:String,val contact:Contact,val room:String="")

class MainActivity:ComponentActivity(){
    private var profile by mutableStateOf<Dial?>(null)
    private var wifiPhase by mutableStateOf(WifiPhase.Idle)
    /** Call was tapped. Looking at a profile never starts one. */
    private var calling by mutableStateOf(false)
    private var viaPhone by mutableStateOf(false)
    /** Handed to the call service; the photo stays until the call screen takes over. */
    private var starting by mutableStateOf(false)
    private var options by mutableStateOf(false)
    private var pending:Dial?=null
    private var pendingPhone=false
    private var returningFromSettings=false
    private fun show(dial:Dial,call:Boolean=false){
        if(Calls.state.value.active||CallNetwork.serviceOwned||pending!=null)return
        error="";calling=false;viaPhone=false;options=false;returningFromSettings=false
        profile=dial
        prepare(dial)
        if(call)call(false)
    }
    private fun prepare(dial:Dial){
        wifiPhase=WifiPhase.Connecting
        CallDiagnostics.stage(this,"Requesting watch Wi-Fi")
        // Never start a microphone foreground service inside a network callback: this only changes what is shown.
        // The screen itself starts the call afterwards, and only when Call was tapped.
        try{
            CallNetwork.request(this){phase->
                if(profile!=dial)return@request
                wifiPhase=phase
                if(phase==WifiPhase.Idle)calling=false
                CallDiagnostics.stage(this,"Watch Wi-Fi: "+phase.name)
            }
        }catch(e:Exception){
            CallNetwork.release()
            wifiPhase=WifiPhase.Unavailable
            CallDiagnostics.finish(this,"Wi-Fi request failed: "+e.javaClass.simpleName)
        }
    }
    private fun close(){
        profile=null
        calling=false
        options=false
        returningFromSettings=false
        if(!CallNetwork.serviceOwned){CallNetwork.release();CallDiagnostics.finish(this)}
    }
    private fun cancel(){
        // Someone who is ringing goes back to the ringing screen; otherwise the profile stays.
        if(profile?.room?.isNotEmpty()==true)close() else{calling=false;CallDiagnostics.finish(this)}
    }
    private fun wifiSettings(){
        CallNetwork.release()
        wifiPhase=WifiPhase.Unavailable
        returningFromSettings=true
        CallDiagnostics.stage(this,"Opening watch Wi-Fi settings")
        try{
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }catch(_:Exception){
            try{startActivity(Intent("com.google.android.clockwork.settings.connectivity.wifi.ADD_NETWORK_SETTINGS"))}
            catch(_:Exception){returningFromSettings=false;error="Open Wi-Fi in the watch's settings, then try again."}
        }
    }
    override fun onResume(){
        super.onResume()
        if(returningFromSettings){
            returningFromSettings=false
            wifiPhase=WifiPhase.Unavailable
            CallDiagnostics.stage(this,"Returned from Wi-Fi settings; awaiting retry")
        }
    }
    override fun onStop(){
        // Leaving the app gives up the wait, so a call can never start later by surprise.
        if(profile!=null&&!returningFromSettings&&!CallNetwork.serviceOwned){
            CallNetwork.release()
            wifiPhase=WifiPhase.Idle
            calling=false
            CallDiagnostics.finish(this)
        }
        super.onStop()
    }
    override fun onDestroy(){
        if(profile!=null)close()
        super.onDestroy()
    }
    private var error by mutableStateOf("")
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val dial=pending;pending=null
        if(dial==null||profile!=dial)return@registerForActivityResult
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)go(dial,pendingPhone)
        else error="Allow the microphone to call"
    }
    private fun call(phone:Boolean){
        val dial=profile?:return
        if(calling&&wifiPhase!=WifiPhase.Unavailable||starting||pending!=null)return
        error=""
        val required=mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)required.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=required.filter{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isEmpty())go(dial,phone)else{pending=dial;pendingPhone=phone;permissions.launch(missing.toTypedArray())}
    }
    private fun go(dial:Dial,phone:Boolean){
        CallDiagnostics.begin(this,if(phone)"Calling through the phone" else "Waiting for watch Wi-Fi")
        viaPhone=phone
        calling=true
        if(phone)CallNetwork.release()
        else if(wifiPhase==WifiPhase.Idle||wifiPhase==WifiPhase.Unavailable)prepare(dial)
    }
    private fun retry(){options=false;error="";profile?.let{prepare(it)}}
    private fun launch(dial:Dial){
        if(profile!=dial||!calling||starting||!(viaPhone||CallNetwork.onWifi)||!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        CallDiagnostics.stage(this,"Starting call after network choice")
        starting=true
        CallNetwork.claimForService()
        try{
            startForegroundService(Intent(this,CallService::class.java).putExtra("token",dial.token).putExtra("name",dial.contact.name)
                .putExtra("contact",if(dial.room.isEmpty())dial.contact.id else "").putExtra("room",dial.room))
        }catch(e:Exception){
            CallNetwork.release();starting=false;profile=null;calling=false
            CallDiagnostics.finish(this,"Microphone service start failed: "+e.javaClass.simpleName);error="Open CaraTiempo and try again."
        }
    }
    private var resting by mutableStateOf(false)
    private var minute by mutableLongStateOf(0)
    private var shortcut by mutableStateOf<String?>(null)
    private val ambient=object:AmbientLifecycleObserver.AmbientLifecycleCallback{
        override fun onEnterAmbient(ambientDetails:AmbientLifecycleObserver.AmbientDetails){minute++;resting=true}
        override fun onUpdateAmbient(){minute++}
        override fun onExitAmbient(){resting=false}
    }
    /** Only our own tile knows the key, so no other app can place calls this way. */
    private fun readShortcut(intent:Intent?){
        val id=intent?.getStringExtra("call")?:return
        if(intent.getStringExtra("key")==QuickContacts.key(this))shortcut=id
        intent.removeExtra("call")
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);readShortcut(intent)}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        CallDiagnostics.recover(this)
        if(savedInstanceState==null)readShortcut(intent)
        // Lets the call stay visible, dimmed, when the wrist goes down. The screen is never forced to stay bright.
        runCatching{lifecycle.addObserver(AmbientLifecycleObserver(this,ambient))}
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Sky,background=Color.Black,surface=RowBlue,onSurface=Color.White,error=EndRed)){
                val state by Calls.state.collectAsStateWithLifecycle()
                val owner=LocalLifecycleOwner.current
                val scope=rememberCoroutineScope()
                val account=remember{WatchAccount(applicationContext,scope)}
                var sound by remember{mutableStateOf(false)}
                var micTest by remember{mutableStateOf(false)}
                var now by remember{mutableLongStateOf(System.currentTimeMillis())}
                val placing=starting||calling&&(viaPhone||wifiPhase!=WifiPhase.Unavailable)
                val home=rememberSaveableStateHolder()
                LaunchedEffect(account.token,state.active,placing,owner){
                    if(!state.active&&!placing)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){account.poll()}
                }
                LaunchedEffect(state.connected,state.started,resting){while(state.connected&&!resting){now=System.currentTimeMillis();delay(1000)}}
                LaunchedEffect(state.active){if(state.active)micTest=false else sound=false}
                LaunchedEffect(profile,calling,viaPhone,wifiPhase,resting){
                    val dial=profile
                    if(dial==null||!calling||resting||!(viaPhone||wifiPhase==WifiPhase.Ready))return@LaunchedEffect
                    delay(300)
                    owner.lifecycle.withResumed{launch(dial)}
                }
                LaunchedEffect(starting,state.active){
                    if(!starting)return@LaunchedEffect
                    if(!state.active)delay(2000)
                    starting=false;calling=false;profile=null
                }
                LaunchedEffect(account.token){if(account.token.isEmpty()&&profile!=null)close()}
                LaunchedEffect(shortcut){
                    val id=shortcut?:return@LaunchedEffect
                    shortcut=null
                    account.contacts.firstOrNull{it.id==id}?.takeIf{account.token.isNotEmpty()}?.let{show(Dial(account.token,it))}
                }
                fun caller(call:Ringing)=account.contacts.firstOrNull{it.username.isNotEmpty()&&it.username==call.username}?:Contact("",call.name,call.username)
                val ringing=account.incoming.firstOrNull()
                val shown=profile
                val profileView:@Composable ()->Unit={
                    if(shown!=null){
                        // Shown fresh, so a photo or name changed on the phone appears here too.
                        val contact=account.contacts.firstOrNull{it.id==shown.contact.id}?:shown.contact
                        val leave={if(options)options=false else close()}
                        BackHandler{leave()}
                        key(shown,options){BasicSwipeToDismissBox(onDismissed={leave()},state=rememberSwipeToDismissBoxState()){background->
                            if(background)Box(Modifier.fillMaxSize().background(Color.Black))
                            else if(options)WifiOptions(error,{retry()},{wifiSettings()},{options=false;error=""})
                            else ProfileScreen(contact,if(viaPhone&&calling)WifiPhase.Ready else wifiPhase,calling,shown.room.isNotEmpty(),error,{call(false)},{call(true)},{error="";options=true},{cancel()})
                        }}
                    }
                }
                CompositionLocalProvider(LocalPhotos provides account.photos){Box(Modifier.fillMaxSize().background(Color.Black)){
                    when{
                        resting->RestingScreen(state,remember(minute){shortTime(this@MainActivity)})
                        state.active&&sound->{
                            BackHandler{sound=false}
                            BasicSwipeToDismissBox(onDismissed={sound=false},state=rememberSwipeToDismissBoxState()){background->
                                if(background)CallScreen(state,now,false,{},{},{}) else SoundScreen(state){Calls.engine?.route(it);sound=false}
                            }
                        }
                        state.active->CallScreen(state,now,Calls.engine!=null,{Calls.engine?.mute()},{sound=true}){startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}
                        shown!=null&&placing->profileView()
                        account.token.isEmpty()->SignInScreen(account.busy,error.ifEmpty{account.message}){name,password->account.signIn(name,password)}
                        ringing!=null&&shown?.room.isNullOrEmpty()->IncomingScreen(ringing.name,{show(Dial(account.token,caller(ringing),ringing.id),call=true)}){account.decline(ringing)}
                        shown!=null->profileView()
                        // An incoming call takes over from the test, which stops by itself.
                        micTest->BasicSwipeToDismissBox(onDismissed={micTest=false},state=rememberSwipeToDismissBoxState()){background->
                            if(background)Box(Modifier.fillMaxSize().background(Color.Black)) else MicTestScreen{micTest=false}
                        }
                        else->{
                            val ended=state.status.takeUnless{it=="Ready"||it=="Call ended"}.orEmpty()
                            val last=CallDiagnostics.report(this@MainActivity)
                            home.SaveableStateProvider("home"){HomeScreen(account.contacts,account.loaded,account.busy,error.ifEmpty{account.message.ifEmpty{ended}},account.username,
                                "Open the app to see incoming calls.\nVersion ${BuildConfig.VERSION_NAME}"+if(last.isEmpty())"" else "\nLast call: $last",
                                {error="";show(Dial(account.token,it))},{micTest=true},{account.signOut()},account.continuation?.name.orEmpty()){
                                    val taking=account.continuation
                                    if(taking!=null)scope.launch{try{
                                        AccountApi.request("calls/transfer",account.token,org.json.JSONObject().put("id",taking.id))
                                        show(Dial(account.token,caller(taking),taking.id),call=true)
                                    }catch(e:Exception){error=e.message?:"Transfer unavailable"}}
                                }}
                        }
                    }
                }}
            }
        }
    }
}
