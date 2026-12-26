package com.caratiempo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

internal object CallNotifications {
    // Android never lets an app change a channel's sound or vibration later, so ringing calls have their own.
    const val CHANNEL="ringing_calls"
    private const val OLD_CHANNEL="incoming_calls"
    private const val MISSED="missed_calls"
    private const val ID=72
    val changed=MutableStateFlow(0L)
    // In-process receipt proves the SDK delivered the test independently of the system banner.
    val testReceipt=MutableStateFlow(0L)
    private fun manager(c:Context)=c.getSystemService(NotificationManager::class.java)
    fun configured(c:Context)=FirebaseApp.getApps(c).isNotEmpty()
    fun allowed(c:Context)=manager(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        manager(c).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    fun channels(c:Context){
        val audio=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val old=manager(c).getNotificationChannel(OLD_CHANNEL)
        // Someone who switched incoming calls off keeps them off.
        val importance=if(old?.importance==NotificationManager.IMPORTANCE_NONE)NotificationManager.IMPORTANCE_NONE else NotificationManager.IMPORTANCE_HIGH
        manager(c).createNotificationChannel(NotificationChannel(CHANNEL,"Incoming calls",importance).apply{
            description="Rings with this phone's own ringtone until you answer";enableVibration(true);vibrationPattern=Ringer.PATTERN
            setSound(android.provider.Settings.System.DEFAULT_RINGTONE_URI,audio)
            lockscreenVisibility=Notification.VISIBILITY_PUBLIC
        })
        if(old!=null)manager(c).deleteNotificationChannel(OLD_CHANNEL)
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
    fun hide(c:Context,id:String){manager(c).cancel(id,ID)}
    fun hideAll(c:Context){manager(c).activeNotifications.filter{it.id==ID}.forEach{manager(c).cancel(it.tag,ID)};changed.update{it+1}}
    fun hideMissed(c:Context){manager(c).activeNotifications.filter{it.id==ID&&it.tag?.startsWith("missed:")==true}.forEach{manager(c).cancel(it.tag,ID)}}

    /** Whether Android lets a call fill the lock screen. Always true before Android 14. */
    fun fullScreenAllowed(c:Context)=Build.VERSION.SDK_INT<34||manager(c).canUseFullScreenIntent()

    private fun avatar(name:String):Icon{
        val size=160;val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0xFF2A4372.toInt()}
        canvas.drawCircle(size/2f,size/2f,size/2f,paint)
        paint.apply{color=0xFFE3EEFF.toInt();textSize=size*.44f;textAlign=Paint.Align.CENTER;typeface=Typeface.DEFAULT_BOLD}
        canvas.drawText(name.take(1).uppercase(),size/2f,size/2f-(paint.ascent()+paint.descent())/2,paint)
        return Icon.createWithBitmap(bitmap)
    }
    fun person(name:String)=Person.Builder().setName(name).setIcon(avatar(name)).setImportant(true).build()

    /**
     * Android decides how this looks: a full screen over the lock screen, or a banner with Accept and Decline while the
     * phone is in use. FLAG_INSISTENT makes the system repeat the ringtone and vibration, even if this app is put to
     * sleep, and stop the moment the notification is removed. Posting it again with `quiet` stops only the sound.
     */
    fun showIncoming(c:Context,call:Ringing,quiet:Boolean){
        channels(c)
        val left=call.until-System.currentTimeMillis()
        if(!allowed(c)||left<=0)return
        if(!quiet&&manager(c).activeNotifications.any{it.id==ID&&it.tag==call.id})return
        val name=if(call.test)"Practice call" else call.label.ifBlank{"CaraTiempo"}
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=PendingIntent.getActivity(c,1,IncomingCallActivity.intent(c,call,false),flags)
        val accept=PendingIntent.getActivity(c,2,IncomingCallActivity.intent(c,call,true),flags)
        val decline=PendingIntent.getBroadcast(c,3,IncomingCallActivity.fill(Intent(c,DeclineReceiver::class.java),call),flags)
        val n=Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.voice_icon)
            .setContentText(if(call.test)"Simulated call. No one is calling." else if(call.group){if(call.video)"Incoming group video call" else "Incoming group voice call"} else if(call.video)"Incoming video call" else "Incoming voice call")
            .setStyle(Notification.CallStyle.forIncomingCall(person(name),decline,accept).setIsVideo(call.video))
            .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open).setFullScreenIntent(open,true).setOngoing(true).setOnlyAlertOnce(quiet).setTimeoutAfter(left)
            .setColor(0xFF1565E0.toInt())
            // A lone member of a group that only alerts through its summary makes no sound at all.
            .apply{if(quiet)setGroup("silenced").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)}.build()
        if(!quiet)n.flags=n.flags or Notification.FLAG_INSISTENT
        runCatching{manager(c).notify(call.id,ID,n)}
    }
    private fun showMissed(c:Context,id:String,username:String,video:Boolean){
        channels(c)
        if(!allowed(c))return
        val launch=Intent(c,MainActivity::class.java).setAction(MainActivity.RECENTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(c,4,launch,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val name=displayName(username).ifBlank{"CaraTiempo"}
        manager(c).notify("missed:$id",ID,Notification.Builder(c,MISSED).setSmallIcon(R.drawable.voice_icon).setLargeIcon(avatar(name))
            .setContentTitle(name).setContentText(if(video)"Missed video call" else "Missed voice call").setCategory(Notification.CATEGORY_MISSED_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(open).build())
    }
    private fun showTest(c:Context){
        channels(c)
        if(!allowed(c))return
        val open=PendingIntent.getActivity(c,5,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager(c).notify("test",ID,Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.voice_icon).setContentTitle("CaraTiempo").setContentText("Notifications are working")
            .setCategory(Notification.CATEGORY_MESSAGE).setAutoCancel(true).setContentIntent(open).setTimeoutAfter(60_000).build())
    }
    /** Runs on the messaging thread, one message at a time. `sent` is when the server handed the message over. */
    fun receive(c:Context,data:Map<String,String>,sent:Long=0){
        val session=SecretStore.read(c,"account_session")
        if(session.isEmpty()||data["binding"]!=binding(session))return
        val id=data["id"]?:return
        val type=data["type"]?:return
        if(type!="test"&&runCatching{UUID.fromString(id)}.isFailure)return
        val name=data["name"].orEmpty().take(48)
        val video=data["video"]=="true"
        when(type){
            // Remembered even if the call itself has not arrived yet, so it stays quiet when it does.
            "cancel"->IncomingCalls.end(c,id)
            "missed"->{IncomingCalls.end(c,id);showMissed(c,id,name,video)}
            "test"->{testReceipt.value=System.currentTimeMillis();showTest(c)}
            "call"->{
                if(IncomingCalls.closed(c,id)||Calls.state.value.active||GroupCallActivity.active)return
                val check=runBlocking{IncomingCalls.check(session,id)}
                val now=System.currentTimeMillis()
                val call=RingRules.decide(Ringing(id,name,video,group=data["group"]=="true"),check,if(sent>0)now-sent else 0,now)
                if(call!=null)IncomingCalls.ring(c,call)
                else{IncomingCalls.end(c,id);if((check as? RingCheck.Over)?.missed==true)showMissed(c,id,name,video)}
            }
            else->return
        }
        changed.update{it+1}
    }
}

class CaraMessagingService:FirebaseMessagingService(){
    override fun onMessageReceived(message:RemoteMessage){CallNotifications.receive(applicationContext,message.data,message.sentTime)}
    override fun onNewToken(token:String){
        // The app also registers on every foreground resume, in case this process is
        // killed before the callback finishes. Never upload a token without a session.
        val credential=SecretStore.read(this,"account_session")
        if(credential.isNotEmpty()&&CallNotifications.allowed(this)){
            runCatching{runBlocking{CallNotifications.subscribe(this@CaraMessagingService,credential,token)}}
        }
    }
}
