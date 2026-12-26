package com.caratiempo.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Foreground-only group calls share the Safari-compatible mesh engine. The normal
 * native one-to-one engine and its background service are deliberately unchanged.
 * No account token in URLs, no persistent WebView credentials or JavaScript bridge.
 */
class GroupCallActivity:ComponentActivity(){
    companion object {
        @Volatile internal var active=false
        internal fun intent(c:android.content.Context,room:String)=Intent(c,GroupCallActivity::class.java).putExtra("room",room)
    }
    private var web:WebView?=null
    private var room=""
    private var credential=""
    private var finished=false
    private var owned=false
    private val audio by lazy{getSystemService(AudioManager::class.java)}
    private var oldMode=AudioManager.MODE_NORMAL
    private fun allowed(uri:Uri)=uri.scheme=="https"&&uri.host==Uri.parse(BASE).host&&uri.port==-1
    private fun page(uri:Uri)=allowed(uri)&&uri.path in setOf("/group","/group.html")&&uri.getQueryParameter("id")==room&&uri.getQueryParameter("native")=="1"
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        room=intent.getStringExtra("room").orEmpty()
        credential=SecretStore.read(this,"account_session")
        if(active||Calls.state.value.active||!room.matches(Regex("[0-9a-fA-F-]{36}"))||credential.isEmpty()){finish();return}
        active=true;owned=true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor=android.graphics.Color.rgb(13,17,27)
        window.navigationBarColor=window.statusBarColor
        oldMode=audio.mode
        runCatching{
            audio.mode=AudioManager.MODE_IN_COMMUNICATION
            val devices=audio.availableCommunicationDevices
            val output=devices.firstOrNull{it.type in setOf(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,android.media.AudioDeviceInfo.TYPE_USB_HEADSET)}
                ?:devices.firstOrNull{it.type==android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
            output?.let{audio.setCommunicationDevice(it)}
        }
        val config=JSONObject().put("token",credential).put("deviceId",Preferences.device(this)).put("native",true).toString()
        web=WebView(this).apply{
            setBackgroundColor(android.graphics.Color.rgb(13,17,27))
            settings.javaScriptEnabled=true
            settings.domStorageEnabled=false
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.mediaPlaybackRequiresUserGesture=false
            webChromeClient=object:WebChromeClient(){
                override fun onPermissionRequest(request:PermissionRequest){
                    runOnUiThread{
                        if(!allowed(request.origin)||!page(Uri.parse(url.orEmpty()))){request.deny();return@runOnUiThread}
                        val grants=request.resources.filter{
                            (it==PermissionRequest.RESOURCE_AUDIO_CAPTURE&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)||
                            (it==PermissionRequest.RESOURCE_VIDEO_CAPTURE&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
                        }
                        if(grants.isEmpty())request.deny() else request.grant(grants.toTypedArray())
                    }
                }
            }
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                    if(!request.isForMainFrame)return true
                    if(allowed(request.url)&&request.url.path=="/group-close"){end();return true}
                    return !page(request.url)
                }
                override fun onPageFinished(view:WebView,url:String){
                    if(!page(Uri.parse(url))||finished)return
                    // JSONObject supplies escaped literals; credential is never stored on disk.
                    view.evaluateJavascript("window.ctGroupStart && window.ctGroupStart("+config+")",null)
                }
            }
            loadUrl(BASE+"/group.html?id="+room+"&native=1")
        }
        setContentView(web!!)
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){end()}})
    }
    private fun end(){
        if(finished||!owned)return
        finished=true
        web?.evaluateJavascript("window.ctLeave && window.ctLeave()",null)
        // Ensure the account membership is released even when the WebView failed to load.
        val t=credential;val r=room
        CoroutineScope(Dispatchers.IO).launch{runCatching{AccountApi.request("calls/end",t,JSONObject().put("id",r))}}
        finish()
    }
    override fun onStop(){super.onStop();if(owned&&!finished&&!isChangingConfigurations)end()}
    override fun onDestroy(){
        if(owned){active=false;runCatching{audio.clearCommunicationDevice();audio.mode=oldMode}}
        web?.destroy();web=null;super.onDestroy()
    }
}
