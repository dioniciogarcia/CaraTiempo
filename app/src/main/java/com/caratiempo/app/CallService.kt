package com.caratiempo.app

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

class CallService:Service(){
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="end"){Calls.engine?.stop();stopSelf();return START_NOT_STICKY}
        if(Calls.engine!=null)return START_NOT_STICKY
        val pass=intent?.getStringExtra("password")?:run{stopSelf();return START_NOT_STICKY}
        val cameraAllowed=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        try{
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("active_call","Ongoing calls",NotificationManager.IMPORTANCE_LOW))
            val flagsPi=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),flagsPi)
            val end=PendingIntent.getService(this,2,Intent(this,CallService::class.java).setAction("end"),flagsPi)
            val note=Notification.Builder(this,"active_call").setContentTitle("CaraTiempo").setContentText("Private call in progress")
                .setSmallIcon(com.caratiempo.app.R.drawable.voice_icon).setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(null,"End call",end).build()).build()
            startForeground(1,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if(cameraAllowed)ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0))
            val engine=CallEngine(applicationContext){stopSelf()}
            Calls.engine=engine;engine.start(pass,intent.getBooleanExtra("video",false)&&cameraAllowed,intent.getStringExtra("room").orEmpty(),intent.getStringExtra("name")?:"Private Room")
        }catch(e:Exception){Calls.engine?.stop("Could not start call. Check permissions.");Calls.state.value=CallState(status="Could not start call. Check permissions.");stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){Calls.engine?.stop();Calls.engine=null;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
