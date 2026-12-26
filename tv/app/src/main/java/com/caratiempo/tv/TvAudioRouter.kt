package com.caratiempo.tv

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

internal data class TvDevice(val id:Int,val type:Int,val name:String)
/** Which device should carry a call on the TV. Only the decisions; Android details are below. */
internal object TvRoutes{
    /** Headsets with their own microphone, best first. LE Audio sounds better than classic Bluetooth. */
    private val headsets=listOf(AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET)
    fun best(devices:List<TvDevice>)=devices.filter{it.type in headsets}.minByOrNull{headsets.indexOf(it.type)}
    /** A headset that was connected during the call takes over, as people expect. */
    fun arrived(before:List<TvDevice>,after:List<TvDevice>)=best(after.filter{new->before.none{it.type==new.type&&it.name==new.name}})
    fun present(devices:List<TvDevice>,wanted:TvDevice)=devices.any{it.type==wanted.type&&it.name==wanted.name}
}

/** TV A2DP output does not imply a headset microphone. Only offer communication routes
 * actually exposed to this app; older Android uses the legacy SCO request, not a guarantee. */
@Suppress("DEPRECATION")
internal class TvAudioRouter(context:Context,private val changed:()->Unit){
    private val audio=context.getSystemService(AudioManager::class.java)
    private val main=Handler(Looper.getMainLooper())
    private var legacySco = false
    private var running=false
    private var known=emptyList<TvDevice>()
    /** Null means that the TV decides by itself. */
    private var chosen:TvDevice?=null
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAcceptsDelayedFocusGain(true)
        // Another app that spoke in between may have left the TV in a different mode.
        .setOnAudioFocusChangeListener({change->if(running&&change==AudioManager.AUDIOFOCUS_GAIN)claim()},main).build()
    private val watcher=object:AudioDeviceCallback(){
        override fun onAudioDevicesAdded(added:Array<out AudioDeviceInfo>){if(running)devicesChanged()}
        override fun onAudioDevicesRemoved(removed:Array<out AudioDeviceInfo>){if(running)devicesChanged()}
    }
    private fun devices(flags:Int)=runCatching{audio.getDevices(flags).toList()}.getOrDefault(emptyList())
    private fun available():List<AudioDeviceInfo> =
        if(Build.VERSION.SDK_INT>=31)runCatching{audio.availableCommunicationDevices}.getOrDefault(emptyList())
        else devices(AudioManager.GET_DEVICES_OUTPUTS).filter{it.type==AudioDeviceInfo.TYPE_BLUETOOTH_SCO}
    private fun read()=available().map{TvDevice(it.id,it.type,it.productName?.toString().orEmpty())}
    private fun name(d:AudioDeviceInfo):String=when(d.type){
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth headset"
        AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE -> "USB audio"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "TV speaker"
        AudioDeviceInfo.TYPE_HDMI,AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI audio"
        else -> d.productName.toString()
    }
    private fun scoAvailable()=runCatching{audio.isBluetoothScoAvailableOffCall}.getOrDefault(false)
    fun start(){
        if(running)return
        running=true
        runCatching{audio.mode=AudioManager.MODE_IN_COMMUNICATION}
        runCatching{audio.requestAudioFocus(focus)}
        known=read()
        // Prefer a real duplex headset if exposed; otherwise let Android route.
        TvRoutes.best(known)?.let(::use)
        runCatching{audio.registerAudioDeviceCallback(watcher,main)}
    }
    private fun use(d:TvDevice){select(if(Build.VERSION.SDK_INT>=31)d.id else -2)}
    private fun claim(){runCatching{audio.mode=AudioManager.MODE_IN_COMMUNICATION};val d=chosen;if(d!=null)read().firstOrNull{it.type==d.type&&it.name==d.name}?.let(::use);changed()}
    private fun devicesChanged(){
        val before=known;known=read()
        val new=TvRoutes.arrived(before,known);val now=chosen
        if(new!=null)use(new)
        // The headset went away: another headset, or the TV's own sound again.
        else if(now!=null&&!TvRoutes.present(known,now))TvRoutes.best(known)?.let(::use)?:select(-1)
        changed()
    }
    fun routes():List<Pair<Int,String>> =
        listOf(-1 to "System audio") + if(Build.VERSION.SDK_INT>=31)available().map{it.id to name(it)}
        else if(scoAvailable())listOf(-2 to "Bluetooth call audio (if supported)") else emptyList()
    fun current():String = if(Build.VERSION.SDK_INT>=31)runCatching{audio.communicationDevice?.let(::name)}.getOrNull() ?: "System audio"
        else if(legacySco)"Bluetooth requested" else "System audio"
    fun inputInfo():String{
        val inputs=devices(AudioManager.GET_DEVICES_INPUTS).filter{it.type in listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_WIRED_HEADSET)}
        return if(inputs.isEmpty())"No microphone reported. Connect a USB microphone or compatible headset."
        else "Microphone sources: "+inputs.map{if(it.type==AudioDeviceInfo.TYPE_BUILTIN_MIC)"Built-in mic" else name(it)}.distinct().joinToString(", ")
    }
    fun select(id:Int):Boolean=runCatching{
        if(Build.VERSION.SDK_INT>=31){
            if(id==-1){chosen=null;audio.clearCommunicationDevice();true}
            else available().firstOrNull{it.id==id}?.let{d->audio.setCommunicationDevice(d).also{ok->if(ok)chosen=TvDevice(d.id,d.type,d.productName?.toString().orEmpty())}}?:false
        }else{
            when(id){
                -2 -> if(scoAvailable()){if(!legacySco){audio.startBluetoothSco();legacySco=true};audio.isBluetoothScoOn=true;chosen=known.firstOrNull();true}else false
                -1 -> {chosen=null;stopSco();true}
                else -> false
            }
        }
    }.getOrDefault(false)
    private fun stopSco(){if(legacySco){runCatching{audio.isBluetoothScoOn=false;audio.stopBluetoothSco()};legacySco=false}}
    fun stop(){
        if(!running)return
        running=false
        runCatching{audio.unregisterAudioDeviceCallback(watcher)}
        if(Build.VERSION.SDK_INT>=31)runCatching{audio.clearCommunicationDevice()} else stopSco()
        runCatching{audio.mode=AudioManager.MODE_NORMAL}
        runCatching{audio.abandonAudioFocusRequest(focus)}
    }
}
