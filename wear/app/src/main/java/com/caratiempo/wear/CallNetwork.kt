package com.caratiempo.wear

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class WifiPhase { Connecting, Ready, Unavailable }

/** Main-thread, call-scoped Wi-Fi lease. Never changes the user's global Wi-Fi or Bluetooth settings. */
internal object CallNetwork {
    private val handler=Handler(Looper.getMainLooper())
    private var manager:ConnectivityManager?=null
    private var callback:ConnectivityManager.NetworkCallback?=null
    private var bound:Network?=null
    private var timer:Runnable?=null
    private var completion:((Boolean)->Unit)?=null
    val status=MutableStateFlow("System network")
    val onWifi get()=bound!=null
    var serviceOwned=false
        private set

    fun claimForService(){
        serviceOwned=true
        completion=null
        timer?.let{handler.removeCallbacks(it)};timer=null
    }

    fun request(context:Context,onReady:(Boolean)->Unit){
        release()
        val cm=runCatching{context.applicationContext.getSystemService(ConnectivityManager::class.java)}.getOrNull()
        if(cm==null){onReady(false);return}
        manager=cm
        completion=onReady
        val cb=object:ConnectivityManager.NetworkCallback(){
            override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities){
                if(callback!==this||bound!=null)return
                if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return
                if(!runCatching{cm.bindProcessToNetwork(network)}.getOrDefault(false))return
                bound=network
                runCatching{AccountApi.resetConnections()}
                timer?.let{handler.removeCallbacks(it)};timer=null
                status.value="Watch Wi-Fi"
                // A ready but backgrounded preparation must not hold the radio indefinitely.
                timer=Runnable{if(callback===this&&!serviceOwned)fail()}
                timer?.let{handler.postDelayed(it,20000L)}
                completion?.invoke(true)
            }
            override fun onLost(network:Network){
                if(callback!==this||bound!=network)return
                val owned=serviceOwned
                val done=completion
                release()
                serviceOwned=owned
                status.value="Wi-Fi lost · system"
                if(!owned)done?.invoke(false)
            }
            override fun onUnavailable(){
                if(callback===this&&bound==null)fail()
            }
        }
        callback=cb
        try{
            val request=NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.requestNetwork(request,cb,handler)
            timer=Runnable{if(callback===cb&&bound==null)fail()}
            timer?.let{handler.postDelayed(it,12000L)}
        }catch(_:Exception){fail()}
    }

    private fun fail(){
        val done=completion
        release()
        done?.invoke(false)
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
