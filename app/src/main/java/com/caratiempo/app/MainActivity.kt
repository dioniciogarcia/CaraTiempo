package com.caratiempo.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.content.Intent
import android.util.Rational
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Call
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
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity:CallHost(){
    companion object{const val RECENTS="com.caratiempo.app.RECENTS"}
    private val pip=mutableStateOf(false)
    private val pipSupported get()=packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun updatePip(enabled:Boolean){
        if(!pipSupported)return
        runCatching{setPictureInPictureParams(PictureInPictureParams.Builder()
            .setAspectRatio(Rational(9,16)).setAutoEnterEnabled(enabled).setSeamlessResizeEnabled(true).build())}
    }
    override fun onPictureInPictureModeChanged(inPip:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(inPip,newConfig)
        pip.value=inPip
    }
    private val problem=mutableStateOf("")
    /** Set when a missed-call notification opened the app. */
    private val openRecents=mutableStateOf(false)
    private val quickShortcut=mutableStateOf<Intent?>(null)
    override fun report(message:String){problem.value=message}
    override fun onStart(){super.onStart();IncomingCalls.setAppVisible(this,true)}
    override fun onStop(){IncomingCalls.setAppVisible(this,false);super.onStop()}
    /** Whose photo is being chosen: empty is your own, null is nobody. Kept if Android closes the app meanwhile. */
    private var photoFor:String?=null
    private val picked=mutableStateOf<Pair<String,Uri>?>(null)
    private val photoPicker=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
        val id=photoFor;photoFor=null
        if(uri!=null&&id!=null)picked.value=id to uri
    }
    private fun choosePhoto(id:String){photoFor=id;runCatching{photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}.onFailure{photoFor=null;report("This phone could not open your photos.")}}
    override fun onSaveInstanceState(outState:Bundle){super.onSaveInstanceState(outState);outState.putString("photoFor",photoFor)}
    private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        CallNotifications.changed.value++
    }
    private fun enableNotifications(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }else runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}
    }
    private fun openFullScreenSettings(){
        if(Build.VERSION.SDK_INT<34)return
        runCatching{startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:$packageName")))}
            .onFailure{runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}}
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.action==RECENTS)openRecents.value=true
        if(ContactShortcut.valid(this,intent))quickShortcut.value=intent
        CallNotifications.changed.value++
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)applyCallWindow(Calls.state.value.active||GroupCallActivity.active)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        photoFor=savedInstanceState?.getString("photoFor")
        pip.value=isInPictureInPictureMode
        WindowCompat.setDecorFitsSystemWindows(window,false)
        window.statusBarColor=android.graphics.Color.TRANSPARENT
        window.navigationBarColor=android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window,window.decorView).apply{
            isAppearanceLightStatusBars=false
            isAppearanceLightNavigationBars=false
        }
        CallNotifications.channels(this)
        if(savedInstanceState==null&&intent.action==RECENTS)openRecents.value=true
        if(savedInstanceState==null&&ContactShortcut.valid(this,intent))quickShortcut.value=intent
        setContent{
            CaraTheme{
                val state by Calls.state.collectAsStateWithLifecycle()
                val groupState by NativeGroups.state.collectAsStateWithLifecycle()
                // A private call that becomes a group stays one call on this screen.
                val inCall=state.active||groupState.room.isNotEmpty()
                var continuation by remember{mutableStateOf<org.json.JSONObject?>(null)}
                val owner=LocalLifecycleOwner.current
                val videoPip=state.active&&(state.remoteCamera||state.camera)||groupState.tiles.any{it.camera}
                LaunchedEffect(videoPip){updatePip(videoPip)}
                LaunchedEffect(inCall,pip.value){if(pip.value&&!inCall)finish()}
                val scope=rememberCoroutineScope()
                val account=remember{AccountState(applicationContext,scope)}
                val reply by QuickReplies.shown.collectAsStateWithLifecycle()
                LaunchedEffect(quickShortcut.value,account.userId,account.busy,inCall){
                    val shortcut=quickShortcut.value?:return@LaunchedEffect
                    if(account.busy||account.userId.isBlank())return@LaunchedEffect
                    quickShortcut.value=null
                    if(inCall||IncomingCalls.current.value!=null){report("Finish the current call first.");return@LaunchedEffect}
                    if(shortcut.getStringExtra("owner")!=account.userId){report("This shortcut belongs to another account.");return@LaunchedEffect}
                    val person=account.people.find{it.id==shortcut.getStringExtra("contact")&&it.status=="accepted"}
                    if(person==null)report("This contact is no longer available.") else account.call(person,shortcut.getBooleanExtra("video",false)){start(it)}
                }
                LaunchedEffect(account.token,inCall,groupState.room,owner){
                    if(account.token.isNotEmpty()&&!inCall&&groupState.room.isEmpty())owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
                        while(true){
                            continuation=runCatching{AccountApi.request("calls/continuation",account.token).optJSONObject("call")}.getOrNull()?:runCatching{AccountApi.request("groups/continuation",account.token).optJSONObject("call")}.getOrNull()
                            delay(10000)
                        }
                    }else continuation=null
                }
                val dark=LocalPalette.current.dark
                CompositionLocalProvider(LocalPhotos provides account.photos){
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
                LaunchedEffect(alertChange,account.token,inCall){
                    if(alertChange>0&&account.token.isNotEmpty()&&!inCall&&owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)&&!account.busy)
                        runCatching{account.refresh(account.token)}
                }
                var security by remember{mutableStateOf("")}
                var settings by rememberSaveable{mutableStateOf(false)}
                var microphoneTest by remember{mutableStateOf(false)}
                var updating by rememberSaveable{mutableStateOf(false)}
                val update by Updates.step.collectAsStateWithLifecycle()
                val question by Updates.question.collectAsStateWithLifecycle()
                var sheet by remember{mutableStateOf(Sheet.NONE)}
                var viewing by rememberSaveable{mutableStateOf("")}
                val person=account.people.find{it.id==viewing&&it.status=="accepted"}
                var removing by remember{mutableStateOf<Person?>(null)}
                var roomPassword by remember{mutableStateOf(SecretStore.read(this@MainActivity))}
                val incoming by IncomingCalls.current.collectAsStateWithLifecycle()
                val ringing=answering?:incoming
                val recents=account.recents
                var recentsOpen by rememberSaveable{mutableStateOf(false)}
                var entry by remember{mutableStateOf<CallGroup?>(null)}
                var clearing by remember{mutableStateOf(false)}
                var fullScreen by remember{mutableStateOf(CallNotifications.fullScreenAllowed(this@MainActivity))}
                LaunchedEffect(openRecents.value){if(openRecents.value){openRecents.value=false;recentsOpen=true;viewing="";settings=false;updating=false;sheet=Sheet.NONE}}
                LaunchedEffect(picked.value,account.token){
                    val (id,uri)=picked.value?:return@LaunchedEffect
                    if(account.token.isEmpty()){picked.value=null;return@LaunchedEffect}
                    while(account.busy)delay(100)
                    picked.value=null;account.setPhoto(id,uri)
                }
                // Also closes the page when the contact is removed on another device.
                LaunchedEffect(account.people){if(viewing.isNotEmpty()&&account.people.isNotEmpty()&&person==null)viewing=""}
                LaunchedEffect(problem.value){if(problem.value.isNotEmpty()){account.message=problem.value;problem.value=""}}
                LaunchedEffect(owner){owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){fullScreen=CallNotifications.fullScreenAllowed(this@MainActivity)}}
                LaunchedEffect(account.token){if(account.token.isEmpty()){recentsOpen=false;viewing="";entry=null;clearing=false}}
                // Fetches only when Recents is open and something actually changed.
                LaunchedEffect(recentsOpen,recents.revision,account.token,inCall){if(recentsOpen&&account.token.isNotEmpty()&&!inCall)recents.load()}
                LaunchedEffect(recentsOpen,recents.missed,inCall,settings,owner){
                    if(recentsOpen&&!settings&&!inCall)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){CallNotifications.hideMissed(this@MainActivity);if(recents.missed>0)recents.seen()}
                }
                val signedOut=account.token.isEmpty()
                var ignoredTransfer by remember{mutableStateOf("")}
                val ongoing=continuation
                if(ongoing!=null&&!inCall&&groupState.room.isEmpty()&&!signedOut&&ongoing.optString("id")!=ignoredTransfer&&ringing==null){
                    AlertDialog(onDismissRequest={ignoredTransfer=ongoing.optString("id")},title={Text("Continue call?")},text={Text("Move your active call from your other device to this phone.")},
                        confirmButton={TextButton(onClick={ignoredTransfer=ongoing.optString("id");scope.launch{
                            try{val r=AccountApi.request(if(ongoing.optBoolean("group"))"groups/transfer" else "calls/transfer",account.token,org.json.JSONObject().put("id",ongoing.optString("id")));start(CallLaunch(account.token,r.optBoolean("video"),r.getString("id"),ongoing.optString("displayName").ifBlank{ongoing.optString("username","Group call")},r.optBoolean("group")))}
                            catch(e:Exception){account.message=e.message?:"Transfer unavailable"}
                        }}){Text("Continue here")}},dismissButton={TextButton(onClick={ignoredTransfer=ongoing.optString("id")}){Text("Not now")}})
                }
                DisposableEffect(inCall){
                    applyCallWindow(inCall)
                    onDispose{applyCallWindow(false)}
                }
                // Dark icons in the status bar only over the light contact and settings screens.
                val lightBars=!dark&&!inCall&&ringing==null&&(updating||settings||(!signedOut&&person==null))
                SideEffect{WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=lightBars;isAppearanceLightNavigationBars=lightBars}}
                LaunchedEffect(account.token,inCall,owner){
                    if(!inCall)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){account.poll()}
                }
                LaunchedEffect(inCall){if(inCall){answering=null;sheet=Sheet.NONE;removing=null;entry=null;clearing=false;settings=false;updating=false;microphoneTest=false}}
                LaunchedEffect(inCall,owner){
                    if(!inCall)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){Updates.resumed(this@MainActivity);Updates.checkQuietly(this@MainActivity)}
                }
                val showingUpdate=updating&&!inCall&&ringing==null
                DisposableEffect(showingUpdate,owner){
                    val watcher=LifecycleEventObserver{_,_->Updates.visible=showingUpdate&&owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)}
                    Updates.visible=showingUpdate;owner.lifecycle.addObserver(watcher)
                    onDispose{owner.lifecycle.removeObserver(watcher);Updates.visible=false}
                }
                LaunchedEffect(question){question?.let{Updates.question.value=null;runCatching{startActivity(it)}}}
                LaunchedEffect(Unit){if(Updates.justUpdated(this@MainActivity))account.message="CaraTiempo is updated to ${BuildConfig.VERSION_NAME}."}
                LaunchedEffect(ringing){if(ringing!=null){security="";sheet=Sheet.NONE;removing=null;entry=null;clearing=false;microphoneTest=false}}
                LaunchedEffect(settings,account.token){
                    if(settings&&account.token.isNotEmpty()){while(account.busy)delay(100);account.loadDevices()}
                }
                LaunchedEffect(state.invite){
                    val url=state.invite
                    if(url!=null&&inCall){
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
                        pip.value->androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()){
                            val remote=state.remote.takeIf{state.remoteCamera}
                            val local=state.local.takeIf{state.camera}
                            if(groupState.room.isNotEmpty())GroupPip(groupState)
                            else if(remote!=null)FullVideo(remote,mirror=false,fill=false)
                            else if(local!=null)FullVideo(local,mirror=state.cameraFront,fill=false)
                            else Text("CaraTiempo",color=Color.White)
                        }
                        reply!=null&&!inCall&&ringing==null->QuickReplyScreen(reply!!){QuickReplies.shown.value=null}
                        state.active->ActiveCall(state)
                        groupState.room.isNotEmpty()->ActiveGroup(groupState,true,::groupCamera,null)
                        ringing!=null->IncomingScreen(ringing,answering!=null,onAccept={answer(ringing)},onDecline={decline(ringing)},onReply={decline(ringing,it)})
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
                            var heat by remember{mutableStateOf(Preferences.adaptiveHeat(this@MainActivity))}
                            var sensitivity by remember{mutableStateOf(Preferences.heatSensitivity(this@MainActivity))}
                            SettingsScreen(account.username,account.alias,account.devices,wifi,mobile,roomPassword.isNotEmpty(),account.busy,account.message,{account.message=""},{settings=false},
                                onSignOut={account.signOut()},onRemoveDevice={account.removeDevice(it)},
                                onQuality={onWifi,q->Preferences.setQuality(this@MainActivity,onWifi,q);if(onWifi)wifi=q else mobile=q},
                                onForgetRoom={SecretStore.clear(this@MainActivity);roomPassword=""},onMicTest={microphoneTest=true},systemEcho=systemEcho,onSystemEcho={Preferences.setSystemEcho(this@MainActivity,it);systemEcho=it},
                                heat={HeatSetting(heat,sensitivity,{Preferences.setAdaptiveHeat(this@MainActivity,it);heat=it}){Preferences.setHeatSensitivity(this@MainActivity,it);sensitivity=it}},
                                userId=account.userId,hasPhoto=account.photo.isNotEmpty(),onPhoto={choosePhoto("")},onRemovePhoto={account.removePhoto("")},
                                notifications={if(account.token.isNotEmpty()){
                                    SettingRow(androidx.compose.material.icons.Icons.Outlined.Lock,"Account and security","Display name, password and recovery code",true){TextAction("Manage",onClick={security="manage"})}
                                    SettingRow(androidx.compose.material.icons.Icons.Outlined.Notifications,"Call notifications",notificationStatus,true){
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
                                }
                                SettingRow(androidx.compose.material.icons.Icons.Outlined.Lock,"Full-screen calls",if(fullScreen)"On. Calls open over the lock screen" else "Off. Calls show as a notification",true){
                                    if(!fullScreen)TextAction("Allow",onClick={openFullScreenSettings()})
                                }
                                SettingRow(androidx.compose.material.icons.Icons.Rounded.Call,"Practice call","Rings in 5 seconds. Lock your phone to see it there",false){
                                    TextAction("Try",onClick={IncomingCalls.simulate(this@MainActivity);account.message="A practice call will ring in 5 seconds. Lock your phone now to see it on the lock screen."})
                                }
                                }}){UpdateRow(update,BuildConfig.VERSION_NAME,openUpdate)}
                        }
                        signedOut->SignInScreen(account.busy,notice,onSubmit={name,password,create,fullName->account.signIn(name,password,create,fullName){}},onModeChange=dismiss,onLink={sheet=Sheet.LINK},onSettings={settings=true},onRecover={security="reset"})
                        person!=null->{
                            BackHandler{viewing=""}
                            var calls by remember(viewing){mutableStateOf<List<RecentCall>?>(null)}
                            LaunchedEffect(viewing,recents.revision){account.callsWith(viewing)?.let{calls=it}}
                            PersonScreen(person,calls,notice,account.busy,dismiss,onBack={viewing=""},onCall={video->account.call(person,video){start(it)}},
                                onPin={video->if(!ContactShortcut.pin(this@MainActivity,account.userId,person,video))report("Home screen shortcuts are not supported by this launcher.")},onPhoto={choosePhoto(person.id)},onRemovePhoto={account.removePhoto(person.id)},onRemove={removing=person})
                        }
                        recentsOpen->{
                            BackHandler{recentsOpen=false}
                            RecentsScreen(recents,if(entry==null)notice else "",dismiss,account.people.filter{it.status=="accepted"}.map{it.id}.toSet(),!account.busy,
                                onBack={recentsOpen=false},onOpen={entry=it},onClear={clearing=true},onCall={group,video->account.call(group.person,video){start(it)}})
                        }
                        else->HomeScreen(account.username,account.userId,account.people,recents.missed,if(sheet==Sheet.ADD)"" else notice,account.busy,dismiss,onSettings={settings=true},onNewCall={sheet=Sheet.NEW},onHistory={recentsOpen=true},
                            onAdd={account.clearSearch();sheet=Sheet.ADD},onCall={person,video->account.call(person,video){start(it)}},update={UpdateBanner(update,openUpdate)},
                            onRespond={person,accept->account.respond(person,accept)},onOpen={dismiss();viewing=it.id})
                    }
                }
                if(security.isNotEmpty()&&!inCall&&ringing==null)SecurityDialog(account.token,account.alias,security=="reset",onClose={security=""},onSaved={
                    if(account.token.isNotEmpty())scope.launch{runCatching{account.refresh(account.token)}}
                    account.message=it
                })
                if(sheet!=Sheet.NONE)ModalBottomSheet(onDismissRequest={sheet=Sheet.NONE},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),dragHandle=null,
                    shape=RoundedCornerShape(topStart=36.dp,topEnd=36.dp),containerColor=if(dark)Color(0xFF162136) else Color.White,contentColor=LocalPalette.current.ink){
                    if(sheet==Sheet.LINK)LinkSheet(roomPassword,{sheet=Sheet.NONE}){password,video,keep->
                        sheet=Sheet.NONE
                        if(keep)SecretStore.save(this@MainActivity,password) else SecretStore.clear(this@MainActivity)
                        roomPassword=if(keep)password else ""
                        start(CallLaunch(password,video))
                    }else if(sheet==Sheet.NEW)NewCallSheet(account.people.filter{it.status=="accepted"},account.busy,{sheet=Sheet.NONE},onLink={sheet=Sheet.LINK},onAdd={account.clearSearch();sheet=Sheet.ADD},onGroup={dismiss();sheet=Sheet.GROUP}){who,video->
                        sheet=Sheet.NONE;account.call(who,video){start(it)}
                    }else if(sheet==Sheet.GROUP)GroupPicker(account.people,account.busy,account.message,{dismiss();sheet=Sheet.NONE}){chosen,video->
                        dismiss();account.groupCall(chosen,video){sheet=Sheet.NONE;start(it)}
                    }else AddSheet(account.results,account.message,account.busy,{account.clearSearch();sheet=Sheet.NONE},{account.search(it)},{account.addFriend(it)})
                }
                entry?.let{group->
                    ModalBottomSheet(onDismissRequest={entry=null},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),dragHandle=null,
                        shape=RoundedCornerShape(topStart=36.dp,topEnd=36.dp),containerColor=if(dark)Color(0xFF162136) else Color.White,contentColor=LocalPalette.current.ink){
                        RecentSheet(group,account.people.any{it.id==group.person.id&&it.status=="accepted"},{entry=null},
                            onCall={video->entry=null;account.call(group.person,video){start(it)}},
                            onDelete={calls->recents.delete(calls);entry=group.without(calls)})
                    }
                }
                if(clearing)AlertDialog(onDismissRequest={clearing=false},title={Text("Clear all recents?")},text={Text("This removes your call history on all your devices. The other person keeps theirs.")},
                    confirmButton={TextAction("Clear",LocalPalette.current.danger){clearing=false;recents.clear()}},
                    dismissButton={TextAction("Cancel"){clearing=false}})
                removing?.let{person->
                    AlertDialog(onDismissRequest={removing=null},title={Text("Remove ${person.label}?")},text={Text("You won't be able to call each other until one of you sends a new request.")},
                        confirmButton={TextAction("Remove",LocalPalette.current.danger){removing=null;account.respond(person,false)}},
                        dismissButton={TextAction("Cancel"){removing=null}})
                }
                }
            }
        }
    }
}
private enum class Sheet{NONE,LINK,ADD,NEW,GROUP}

