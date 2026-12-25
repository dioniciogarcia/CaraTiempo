package com.caratiempo.wear

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.*
import org.json.JSONObject

class CallService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var credential=""
    private var room=""
    private var outgoing=false
    private var finishing=false
    private var creating=false
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="end"){finish(true);return START_NOT_STICKY}
        if(Calls.state.value.active||finishing)return START_NOT_STICKY
        credential=intent?.getStringExtra("token").orEmpty()
        room=intent?.getStringExtra("room").orEmpty()
        val contact=intent?.getStringExtra("contact").orEmpty()
        val name=intent?.getStringExtra("name").orEmpty()
        outgoing=room.isBlank()
        if(credential.isBlank()||checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){stopSelf();return START_NOT_STICKY}
        CallDiagnostics.begin(this)
        try {
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("active_call","Active voice call",NotificationManager.IMPORTANCE_LOW))
            val piFlags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),piFlags)
            val end=PendingIntent.getService(this,2,Intent(this,CallService::class.java).setAction("end"),piFlags)
            val notification=Notification.Builder(this,"active_call")
                .setContentTitle("CaraTiempo").setContentText("Voice call with "+name)
                .setSmallIcon(R.drawable.voice_icon).setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(null,"End call",end).build()).build()
            startForeground(1,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        }catch(e:Exception){CallDiagnostics.finish(this,"Could not start microphone service");Calls.state.value=CallState(status="Could not start microphone service");stopSelf();return START_NOT_STICKY}
        Calls.state.value=CallState(active=true,status="Connecting…",contact=Contact(contact,name))
        scope.launch {
            try{
                if(outgoing){CallDiagnostics.stage(this@CallService,"Creating account call");creating=true;try{room=AccountApi.request("calls/create",credential,JSONObject().put("id",contact).put("video",false)).getString("id")}finally{creating=false}}
                if(finishing){if(outgoing)endRequest(credential,room);stopSelf();return@launch}
                Calls.update{it.copy(status="Preparing audio…")}
                creating=true
                val engine=try{withContext(Dispatchers.IO){CallEngine(applicationContext){finish(false)}}}finally{creating=false}
                if(finishing){engine.stop(notifyPeer=false);if(outgoing)endRequest(credential,room);stopSelf();return@launch}
                Calls.engine=engine;engine.start(credential,room,name)
                while(isActive&&!finishing){
                    delay(15000)
                    if(!Calls.state.value.connected){
                        try{
                            val state=AccountApi.request("calls/status?id="+room,credential)
                            if(!state.optBoolean("active")){engine.stop("Call ended or unanswered",false);finish(false);break}
                        }catch(e:CancellationException){throw e}catch(e:AccountError){if(e.status==401||e.status==404){engine.stop("Call unavailable",false);finish(false);break}}catch(_:Exception){}
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){startupFailed("Could not start voice call")}
            catch(e:LinkageError){startupFailed("WebRTC library unavailable on watch")}
        }
        return START_NOT_STICKY
    }
    private fun startupFailed(message:String){
        CallDiagnostics.finish(this,message)
        if(finishing){stopSelf();return}
        Calls.state.value=CallState(status=message)
        finish(outgoing)
    }
    private suspend fun endRequest(token:String,id:String){
        if(id.isNotBlank())try{AccountApi.request("calls/end",token,JSONObject().put("id",id))}catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    private fun finish(explicit:Boolean){
        if(finishing)return
        finishing=true
        val allowed=outgoing||Calls.engine?.authorized==true
        Calls.engine?.stop(notifyPeer=explicit);Calls.engine=null
        if(Calls.state.value.active)Calls.state.value=CallState(status="Call ended")
        if(!creating)CallDiagnostics.finish(this)
        val token=credential;val id=room
        // Leave is sent over signaling immediately; REST supplements it for created/authorized calls.
        if(creating)return
        scope.launch {
            if((explicit&&allowed||outgoing)&&id.isNotBlank())endRequest(token,id)
            stopSelf()
        }
    }
    override fun onDestroy(){
        Calls.engine?.stop(notifyPeer=false);Calls.engine=null
        if(Calls.state.value.active)Calls.state.value=CallState(status="Call ended")
        scope.cancel();CallNetwork.release();CallDiagnostics.finish(this);credential="";stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()
    }
}
