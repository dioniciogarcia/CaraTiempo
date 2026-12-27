package com.caratiempo.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

/**
 * The one place that knows which call is ringing on this phone. Push messages, the open app, the lock-screen
 * activity and the notification buttons all go through here, so a call rings once and stops everywhere at once.
 * No microphone or camera is touched in this file.
 */
internal object IncomingCalls{
    val current=MutableStateFlow<Ringing?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val main by lazy{Handler(Looper.getMainLooper())}
    private val answered=mutableSetOf<String>()
    private var ledger:CallLedger?=null
    private var next:Ringing?=null
    private var since=0L
    /** The app itself is on the screen, so it shows and sounds the call without a notification. */
    private var appVisible=false
    private var quiet=false

    private fun ledger(c:Context)=ledger?:CallLedger(c.getSharedPreferences("calls",Context.MODE_PRIVATE).getString("closed","").orEmpty()).also{ledger=it}
    private fun close(c:Context,id:String){
        if(ledger(c).close(id))c.getSharedPreferences("calls",Context.MODE_PRIVATE).edit().putString("closed",ledger(c).save()).apply()
    }
    @Synchronized fun closed(c:Context,id:String)=ledger(c).closed(id)
    @Synchronized fun wasAnswered(id:String)=id in answered

    @Synchronized fun ring(c:Context,call:Ringing){
        val now=System.currentTimeMillis()
        if(ledger(c).closed(call.id)||Calls.state.value.active||GroupCallActivity.active||call.until<=now)return
        val old=current.value
        if(old?.id==call.id)return
        // A second call waits its turn instead of ringing over the first one.
        if(old!=null&&!old.test&&old.until>now){if(!call.test)next=call;return}
        if(old!=null){CallNotifications.hide(c,old.id);SystemCalls.ringingEnded(old.id)}
        current.value=call;since=now;quiet=false
        SystemCalls.incoming(c.applicationContext,call)
        present(c.applicationContext)
        main.postDelayed({expire(c.applicationContext,call.id)},(call.until-now).coerceAtMost(RingRules.LIFE)+500)
    }
    private fun present(c:Context){
        val call=current.value?:return
        if(appVisible){CallNotifications.hide(c,call.id);if(!quiet)Ringer.start(c)}
        else{Ringer.stop();CallNotifications.showIncoming(c,call,quiet)}
    }
    @Synchronized private fun expire(c:Context,id:String){if(current.value?.id==id)end(c,id)}
    /** The call screen was opened from a notification that outlived the app's process. */
    @Synchronized fun restore(c:Context,call:Ringing){
        if(current.value==null&&!ledger(c).closed(call.id)&&!Calls.state.value.active&&!GroupCallActivity.active&&call.until>System.currentTimeMillis()){
            current.value=call;since=System.currentTimeMillis();quiet=false
            SystemCalls.incoming(c.applicationContext,call)
            main.postDelayed({expire(c.applicationContext,call.id)},(call.until-since).coerceAtMost(RingRules.LIFE)+500)
        }
    }
    @Synchronized fun setAppVisible(c:Context,visible:Boolean){
        if(appVisible==visible)return
        appVisible=visible;present(c.applicationContext)
    }
    /** Volume button, or the moment someone presses Accept: keep the call on screen without sound. */
    @Synchronized fun silence(c:Context){
        val call=current.value?:return
        if(quiet)return
        quiet=true;Ringer.stop()
        if(!appVisible)CallNotifications.showIncoming(c,call,true)
    }
    /** Stops sound, vibration, notification and screens for this call, for good. */
    @Synchronized fun end(c:Context,id:String){
        close(c,id)
        SystemCalls.ringingEnded(id)
        CallNotifications.hide(c,id)
        if(next?.id==id)next=null
        if(current.value?.id!=id)return
        Ringer.stop();current.value=null
        val waiting=next;next=null
        if(waiting!=null)ring(c,waiting)
    }
    @Synchronized fun clear(c:Context){next=null;current.value?.let{end(c,it.id)};CallNotifications.hideAll(c)}

