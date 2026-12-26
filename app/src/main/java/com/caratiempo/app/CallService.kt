package com.caratiempo.app

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

class CallService:Service(){
    private var systemId:String?=null
    private var cameraAllowed=false
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="end"){Calls.engine?.stop();grown?.finish();stopSelf();return START_NOT_STICKY}
        // Only a call that is really going on blocks a new one. What is left of the last call is dropped.
        if(Calls.engine!=null&&Calls.state.value.active||grown!=null)return START_NOT_STICKY
        Calls.engine?.stop();Calls.engine=null
        val pass=intent?.getStringExtra("password")?:run{stopSelf();return START_NOT_STICKY}
        val room=intent.getStringExtra("room").orEmpty()
        if(!SystemCalls.mayStart(room)){stopSelf();return START_NOT_STICKY}
        cameraAllowed=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        try{
            val video=intent.getBooleanExtra("video",false)
            val name=if(intent.getStringExtra("room").isNullOrEmpty())"Call by link" else displayName(intent.getStringExtra("name")?:"CaraTiempo")
            startForeground(1,note(name,if(video)"Video call" else "Voice call"),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if(cameraAllowed)ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0))
            systemId?.let{SystemCalls.finish(it)}
            systemId=SystemCalls.localId(room).also{SystemCalls.started(applicationContext,it,name,video&&cameraAllowed,false)}
            val engine=CallEngine(applicationContext,systemId.orEmpty(),::grow){stopSelf()}
            Calls.engine=engine;engine.start(pass,video&&cameraAllowed,intent.getStringExtra("room").orEmpty(),intent.getStringExtra("name")?:"Private Room")
        }catch(e:Exception){Calls.engine?.stop("Could not start call. Check permissions.");Calls.state.value=CallState(status="Could not start call. Check permissions.");stopSelf()}
        return START_NOT_STICKY
    }
    private fun note(name:String,text:String):Notification{
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("active_call","Ongoing calls",NotificationManager.IMPORTANCE_LOW))
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),flags)
        val end=PendingIntent.getService(this,2,Intent(this,CallService::class.java).setAction("end"),flags)
        return Notification.Builder(this,"active_call").setContentText(text)
            .setStyle(Notification.CallStyle.forOngoingCall(CallNotifications.person(name),end)).setCategory(Notification.CATEGORY_CALL)
            .setSmallIcon(R.drawable.voice_icon).setContentIntent(open).setOngoing(true).build()
    }
    /**
     * People were added. This same service stays in charge, because Android would not let a new one use the
     * microphone while the app is in the background, and the sound never stops.
     */
    private var grown:NativeGroupEngine?=null
    private fun grow(h:Handoff){
        val id=systemId.orEmpty()
        val engine=NativeGroupEngine(applicationContext,h.token,h.room,h.video,id,h.media){stopSelf()}
        grown=engine;NativeGroups.engine=engine;Calls.engine=null
        // The group is on the screen before the private call leaves it.
        engine.adopt(h);Calls.state.value=CallState()
        SystemCalls.renamed(id,"Group call")
        runCatching{getSystemService(NotificationManager::class.java).notify(1,note("Group call",if(h.video)"Group video call" else "Group voice call"))}
    }
    override fun onDestroy(){
        systemId?.let{SystemCalls.finish(it)};systemId=null;Calls.engine?.stop();Calls.engine=null
        grown?.let{it.finish();if(NativeGroups.engine===it){NativeGroups.engine=null;NativeGroups.state.value=NativeGroupState()}};grown=null
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
