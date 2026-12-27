package com.caratiempo.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

internal class DialTone {
    private val handler=Handler(Looper.getMainLooper())
    private var tone:ToneGenerator?=null
    private var running=false
    private val pulse=object:Runnable{
        override fun run(){
            if(!running)return
            runCatching{tone?.startTone(ToneGenerator.TONE_SUP_RINGTONE,1800)}
            handler.postDelayed(this,4500)
        }
    }
    fun start(){
        if(running)return
        tone=runCatching{ToneGenerator(AudioManager.STREAM_VOICE_CALL,55)}.getOrNull()?:return
        running=true;pulse.run()
    }
    fun stop(){running=false;handler.removeCallbacks(pulse);runCatching{tone?.stopTone();tone?.release()};tone=null}
}

internal object QuickReplies {
    val messages=linkedMapOf(
        "reply_work" to "No puedo responder ahora, estoy trabajando.",
        "reply_later" to "Te llamo más tarde.",
        "reply_busy" to "Estoy ocupada/o en este momento.",
        "reply_driving" to "Estoy conduciendo. Te llamo después."
    )
    data class Reply(val call:String,val name:String,val code:String)
    val shown=MutableStateFlow<Reply?>(null)
    fun receive(call:String,name:String,code:String):Boolean{
        if(code !in messages)return false
        if(shown.value?.call!=call)shown.value=Reply(call,name,code)
        return true
    }
}
@Composable internal fun QuickReplyScreen(reply:QuickReplies.Reply,onClose:()->Unit){
    val context=androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(reply.call){
        runCatching {
            val effect=VibrationEffect.createWaveform(longArrayOf(0,600,200,600,200,600),-1)
            val v=context.getSystemService(VibratorManager::class.java).defaultVibrator
            if(Build.VERSION.SDK_INT>=33)v.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
            else @Suppress("DEPRECATION") v.vibrate(effect,android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF0D1626)).safeDrawingPadding()){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(26.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            Text(reply.name,color=Color(0xFFA7D0FF),fontSize=28.sp,textAlign=TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Text(QuickReplies.messages[reply.code].orEmpty(),color=Color.White,fontSize=42.sp,lineHeight=50.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Text("Llamada finalizada",color=Color(0xFFB2C9E9),fontSize=20.sp)
            Spacer(Modifier.height(42.dp))
            Button(onClick=onClose,modifier=Modifier.fillMaxWidth().heightIn(min=70.dp),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF2768BD),contentColor=Color.White)){
                Text("Entendido",fontSize=27.sp,fontWeight=FontWeight.SemiBold)
            }
        }
    }
}

internal object ContactShortcut {
    const val ACTION="com.caratiempo.app.QUICK_CALL"
    private fun key(owner:String,id:String,video:Boolean)="$owner:$id:$video"
    fun valid(context:Context,intent:Intent):Boolean{
        if(intent.action!=ACTION)return false
        val owner=intent.getStringExtra("owner")?:return false
        val contact=intent.getStringExtra("contact")?:return false
        val nonce=intent.getStringExtra("nonce")?:return false
        return context.getSharedPreferences("quick_contacts",Context.MODE_PRIVATE).getString(key(owner,contact,intent.getBooleanExtra("video",false)),null)==nonce
    }
    fun pin(activity:Activity,owner:String,person:Person,video:Boolean):Boolean{
        if(owner.isBlank()||person.status!="accepted")return false
        val manager=activity.getSystemService(ShortcutManager::class.java)
        if(!manager.isRequestPinShortcutSupported)return false
        val prefs=activity.getSharedPreferences("quick_contacts",Context.MODE_PRIVATE)
        val key=key(owner,person.id,video)
        val nonce=prefs.getString(key,null)?:java.util.UUID.randomUUID().toString().also{prefs.edit().putString(key,it).apply()}
        val shortcutIntent=Intent(activity,MainActivity::class.java).setAction(ACTION).putExtra("nonce",nonce)
            .putExtra("owner",owner).putExtra("contact",person.id).putExtra("video",video)
        val image=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image);canvas.drawColor(0xFF35588C.toInt())
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.WHITE;textSize=92f;textAlign=Paint.Align.CENTER;typeface=Typeface.DEFAULT_BOLD}
        canvas.drawText(person.label.take(1).uppercase(),96f,96f-(paint.ascent()+paint.descent())/2,paint)
        val info=ShortcutInfo.Builder(activity,"contact-$owner-${person.id}-$video")
            .setShortLabel(person.label.take(24)).setLongLabel((if(video)"Video: " else "Call: ")+person.label)
            .setIcon(Icon.createWithAdaptiveBitmap(image)).setIntent(shortcutIntent).build()
        return runCatching{manager.requestPinShortcut(info,null)}.getOrDefault(false)
    }
}