    /** The open app asked the server who is calling. Also notices a call that ended without a message reaching us. */
    @Synchronized fun sync(c:Context,calls:List<Ringing>){
        val now=current.value
        if(now!=null&&!now.test&&System.currentTimeMillis()-since>5_000&&calls.none{it.id==now.id})end(c,now.id)
        calls.firstOrNull{!ledger(c).closed(it.id)}?.let{ring(c,it)}
    }
    suspend fun check(credential:String,id:String):RingCheck=withTimeoutOrNull(6_000){
        try{RingRules.read(AccountApi.request("calls/status?id=$id",credential,hurry=true))}
        catch(e:CancellationException){throw e}
        catch(e:AccountError){if(e.status in setOf(401,403,404))RingCheck.Over(false) else RingCheck.Unknown}
        catch(e:Exception){RingCheck.Unknown}
    }?:RingCheck.Unknown

    /** Asks the server for the call. Null means it is ours; otherwise the text says why not. */
    suspend fun accept(c:Context,credential:String,call:Ringing):String?{
        try{
            try{AccountApi.request("calls/accept",credential,JSONObject().put("id",call.id))}
            catch(e:AccountError){
                // A website from before 0.6.0 has no accept step: check that the call is still there.
                if(e.status!=404||e.message!="Not found")throw e
                if(!AccountApi.request("calls/status?id="+call.id,credential).optBoolean("active"))throw AccountError("This call has ended.",410)
            }
        }catch(e:CancellationException){throw e}
        catch(e:AccountError){
            if(e.status in setOf(403,404,409,410))end(c,call.id)
            return e.message
        }catch(e:Exception){return "Could not reach CaraTiempo. Check your connection and try again."}
        synchronized(this){answered+=call.id}
        SystemCalls.accepted(call.id)
        end(c,call.id)
        return null
    }
    fun decline(c:Context,call:Ringing,reply:String=""):Job{
        SystemCalls.finish(call.id,android.telecom.DisconnectCause.REJECTED)
        end(c,call.id)
        val credential=SecretStore.read(c,"account_session")
        return scope.launch{
            if(call.test||credential.isEmpty())return@launch
            repeat(3){attempt->
                try{AccountApi.request("calls/end",credential,JSONObject().put("id",call.id).apply{if(reply in QuickReplies.messages&&!call.group)put("reply",reply)});return@launch}
                catch(e:CancellationException){throw e}catch(e:AccountError){if(e.status<500)return@launch}catch(_:Exception){}
                delay(700L*(attempt+1))
            }
        }
    }
    /** Shows exactly what a real call shows, without the server, a contact or Recents. */
    fun simulate(c:Context,seconds:Int=5){
        val app=c.applicationContext
        scope.launch{delay(seconds*1000L);ring(app,Ringing("test-"+UUID.randomUUID(),"test call",false,System.currentTimeMillis()+30_000,true))}
    }
}

/** Rings while the app is open. The system applies silent mode, vibrate mode and Do Not Disturb to both parts. */
internal object Ringer{
    private var tone:Ringtone?=null
    private var running=false
    private val attributes get()=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    val PATTERN=longArrayOf(0,1000,1000)
    @Synchronized fun start(c:Context){
        if(running)return
        running=true
        runCatching{
            tone=RingtoneManager.getRingtone(c,Settings.System.DEFAULT_RINGTONE_URI)?.apply{audioAttributes=attributes;isLooping=true;play()}
        }
        runCatching{
            val vibrator=c.getSystemService(VibratorManager::class.java).defaultVibrator
            val effect=VibrationEffect.createWaveform(PATTERN,0)
            if(Build.VERSION.SDK_INT>=33)vibrator.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE))
            else @Suppress("DEPRECATION") vibrator.vibrate(effect,attributes)
            stopVibration={vibrator.cancel()}
        }
    }
    private var stopVibration:(()->Unit)?=null
    @Synchronized fun stop(){
        if(!running)return
        running=false
        runCatching{tone?.stop()};tone=null
        runCatching{stopVibration?.invoke()};stopVibration=null
    }
}

/** The Decline button on the notification. Declining never opens the app. */
class DeclineReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val call=IncomingCallActivity.read(intent)?:return
        val job=IncomingCalls.decline(context.applicationContext,call)
        val pending=goAsync()
        CoroutineScope(Dispatchers.Default).launch{try{withTimeoutOrNull(8_000){job.join()}}finally{pending.finish()}}
    }
}

