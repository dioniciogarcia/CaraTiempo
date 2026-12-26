package com.caratiempo.wear

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class WifiPhase { Idle, Connecting, Ready, Unavailable }

/** Main-thread, call-scoped Wi-Fi lease. Never changes the user's global Wi-Fi or Bluetooth settings. */
internal object CallNetwork {
    private val handler=Handler(Looper.getMainLooper())
    private var manager:ConnectivityManager?=null
    private var callback:ConnectivityManager.NetworkCallback?=null
    private var bound:Network?=null
    private var timer:Runnable?=null
    private var completion:((WifiPhase)->Unit)?=null
    val status=MutableStateFlow("System network")
    val onWifi get()=bound!=null
    /** Tells a running call that it is on another network now. */
    var moved:(()->Unit)?=null
    var serviceOwned=false
        private set

    fun claimForService(){
        serviceOwned=true
        completion=null
        timer?.let{handler.removeCallbacks(it)};timer=null
    }

    /** Reports Ready once, then Idle if nobody used it in time, or Unavailable if it never came or was lost. */
    fun request(context:Context,onPhase:(WifiPhase)->Unit){
        release()
        val cm=runCatching{context.applicationContext.getSystemService(ConnectivityManager::class.java)}.getOrNull()
        if(cm==null){onPhase(WifiPhase.Unavailable);return}
        manager=cm
        completion=onPhase
        val cb=object:ConnectivityManager.NetworkCallback(){
            override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities){
                if(callback!==this||bound!=null)return
                // The call already found its way through the phone; moving it back would only interrupt it again.
                if(serviceOwned&&Calls.state.value.connected)return
                if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return
                if(!runCatching{cm.bindProcessToNetwork(network)}.getOrDefault(false))return
                bound=network
                runCatching{AccountApi.resetConnections()}
                timer?.let{handler.removeCallbacks(it)};timer=null
                status.value="Watch Wi-Fi"
                // A ready but backgrounded preparation must not hold the radio indefinitely.
                timer=Runnable{if(callback===this&&!serviceOwned)stop(WifiPhase.Idle)}
                timer?.let{handler.postDelayed(it,20000L)}
                completion?.invoke(WifiPhase.Ready)
                moved?.invoke()
            }
            override fun onLost(network:Network){
                if(callback!==this||bound!=network)return
                if(!serviceOwned){stop(WifiPhase.Unavailable);status.value="Wi-Fi lost · system";return}
                // A call goes on through the phone if it can. Wi-Fi gets a minute to come back in case it cannot.
                runCatching{cm.bindProcessToNetwork(null)}
                bound=null
                runCatching{AccountApi.resetConnections()}
                status.value="Wi-Fi lost · system"
                timer?.let{handler.removeCallbacks(it)}
                timer=Runnable{if(callback===this&&bound==null){callback=null;runCatching{cm.unregisterNetworkCallback(this)}}}
                timer?.let{handler.postDelayed(it,60000L)}
                moved?.invoke()
            }
            override fun onUnavailable(){
                if(callback===this&&bound==null&&!serviceOwned)stop(WifiPhase.Unavailable)
            }
        }
        callback=cb
        try{
            val request=NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.requestNetwork(request,cb,handler)
            timer=Runnable{if(callback===cb&&bound==null)stop(WifiPhase.Unavailable)}
            timer?.let{handler.postDelayed(it,12000L)}
        }catch(_:Exception){stop(WifiPhase.Unavailable)}
    }

    private fun stop(phase:WifiPhase){
        val done=completion
        release()
        done?.invoke(phase)
    }

    fun release(){
        timer?.let{handler.removeCallbacks(it)};timer=null
        completion=null
        val cm=manager
        val cb=callback
        callback=null
        if(bound!=null){
            runCatching{cm?.bindProcessToNetwork(null)}
            runCatching{AccountApi.resetConnections()}
        }
        bound=null
        if(cb!=null)runCatching{cm?.unregisterNetworkCallback(cb)}
        manager=null
        serviceOwned=false
        status.value="System network"
    }
}
