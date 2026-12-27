package com.caratiempo.app

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * The call over the lock screen. It is separate from the app on purpose: it can only ever show one call, never
 * contacts or Recents, so nothing private is reachable while the phone is locked. When the call ends it closes
 * and the lock screen is back.
 */
class IncomingCallActivity:CallHost(){
    companion object{
        private const val ACCEPT="com.caratiempo.app.ACCEPT_CALL"
        private const val SHOW="com.caratiempo.app.INCOMING_CALL"
        internal fun fill(intent:Intent,call:Ringing)=intent.setData(Uri.parse("caratiempo://call/"+call.id))
            .putExtra("id",call.id).putExtra("name",call.username).putExtra("video",call.video).putExtra("until",call.until).putExtra("test",call.test).putExtra("group",call.group).putExtra("alias",call.alias)
        internal fun intent(c:Context,call:Ringing,accept:Boolean)=fill(Intent(c,IncomingCallActivity::class.java),call).setAction(if(accept)ACCEPT else SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        internal fun read(intent:Intent):Ringing?{
            val id=intent.getStringExtra("id")?:return null
            return Ringing(id,intent.getStringExtra("name").orEmpty(),intent.getBooleanExtra("video",false),intent.getLongExtra("until",0),intent.getBooleanExtra("test",false),intent.getBooleanExtra("group",false),intent.getStringExtra("alias").orEmpty())
        }
    }
    override fun report(message:String){Toast.makeText(applicationContext,message,Toast.LENGTH_LONG).show()}
    private fun locked()=getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun open(intent:Intent){
        val call=read(intent)?:return
        val accept=intent.action==ACCEPT
        // Used once: turning the screen must not answer again.
        intent.action=SHOW
        IncomingCalls.restore(applicationContext,call)
        if(!accept)return
        if(IncomingCalls.current.value?.id==call.id)answer(call)
        else if(!Calls.state.value.active)report("This call has ended.")
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);open(intent)}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true);setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        window.statusBarColor=android.graphics.Color.TRANSPARENT
        window.navigationBarColor=android.graphics.Color.TRANSPARENT
        open(intent)
        setContent{
            CaraTheme(dark=true){
                val state by Calls.state.collectAsStateWithLifecycle()
                val group by NativeGroups.state.collectAsStateWithLifecycle()
                // People can be added while this call is still over the lock screen; it goes on right here.
                val grown=group.room.isNotEmpty()&&group.adopted
                val ringing by IncomingCalls.current.collectAsStateWithLifecycle()
                val shown=answering?:ringing
                val owner=LocalLifecycleOwner.current
                LaunchedEffect(state.active){
                    if(state.active){
                        applyCallWindow(true)
                        answering=null
                        // With the phone unlocked the call belongs in the app; over the lock screen it stays here.
                        if(!locked()){
                            startActivity(Intent(this@IncomingCallActivity,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                            finishAndRemoveTask()
                        }
                    }
                }
                LaunchedEffect(shown,state.active,grown){if(shown==null&&!state.active&&!grown){delay(150);finishAndRemoveTask()}}
                // A group call that was answered here has its own screen.
                LaunchedEffect(group.room){if(group.room.isNotEmpty()&&!group.adopted){answering=null;finishAndRemoveTask()}}
                // The message that a call is over can get lost, so while this is on screen, ask.
                LaunchedEffect(ringing?.id,owner){
                    val call=ringing
                    if(call!=null&&!call.test)owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
                        while(true){
                            if(answering==null&&IncomingCalls.check(SecretStore.read(applicationContext,"account_session"),call.id) is RingCheck.Over&&answering==null)IncomingCalls.end(applicationContext,call.id)
                            delay(4_000)
                        }
                    }
                }
                Box(Modifier.fillMaxSize().background(DarkPalette.background)){
                    if(state.active)ActiveCall(state,canAdd=!locked())
                    else if(grown)ActiveGroup(group,!locked(),::groupCamera,null)
                    else if(shown!=null)IncomingScreen(shown,answering!=null,onAccept={answer(shown)},onDecline={decline(shown)},onReply={decline(shown,it)})
                }
            }
        }
    }
}

