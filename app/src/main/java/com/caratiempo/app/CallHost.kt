package com.caratiempo.app

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What both the app and the lock-screen call activity need: permissions, answering, and the call itself. */
abstract class CallHost:ComponentActivity(){
    private var afterPermission:((Boolean)->Unit)?=null
    /** The call being answered, from the tap on Accept until the call screen is up. */
    internal var answering by mutableStateOf<Ringing?>(null)
    private var connecting:Job?=null
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val next=afterPermission;afterPermission=null
        next?.invoke(granted(Manifest.permission.RECORD_AUDIO))
    }
    internal abstract fun report(message:String)

    protected fun granted(permission:String)=checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED
    /** Asks for what is missing. Calls work without the camera, but never without the microphone. */
    private fun withPermissions(block:(Boolean)->Unit){
        val needed=mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA,Manifest.permission.BLUETOOTH_CONNECT)
        if(Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=needed.filter{!granted(it)}
        if(missing.isEmpty()){block(true);return}
        val ask={afterPermission=block;permissions.launch(missing.toTypedArray())}
        val keyguard=getSystemService(KeyguardManager::class.java)
        // Over the lock screen a call may start, but Android's permission questions need the phone unlocked.
        if(!keyguard.isKeyguardLocked)ask()
        else if(granted(Manifest.permission.RECORD_AUDIO))block(true)
        else keyguard.requestDismissKeyguard(this,object:KeyguardManager.KeyguardDismissCallback(){
            override fun onDismissSucceeded(){ask()}
            override fun onDismissCancelled(){block(false)}
            override fun onDismissError(){block(false)}
        })
    }
    private fun launchCall(call:CallLaunch){
        if(!SystemCalls.mayStart(call.room))return
        if(call.group){
            val go={if(SystemCalls.mayStart(call.room))startActivity(GroupCallActivity.intent(this,call.room,call.video))}
            val keyguard=getSystemService(KeyguardManager::class.java)
            if(!keyguard.isKeyguardLocked)go() else keyguard.requestDismissKeyguard(this,object:KeyguardManager.KeyguardDismissCallback(){
                override fun onDismissSucceeded(){go()}
                override fun onDismissCancelled(){SystemCalls.finish(call.room);lifecycleScope.launch{runCatching{AccountApi.request("calls/end",call.credential,org.json.JSONObject().put("id",call.room))}}}
            })
            return
        }
        startForegroundService(Intent(this,CallService::class.java).putExtra("password",call.credential).putExtra("video",call.video).putExtra("room",call.room).putExtra("name",call.name))
    }
    /** Calls this person started. */
    internal fun start(call:CallLaunch)=withPermissions{ok->
        if(GroupCallActivity.active){report("Return to the ongoing group call first.");return@withPermissions}
        if(ok)launchCall(call)
        else{
            Calls.update{it.copy(status="Microphone permission is required")}
            if(call.room.isNotEmpty())lifecycleScope.launch{runCatching{AccountApi.request("calls/end",call.credential,org.json.JSONObject().put("id",call.room))}}
        }
    }
    /** Accept was pressed. The order matters: stop the ringing, check permissions, ask the server, and only then start. */
    internal fun answer(call:Ringing){
        if(answering!=null||Calls.state.value.active||GroupCallActivity.active)return
        if(call.test){IncomingCalls.end(this,call.id);report("The practice call works. Nothing was recorded or sent.");return}
        val credential=SecretStore.read(this,"account_session")
        if(credential.isEmpty()){IncomingCalls.end(this,call.id);report("Sign in to answer calls.");return}
        answering=call;IncomingCalls.silence(this)
        withPermissions{ok->
            if(!ok){
                answering=null;IncomingCalls.decline(applicationContext,call);report("CaraTiempo needs the microphone to answer calls.")
            }else{
                connecting=lifecycleScope.launch{
                    val problem=IncomingCalls.accept(applicationContext,credential,call)
                    if(problem!=null){SystemCalls.retryAnswer(call.id);answering=null;report(problem);return@launch}
                    // Android only allows the microphone to an app that is on the screen, and a fast answer can beat the screen.
                    lifecycle.withStarted{launchCall(CallLaunch(credential,call.video,call.id,call.label,call.group))}
                    // Normally the call screen replaces this within a moment.
                    delay(8_000);if(!Calls.state.value.active)answering=null
                }
            }
        }
    }
    internal fun decline(call:Ringing,reply:String=""){connecting?.cancel();answering=null;IncomingCalls.decline(applicationContext,call,reply)}

    override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean{
        // As on any phone, the volume buttons silence a ringing call.
        if((keyCode==KeyEvent.KEYCODE_VOLUME_DOWN||keyCode==KeyEvent.KEYCODE_VOLUME_UP)&&IncomingCalls.current.value!=null){IncomingCalls.silence(this);return true}
        return super.onKeyDown(keyCode,event)
    }
    protected fun applyCallWindow(active:Boolean){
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
    protected fun groupCamera(){
        if(granted(Manifest.permission.CAMERA))NativeGroups.engine?.toggleCamera()
        else NativeGroups.update{it.copy(notice="Allow the camera in Android settings first")}
    }
    /** [canAdd] is off over the lock screen, which must not show contacts. */
    @Composable internal fun ActiveCall(state:CallState,canAdd:Boolean=true){
        var adding by remember{mutableStateOf(false)}
        var hint by remember{mutableStateOf("")}
        LaunchedEffect(hint){if(hint.isNotEmpty()){delay(7_000);hint=""}}
        val remote=state.remote.takeIf{state.remoteCamera}
        val local=state.local.takeIf{state.camera}
        CallScreen(if(hint.isEmpty())state else state.copy(notice=hint),IncomingCalls.wasAnswered(state.contact.id),remote!=null,local!=null,CallActions(
            mute={Calls.engine?.mute()},route={Calls.engine?.route(it)},
            camera={
                if(granted(Manifest.permission.CAMERA))Calls.engine?.toggleCamera()
                else hint="Allow the camera in Android settings first."
            },
            flip={Calls.engine?.flip()},invite={Calls.engine?.invite()},
            end={startService(Intent(this,CallService::class.java).setAction("end"))},
            add=if(canAdd&&state.contact.id!="private")({
                if(!state.connected)hint="Wait until you are both connected."
                else if(state.upgrade)adding=true
                else hint=state.contact.name+" needs the latest phone app or website before you can add people. Watches and TVs can only do one-to-one calls."
            }) else null,
            details={Calls.engine?.details=it},point={Calls.engine?.point(it)==true}),
            remoteVideo={fill->remote?.let{FullVideo(it,mirror=false,fill=fill)}},
            localVideo={small->local?.let{if(small)SmallVideo(it,state.cameraFront) else FullVideo(it,mirror=state.cameraFront,fill=true)}})
        if(adding)AddPeopleSheet(2,setOf(state.peer),{adding=false}){ids->
            val answer=CompletableDeferred<String?>()
            Calls.engine?.promote(ids){answer.complete(it)}?:answer.complete("This call has ended.")
            answer.await()?.let{throw AccountError(it,409)}
        }
    }
}

