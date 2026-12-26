package com.caratiempo.wear

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Handler
import android.os.Looper

/** Decides which system reports really mean "you are somewhere else now". */
internal class LinkTracker{
    private var current:Long?=null
    private var seen=false
    private var addresses:Set<String> = emptySet()
    val online get()=current!=null
    /** True when this is another network than the one the call was using. */
    fun available(id:Long):Boolean{
        if(current==id)return false
        val moved=seen;current=id;seen=true;addresses=emptySet();return moved
    }
    fun lost(id:Long){if(current==id){current=null;addresses=emptySet()}}
    /** True when the phone got entirely new addresses on the same network, for example after a router restart. */
    fun links(id:Long,now:Set<String>):Boolean{
        if(id!=current||now.isEmpty())return false
        val before=addresses;addresses=now
        return before.isNotEmpty()&&before.none{it in now}
    }
}

/** Tells the call when the phone changes between Wi-Fi and mobile data. Android reports it; nothing is polled. */
internal class NetworkWatch(context:Context,private val changed:()->Unit){
    private val manager=context.getSystemService(ConnectivityManager::class.java)
    private val main=Handler(Looper.getMainLooper())
    private val tracker=LinkTracker()
    private var running=false
    val online get()=tracker.online||manager.activeNetwork!=null
    private val callback=object:ConnectivityManager.NetworkCallback(){
        override fun onAvailable(network:Network){if(running&&tracker.available(network.networkHandle))changed()}
        override fun onLost(network:Network){tracker.lost(network.networkHandle)}
        override fun onLinkPropertiesChanged(network:Network,links:LinkProperties){
            // Temporary link-local addresses come and go without meaning anything.
            val addresses=links.linkAddresses.map{it.address}.filterNot{it.isLinkLocalAddress||it.isLoopbackAddress}.mapNotNull{it.hostAddress}.toSet()
            if(running&&tracker.links(network.networkHandle,addresses))changed()
        }
    }
    fun start(){if(!running)running=runCatching{manager.registerDefaultNetworkCallback(callback,main)}.isSuccess}
    fun stop(){if(running){running=false;runCatching{manager.unregisterNetworkCallback(callback)}}}
}
