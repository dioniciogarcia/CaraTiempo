package com.caratiempo.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The activity is only a view; the foreground service owns the call and all of its media. */
class GroupCallActivity:CallHost(){
    companion object{
        internal val active:Boolean get()=NativeGroups.state.value.room.isNotEmpty()
        internal fun intent(c:Context,room:String="",video:Boolean=false)=Intent(c,GroupCallActivity::class.java).putExtra("room",room).putExtra("video",video)
    }
    override fun report(message:String){}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val room=intent.getStringExtra("room").orEmpty()
        val token=SecretStore.read(this,"account_session")
        if(Calls.state.value.active||token.isEmpty()||(!active&&!room.matches(Regex("[0-9a-fA-F-]{36}")))){finish();return}
        if(!active){
            if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){finish();return}
            NativeGroups.state.value=NativeGroupState(room=room,video=intent.getBooleanExtra("video",false))
            startForegroundService(Intent(this,GroupCallService::class.java).putExtra("room",room).putExtra("video",intent.getBooleanExtra("video",false)))
        }
        WindowCompat.setDecorFitsSystemWindows(window,false)
        window.statusBarColor=android.graphics.Color.TRANSPARENT;window.navigationBarColor=android.graphics.Color.TRANSPARENT
        setContent{
            CaraTheme(dark=true){
                val state by NativeGroups.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.room){applyCallWindow(state.room.isNotEmpty());if(state.room.isEmpty())finish()}
                BackHandler{moveTaskToBack(true)}
                ActiveGroup(state,true,::groupCamera){moveTaskToBack(true)}
            }
        }
    }
}