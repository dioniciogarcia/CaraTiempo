package com.caratiempo.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity:ComponentActivity(){
    private var pending:CallLaunch?=null
    private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        CallNotifications.changed.value++
    }
    private fun enableNotifications(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }else runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        CallNotifications.changed.value++
    }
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
        CallNotifications.channels(this)
        setContent{
            CaraTheme{
                val state by Calls.state.collectAsStateWithLifecycle()
                val owner=LocalLifecycleOwner.current
                val scope=rememberCoroutineScope()
                val account=remember{AccountState(applicationContext,scope)}
                val dark=LocalPalette.current.dark
                val alertChange by CallNotifications.changed.collectAsStateWithLifecycle()
                var notificationStatus by remember{mutableStateOf("Checking…")}
                var registered by remember{mutableStateOf(false)}
                val testReceipt by CallNotifications.testReceipt.collectAsStateWithLifecycle()
                var testStarted by remember{mutableStateOf(0L)}
                var testingNotifications by remember{mutableStateOf(false)}
                LaunchedEffect(testReceipt){
                    if(testStarted>0&&testReceipt>=testStarted){
                        account.message="Test received on this phone. If no banner appeared, check the Incoming calls notification channel."
                    }
                }
                LaunchedEffect(account.token){
                    registered=false
                    if(account.token.isNotEmpty()&&CallNotifications.configured(this@MainActivity)&&Build.VERSION.SDK_INT>=33&&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                        val prefs=getSharedPreferences("notifications",MODE_PRIVATE)
                        if(!prefs.getBoolean("asked",false)){
                            prefs.edit().putBoolean("asked",true).apply()
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }
                LaunchedEffect(account.token,owner,alertChange){
                    if(account.token.isNotEmpty())owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
                        val credential=account.token
                        if(!CallNotifications.allowed(this@MainActivity)){
                            registered=false;notificationStatus="Notifications disabled"
                            runCatching{AccountApi.request("fcm/unsubscribe",credential,org.json.JSONObject())}
                        }else if(!registered){
                            CallNotifications.register(this@MainActivity){result->
                                scope.launch{
                                    if(account.token==credential)try{
                                        CallNotifications.subscribe(this@MainActivity,credential,result.getOrThrow())
                                        registered=true;notificationStatus="Incoming and missed calls"
                                    }catch(e:Exception){registered=false;notificationStatus=e.message?:"Registration failed"}
                                }
                            }
                        }
                    }
                }
                LaunchedEffect(alertChange,account.token,state.active){
                    if(alertChange>0&&account.token.isNotEmpty()&&!state.active&&owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)&&!account.busy)
                        runCatching{account.refresh(account.token)}
                }
                var settings by rememberSaveable{mutableStateOf(false)}
                var microphoneTest by remember{mutableStateOf(false)}
                var updating by rememberSaveable{mutableStateOf(false)}
                val update by Updates.step.collectAsStateWithLifecycle()
                val question by Updates.question.collectAsStateWithLifecycle()
                var sheet by remember{mutableStateOf(Sheet.NONE)}
                var selected by remember{mutableStateOf<Person?>(null)}
                var removing by remember{mutableStateOf<Person?>(null)}
                var roomPassword by remember{mutableStateOf(SecretStore.read(this@MainActivity))}
                val ringing=account.incoming.firstOrNull()
                val signedOut=account.token.isEmpty()
                DisposableEffect(state.active){
                    applyCallWindow(state.active)
                    onDispose{applyCallWindow(false)}
                }
                // Dark icons in the status bar only over the light contact and settings screens.
                val lightBars=!dark&&!state.active&&ringing==null&&(updating||settings||!signedOut)
                SideEffect{WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=lightBars;isAppearanceLightNavigationBars=lightBars}}
                LaunchedEffect(account.token,state.active,owner){
                    if(!state.active)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){account.poll()}
                }
                LaunchedEffect(state.active){if(state.active){sheet=Sheet.NONE;removing=null;settings=false;updating=false;microphoneTest=false}}
                LaunchedEffect(state.active,owner){
                    if(!state.active)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){Updates.resumed(this@MainActivity);Updates.checkQuietly(this@MainActivity)}
                }
                val showingUpdate=updating&&!state.active&&ringing==null
                DisposableEffect(showingUpdate,owner){
                    val watcher=LifecycleEventObserver{_,_->Updates.visible=showingUpdate&&owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)}
                    Updates.visible=showingUpdate;owner.lifecycle.addObserver(watcher)
                    onDispose{owner.lifecycle.removeObserver(watcher);Updates.visible=false}
                }
                LaunchedEffect(question){question?.let{Updates.question.value=null;runCatching{startActivity(it)}}}
                LaunchedEffect(Unit){if(Updates.justUpdated(this@MainActivity))account.message="CaraTiempo is updated to ${BuildConfig.VERSION_NAME}."}
                LaunchedEffect(ringing){if(ringing!=null){sheet=Sheet.NONE;removing=null;microphoneTest=false}}
                LaunchedEffect(settings,account.token){
                    if(settings&&account.token.isNotEmpty()){while(account.busy)delay(100);account.loadDevices()}
                }
                LaunchedEffect(state.invite){
                    val url=state.invite
                    if(url!=null&&state.active){
                        Calls.update{it.copy(invite=null)}
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Join my private call: "+url),"Share private invite"))
                    }
                }
                // How the last call ended, or why it could not start.
                val callNotice=state.status.takeUnless{it=="Ready to call"||it=="Call ended"}.orEmpty()
                val notice=account.message.ifEmpty{callNotice}
                val dismiss={account.message="";Calls.update{if(it.active)it else it.copy(status="Ready to call")}}
                val openUpdate={
                    updating=true
                    // Opening the screen is the check; a found or running update is shown as it is.
                    if(update is UpdateStep.Idle||update is UpdateStep.Current||update is UpdateStep.Failed)Updates.check(this@MainActivity)
                }
                Surface(modifier=Modifier.fillMaxSize(),color=LocalPalette.current.background){
                    when{
                        state.active->{
                            val remote=state.remote.takeIf{state.remoteCamera}
                            val local=state.local.takeIf{state.camera}
                            CallScreen(state,account.wasAnswered(state.contact.id),remote!=null,local!=null,CallActions(
                                mute={Calls.engine?.mute()},route={Calls.engine?.route(it)},
                                camera={
                                    if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)Calls.engine?.toggleCamera()
                                    else Calls.update{it.copy(status="Enable camera permission before your next call")}
                                },
                                flip={Calls.engine?.flip()},invite={Calls.engine?.invite()},
                                end={startService(Intent(this@MainActivity,CallService::class.java).setAction("end"))}),
                                remoteVideo={fill->remote?.let{FullVideo(it,mirror=false,fill=fill)}},
                                localVideo={small->local?.let{if(small)SmallVideo(it,state.cameraFront) else FullVideo(it,mirror=state.cameraFront,fill=true)}})
                        }
                        ringing!=null->IncomingScreen(ringing,onJoin={account.join(ringing){start(it)}},onDecline={account.decline(ringing)})
                        updating->{
                            BackHandler{updating=false}
                            UpdateScreen(update,BuildConfig.VERSION_NAME,!Preferences.wifi(this@MainActivity),UpdateActions(
                                close={updating=false},check={Updates.check(this@MainActivity)},update={Updates.update(this@MainActivity,it)},
                                cancel={Updates.cancel()},install={Updates.install(this@MainActivity)},
                                allow={runCatching{startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")))}}))
                        }
                        microphoneTest->MicTestScreen{microphoneTest=false}
                        settings->{
                            BackHandler{settings=false}
                            var wifi by remember{mutableStateOf(Preferences.quality(this@MainActivity,true))}
                            var mobile by remember{mutableStateOf(Preferences.quality(this@MainActivity,false))}
                            var systemEcho by remember{mutableStateOf(Preferences.systemEcho(this@MainActivity))}
                            SettingsScreen(account.username,account.devices,wifi,mobile,roomPassword.isNotEmpty(),account.busy,account.message,{account.message=""},{settings=false},
                                onSignOut={account.signOut()},onRemoveDevice={account.removeDevice(it)},
                                onQuality={onWifi,q->Preferences.setQuality(this@MainActivity,onWifi,q);if(onWifi)wifi=q else mobile=q},
                                onForgetRoom={SecretStore.clear(this@MainActivity);roomPassword=""},onMicTest={microphoneTest=true},systemEcho=systemEcho,onSystemEcho={Preferences.setSystemEcho(this@MainActivity,it);systemEcho=it},
                                notifications={if(account.token.isNotEmpty())SettingRow(androidx.compose.material.icons.Icons.Outlined.Notifications,"Call notifications",notificationStatus,false){
                                    TextAction(if(testingNotifications)"Testing…" else if(registered)"Test" else "Enable",enabled=!testingNotifications,onClick={
                                        if(registered)scope.launch{
                                            val started=System.currentTimeMillis();testStarted=started;testingNotifications=true
                                            account.message="Sending a real Firebase test…"
                                            try{
                                                val result=AccountApi.request("fcm/test",account.token,org.json.JSONObject())
                                                if(!result.optBoolean("accepted"))throw IllegalStateException("Update the Cloudflare backend before testing")
                                                if(CallNotifications.testReceipt.value<started){
                                                    account.message="Firebase accepted the notification. Waiting for this phone to receive it…"
                                                    repeat(20){if(CallNotifications.testReceipt.value>=started)return@repeat;delay(1000)}
                                                }
                                                account.message=if(CallNotifications.testReceipt.value>=started)"Test received on this phone. If no banner appeared, check Incoming calls notification settings." else "Firebase accepted it, but this phone did not receive it within 20 seconds. Check Google Play services and notification settings."
                                            }catch(e:Exception){account.message=e.message?:"Test failed"}
                                            finally{testingNotifications=false}
                                        }else if(!CallNotifications.allowed(this@MainActivity))enableNotifications()
                                        else {registered=false;CallNotifications.changed.value++}
                                    })
                                }}){UpdateRow(update,BuildConfig.VERSION_NAME,openUpdate)}
                        }
                        signedOut->SignInScreen(account.busy,notice,onSubmit={name,password,create->account.signIn(name,password,create){}},onModeChange=dismiss,onLink={sheet=Sheet.LINK},onSettings={settings=true})
                        else->HomeScreen(account.username,account.people,if(sheet==Sheet.ADD)"" else notice,account.busy,dismiss,onSettings={settings=true},onLink={sheet=Sheet.LINK},
                            onAdd={account.clearSearch();sheet=Sheet.ADD},onCall={person,video->account.call(person,video){start(it)}},update={UpdateBanner(update,openUpdate)},
                            onRespond={person,accept->account.respond(person,accept)},onOpen={selected=it;sheet=Sheet.CONTACT})
                    }
                }
                if(sheet!=Sheet.NONE)ModalBottomSheet(onDismissRequest={sheet=Sheet.NONE},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),dragHandle=null,
                    shape=RoundedCornerShape(topStart=36.dp,topEnd=36.dp),containerColor=if(dark)Color(0xFF162136) else Color.White,contentColor=LocalPalette.current.ink){
                    if(sheet==Sheet.LINK)LinkSheet(roomPassword,{sheet=Sheet.NONE}){password,video,keep->
                        sheet=Sheet.NONE
                        if(keep)SecretStore.save(this@MainActivity,password) else SecretStore.clear(this@MainActivity)
                        roomPassword=if(keep)password else ""
                        start(CallLaunch(password,video))
                    }else if(sheet==Sheet.CONTACT)selected?.let{person->
                        ContactSheet(person,{sheet=Sheet.NONE},{video->sheet=Sheet.NONE;account.call(person,video){start(it)}}){sheet=Sheet.NONE;removing=person}
                    }else AddSheet(account.results,account.message,account.busy,{account.clearSearch();sheet=Sheet.NONE},{account.search(it)},{account.addFriend(it)})
                }
                removing?.let{person->
                    AlertDialog(onDismissRequest={removing=null},title={Text("Remove ${displayName(person.username)}?")},text={Text("You won't be able to call each other until one of you sends a new request.")},
                        confirmButton={TextAction("Remove",LocalPalette.current.danger){removing=null;account.respond(person,false)}},
                        dismissButton={TextAction("Cancel"){removing=null}})
                }
            }
        }
    }
}
private enum class Sheet{NONE,LINK,ADD,CONTACT}
