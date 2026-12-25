package com.caratiempo.tv

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** TV A2DP output does not imply a headset microphone. Only offer communication routes
 * actually exposed to this app; older Android uses the legacy SCO request, not a guarantee. */
@Suppress("DEPRECATION")
internal class TvAudioRouter(private val audio: AudioManager) {
    private val oldMode = audio.mode
    private var legacySco = false
    private fun devices(flags:Int)=runCatching{audio.getDevices(flags).toList()}.getOrDefault(emptyList())
    private fun available():List<AudioDeviceInfo> =
        if(Build.VERSION.SDK_INT>=31)runCatching{audio.availableCommunicationDevices}.getOrDefault(emptyList()) else emptyList()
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
        audio.mode=AudioManager.MODE_IN_COMMUNICATION
        // Prefer a real duplex headset if exposed; otherwise let Android route.
        if(Build.VERSION.SDK_INT>=31){
            available().firstOrNull{it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET)}?.let{select(it.id)}
        }else if(scoAvailable()&&devices(AudioManager.GET_DEVICES_OUTPUTS).any{it.type==AudioDeviceInfo.TYPE_BLUETOOTH_SCO})select(-2)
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
            if(id==-1){audio.clearCommunicationDevice();true}
            else available().firstOrNull{it.id==id}?.let{audio.setCommunicationDevice(it)}?:false
        }else{
            when(id){
                -2 -> if(scoAvailable()){if(!legacySco){audio.startBluetoothSco();legacySco=true};audio.isBluetoothScoOn=true;true}else false
                -1 -> {stopSco();true}
                else -> false
            }
        }
    }.getOrDefault(false)
    private fun stopSco(){if(legacySco){runCatching{audio.isBluetoothScoOn=false;audio.stopBluetoothSco()};legacySco=false}}
    fun stop(){
        if(Build.VERSION.SDK_INT>=31)runCatching{audio.clearCommunicationDevice()} else stopSco()
        runCatching{audio.mode=oldMode}
    }
}
