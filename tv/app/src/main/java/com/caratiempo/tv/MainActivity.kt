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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private data class Dial(val token:String,val person:Person,val room:String="")

class MainActivity:ComponentActivity(){
    private var pending:Dial?=null
    /** Who the current call is with, for their photo. */
    private var latest by mutableStateOf<Dial?>(null)
    private var error by mutableStateOf("")
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val dial=pending;pending=null
        if(dial!=null&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)launch(dial)
        else error="Allow the microphone to make calls."
    }
    private fun launch(dial:Dial){
        try{
            startForegroundService(Intent(this,CallService::class.java).putExtra("token",dial.token).putExtra("name",dial.person.label).putExtra("contact",if(dial.room.isEmpty())dial.person.id else "").putExtra("room",dial.room))
        }catch(_:Exception){error="Open CaraTiempo and try again."}
    }
    private fun dial(dial:Dial){
        if(Calls.state.value.active||pending!=null)return
        error="";latest=dial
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
            MaterialTheme(colorScheme=darkColorScheme(primary=Sky,background=Color.Black,surface=Panel,onSurface=Ink,error=EndRed)){
                val state by Calls.state.collectAsStateWithLifecycle()
                val scope=rememberCoroutineScope()
                val account=remember{TvAccount(applicationContext,scope)}
                val focus=remember{FocusMap()}
                CompositionLocalProvider(LocalPhotos provides account.photos,LocalFocus provides focus){
                    Box(Modifier.fillMaxSize().background(Color.Black)){
                        if(state.active){
                            val known=latest?.person?.takeIf{it.label==state.contact.name}?:account.people.firstOrNull{it.label==state.contact.name}?:Person("",state.contact.name)
                            CallScreen(state,known,latest?.room?.isNotEmpty()==true,{Calls.engine?.mute()},{Calls.engine?.route(it)}){startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}
                        }else if(account.token.isEmpty())SignInScreen(account.busy,account.message){name,password->account.signIn(name,password)}
                        else SignedIn(account,state.status)
                    }
                }
            }
        }
    }
    @Composable private fun SignedIn(account:TvAccount,status:String){
        val focus=LocalFocus.current
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(account.token,lifecycle){lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){account.poll()}}
        var now by remember{mutableLongStateOf(System.currentTimeMillis())}
        LaunchedEffect(Unit){while(true){delay(60_000-System.currentTimeMillis()%60_000);now=System.currentTimeMillis()}}
        var person by remember{mutableStateOf<Person?>(null)}
        var settings by remember{mutableStateOf(false)}
        val wall=rememberLazyGridState()
        /** Where the remote goes back to when a person, the settings or an incoming call closes. */
        var home by remember{mutableStateOf("")}
        var behind by remember{mutableStateOf("")}
        val ringing=account.incoming.firstOrNull()
        val contacts=remember(account.people){Tiles.sort(account.people.filter{it.status=="accepted"})}
        val first=contacts.firstOrNull()?.let{"tile-"+it.id}?:"me"
        LaunchedEffect(person==null,settings,ringing?.id,account.loaded){
            if(ringing!=null){if(behind.isEmpty())behind=focus.last;return@LaunchedEffect}
            val back=behind;behind=""
            if(back.isNotEmpty())focus.go(back,if(settings)"nav-account" else if(person!=null)"person-call" else first,"me")
            else if(settings)focus.go(focus.last,"nav-account") else if(person!=null)focus.go("person-call") else focus.go(home.ifEmpty{first},first,"me")
        }
        val ended=status.takeUnless{it=="Ready"||it=="Call ended"}.orEmpty()
        val notice=error.ifEmpty{account.message.ifEmpty{ended}}
        Box(Modifier.fillMaxSize()){
            if(settings)SettingsScreen(account.me,account.busy,account.message,CallDiagnostics.report(this@MainActivity),{settings=false},{account.signOut()})
            else HomeScreen(HomeData(account.me,account.people,account.calls,account.onlyMissed,account.callsLoaded,account.loaded,account.continuation),notice,now,person,wall,
                {if(it!=null&&person==null)home=focus.last;person=it},{dial(Dial(account.token,it))},{home="me";settings=true},{account.filter(it)},{account.loadMore()},{who,yes->account.respond(who,yes)},
                {account.continuation?.let{c->account.take(c){dial(Dial(account.token,c.person,c.id))}}},{account.callsWith(it)})
            if(ringing!=null)IncomingCard(ringing,Modifier.align(Alignment.TopEnd).padding(top=SafeY,end=SafeX),{dial(Dial(account.token,ringing.person,ringing.id))}){account.decline(ringing)}
        }
    }
}
