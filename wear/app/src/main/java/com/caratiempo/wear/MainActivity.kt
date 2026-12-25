package com.caratiempo.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import kotlinx.coroutines.delay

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
                LaunchedEffect(account.token,state.active,owner){
                    if(!state.active)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){account.poll()}
                }
                LaunchedEffect(state.connected,state.started,resting){while(state.connected&&!resting){now=System.currentTimeMillis();delay(1000)}}
                LaunchedEffect(state.active){if(state.active)micTest=false else sound=false}
                LaunchedEffect(shortcut){
                    val id=shortcut?:return@LaunchedEffect
                    shortcut=null
                    account.contacts.firstOrNull{it.id==id}?.takeIf{account.token.isNotEmpty()}?.let{dial(Dial(account.token,it.name,contact=it.id))}
                }
                val ringing=account.incoming.firstOrNull()
                Box(Modifier.fillMaxSize().background(Color.Black)){
                    when{
                        resting->RestingScreen(state,remember(minute){shortTime(this@MainActivity)})
                        state.active&&sound->{
                            BackHandler{sound=false}
                            BasicSwipeToDismissBox(onDismissed={sound=false},state=rememberSwipeToDismissBoxState()){background->
                                if(background)CallScreen(state,now,false,{},{},{}) else SoundScreen(state){Calls.engine?.route(it);sound=false}
                            }
                        }
                        state.active->CallScreen(state,now,Calls.engine!=null,{Calls.engine?.mute()},{sound=true}){startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}
                        account.token.isEmpty()->SignInScreen(account.busy,error.ifEmpty{account.message}){name,password->account.signIn(name,password)}
                        ringing!=null->IncomingScreen(ringing.name,{account.take(ringing);dial(Dial(account.token,ringing.name,room=ringing.id))}){account.decline(ringing)}
                        // An incoming call takes over from the test, which stops by itself.
                        micTest->BasicSwipeToDismissBox(onDismissed={micTest=false},state=rememberSwipeToDismissBoxState()){background->
                            if(background)Box(Modifier.fillMaxSize().background(Color.Black)) else MicTestScreen{micTest=false}
                        }
                        else->{
                            val ended=state.status.takeUnless{it=="Ready"||it=="Call ended"}.orEmpty()
                            val last=CallDiagnostics.report(this@MainActivity)
                            HomeScreen(account.contacts,account.loaded,account.busy,error.ifEmpty{account.message.ifEmpty{ended}},account.username,
                                "Open the app to see incoming calls.\nVersion ${BuildConfig.VERSION_NAME}"+if(last.isEmpty())"" else "\nLast call: $last",
                                {dial(Dial(account.token,it.name,contact=it.id))},{micTest=true},{account.signOut()})
                        }
                    }
                }
            }
        }
    }
}
