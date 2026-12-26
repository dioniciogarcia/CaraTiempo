package com.caratiempo.app

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

class CallService:Service(){
    private var systemId:String?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="end"){Calls.engine?.stop();stopSelf();return START_NOT_STICKY}
        // Only a call that is really going on blocks a new one. What is left of the last call is dropped.
        if(Calls.engine!=null&&Calls.state.value.active)return START_NOT_STICKY
        Calls.engine?.stop();Calls.engine=null
        val pass=intent?.getStringExtra("password")?:run{stopSelf();return START_NOT_STICKY}
        val room=intent.getStringExtra("room").orEmpty()
        if(!SystemCalls.mayStart(room)){stopSelf();return START_NOT_STICKY}
        val cameraAllowed=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        try{
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("active_call","Ongoing calls",NotificationManager.IMPORTANCE_LOW))
            val flagsPi=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),flagsPi)
            val end=PendingIntent.getService(this,2,Intent(this,CallService::class.java).setAction("end"),flagsPi)
            val video=intent.getBooleanExtra("video",false)
            val name=if(intent.getStringExtra("room").isNullOrEmpty())"Call by link" else displayName(intent.getStringExtra("name")?:"CaraTiempo")
            val note=Notification.Builder(this,"active_call").setContentText(if(video)"Video call" else "Voice call")
                .setStyle(Notification.CallStyle.forOngoingCall(CallNotifications.person(name),end)).setCategory(Notification.CATEGORY_CALL)
                .setSmallIcon(com.caratiempo.app.R.drawable.voice_icon).setContentIntent(open).setOngoing(true).build()
            startForeground(1,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if(cameraAllowed)ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0))
            systemId?.let{SystemCalls.finish(it)}
            systemId=SystemCalls.localId(room).also{SystemCalls.started(applicationContext,it,name,video&&cameraAllowed,false)}
            val engine=CallEngine(applicationContext){stopSelf()}
            Calls.engine=engine;engine.start(pass,video&&cameraAllowed,intent.getStringExtra("room").orEmpty(),intent.getStringExtra("name")?:"Private Room")
        }catch(e:Exception){Calls.engine?.stop("Could not start call. Check permissions.");Calls.state.value=CallState(status="Could not start call. Check permissions.");stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){systemId?.let{SystemCalls.finish(it)};systemId=null;Calls.engine?.stop();Calls.engine=null;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
