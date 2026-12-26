package com.caratiempo.app

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

/** No activity or WebView lifetime owns a group call. Android keeps the capture permission via this FGS. */
class GroupCallService:Service(){
    private var systemId:String?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="end"){NativeGroups.engine?.finish();stopSelf();return START_NOT_STICKY}
        if(NativeGroups.engine!=null&&GroupCallActivity.active)return START_NOT_STICKY
        val room=intent?.getStringExtra("room").orEmpty()
        val token=SecretStore.read(this,"account_session")
        if(!SystemCalls.mayStart(room)||room.isBlank()||token.isBlank()||Calls.state.value.active){NativeGroups.state.value=NativeGroupState();stopSelf();return START_NOT_STICKY}
        try{
            val video=intent?.getBooleanExtra("video",false)==true
            val cameraAllowed=video&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("active_call","Ongoing calls",NotificationManager.IMPORTANCE_LOW))
            val pi=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open=PendingIntent.getActivity(this,71,GroupCallActivity.intent(this,room,video),pi)
            val end=PendingIntent.getService(this,72,Intent(this,GroupCallService::class.java).setAction("end"),pi)
            val note=Notification.Builder(this,"active_call").setContentText(if(video)"Group video call" else "Group voice call")
                .setStyle(Notification.CallStyle.forOngoingCall(CallNotifications.person("Group call"),end)).setCategory(Notification.CATEGORY_CALL)
                .setSmallIcon(R.drawable.voice_icon).setContentIntent(open).setOngoing(true).build()
            startForeground(71,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if(cameraAllowed)ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0))
            systemId=room.also{SystemCalls.started(applicationContext,it,"Group call",cameraAllowed,true)}
            val engine=NativeGroupEngine(applicationContext,token,room,video,room){stopSelf()}
            NativeGroups.engine=engine;engine.start()
        }catch(e:Exception){NativeGroups.engine?.finish(false,"Could not start group call");NativeGroups.state.value=NativeGroupState(status="Could not start group call");stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){systemId?.let{SystemCalls.finish(it)};systemId=null;NativeGroups.engine?.finish();NativeGroups.engine=null;NativeGroups.state.value=NativeGroupState();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
