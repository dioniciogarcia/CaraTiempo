package com.caratiempo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

internal object CallNotifications {
    const val CHANNEL="incoming_calls"
    private const val MISSED="missed_calls"
    private const val ID=72
    val changed=MutableStateFlow(0L)
    // In-process receipt proves the SDK delivered the test independently of the system banner.
    val testReceipt=MutableStateFlow(0L)
    private val terminal=LinkedHashSet<String>()
    private fun manager(c:Context)=c.getSystemService(NotificationManager::class.java)
    fun configured(c:Context)=FirebaseApp.getApps(c).isNotEmpty()
    fun allowed(c:Context)=manager(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        manager(c).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    fun channels(c:Context){
        val audio=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        manager(c).createNotificationChannel(NotificationChannel(CHANNEL,"Incoming calls",NotificationManager.IMPORTANCE_HIGH).apply{
            description="Incoming CaraTiempo voice and video calls";enableVibration(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),audio)
            lockscreenVisibility=Notification.VISIBILITY_PRIVATE
        })
        manager(c).createNotificationChannel(NotificationChannel(MISSED,"Missed calls and tests",NotificationManager.IMPORTANCE_DEFAULT))
    }
    fun register(c:Context,onResult:(Result<String>)->Unit={}){
        if(!configured(c)){onResult(Result.failure(IllegalStateException("Firebase setup required")));return}
        if(!allowed(c)){onResult(Result.failure(IllegalStateException("Allow notifications in Android settings")));return}
        val token=SecretStore.read(c,"account_session")
        if(token.isEmpty()){onResult(Result.failure(IllegalStateException("Sign in first")));return}
        FirebaseMessaging.getInstance().token.addOnCompleteListener{task->
            if(!task.isSuccessful){onResult(Result.failure(IllegalStateException("Could not register notifications")));return@addOnCompleteListener}
            // Registration is performed in the caller's lifecycle coroutine.
            onResult(Result.success(task.result?:""))
        }
    }
    suspend fun subscribe(c:Context,credential:String,pushToken:String){
        if(credential.isEmpty()||credential!=SecretStore.read(c,"account_session")||!allowed(c))return
        AccountApi.request("fcm/subscribe",credential,JSONObject().put("token",pushToken))
    }
    fun binding(session:String)=MessageDigest.getInstance("SHA-256").digest(session.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
    @Synchronized fun cancel(c:Context,id:String){
        terminal.add(id)
        while(terminal.size>128)terminal.remove(terminal.first())
        manager(c).cancel(id,ID)
        changed.update{it+1}
    }
    @Synchronized fun clear(c:Context){manager(c).activeNotifications.filter{it.id==ID}.forEach{manager(c).cancel(it.tag,ID)};terminal.clear();changed.update{it+1}}
    @Synchronized fun receive(c:Context,data:Map<String,String>){
        val session=SecretStore.read(c,"account_session")
        if(session.isEmpty()||data["binding"]!=binding(session))return
        val id=data["id"]?:return
        val type=data["type"]?:return
        if(type!="test"&&runCatching{UUID.fromString(id)}.isFailure)return
        if(type=="cancel"){cancel(c,id);return}
        if(type=="missed")cancel(c,id)
        if(type=="call"&&(id in terminal||Calls.state.value.active))return
        if(type !in setOf("call","missed","test"))return
        if(type=="test")testReceipt.value=System.currentTimeMillis()
        changed.update{it+1}
        channels(c)
        if(!allowed(c))return
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val name=data["name"].orEmpty().take(24)
        val call=type=="call"
        val video=data["video"]=="true"
        val launch=Intent(c,MainActivity::class.java).setAction("com.caratiempo.app.OPEN_ALERT").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(android.net.Uri.parse("caratiempo://alert/"+id))
        val open=PendingIntent.getActivity(c,0,launch,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text=when(type){"call"->if(video)"Incoming video call" else "Incoming voice call";"missed"->"Missed call";else->"Notifications are working"}
        val n=Notification.Builder(c,if(call||type=="test")CHANNEL else MISSED)
            .setSmallIcon(R.drawable.voice_icon).setContentTitle(if(type=="test")"CaraTiempo" else name.ifBlank{"CaraTiempo"})
            .setContentText(text).setCategory(if(call)Notification.CATEGORY_CALL else Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
        if(type=="test")n.setTimeoutAfter(60_000)
        if(call)n.setTimeoutAfter(30_000).setOnlyAlertOnce(true).addAction(Notification.Action.Builder(android.R.drawable.ic_menu_call,"Open call",open).build())
        manager(c).notify(if(type=="missed")"missed:"+id else id,ID,n.build())
    }
}

class CaraMessagingService:FirebaseMessagingService(){
    override fun onMessageReceived(message:RemoteMessage){CallNotifications.receive(this,message.data)}
    override fun onNewToken(token:String){
        // The app also registers on every foreground resume, in case this process is
        // killed before the callback finishes. Never upload a token without a session.
        val credential=SecretStore.read(this,"account_session")
        if(credential.isNotEmpty()&&CallNotifications.allowed(this)){
            runCatching{kotlinx.coroutines.runBlocking{CallNotifications.subscribe(this@CaraMessagingService,credential,token)}}
        }
    }
}
