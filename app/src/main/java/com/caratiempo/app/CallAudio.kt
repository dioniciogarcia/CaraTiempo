package com.caratiempo.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Where a call is heard and which microphone it uses.
 *
 * Android Telecom, the headset's own buttons and this app can all move the sound. Telecom is asked first, because
 * it also tells watches and headsets; if the phone does not follow, the audio system is asked directly. Once a
 * call has settled, a change made somewhere else counts as the person's choice and is never undone.
 */
internal class CallAudio(context:Context,private val changed:()->Unit){
    private val manager=context.getSystemService(AudioManager::class.java)
    private val main=Handler(Looper.getMainLooper())
    var routes=emptyList<Pair<Int,String>>();private set
    var route="Speaker";private set
    var kind=RouteKind.SPEAKER;private set
    /** The call's id in SystemCalls. */
    var systemId=""
    private var devices=emptyList<RouteDevice>()
    private var infos=emptyList<AudioDeviceInfo>()
    private var wanted:RouteDevice?=null
    private var previous:RouteDevice?=null
    private var running=false
    private var askedAt=0L
    private var tries=0
    private val review=Runnable{review()}
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAcceptsDelayedFocusGain(true)
        // Another app that spoke or rang in between may have left the phone in a different mode.
        .setOnAudioFocusChangeListener({change->if(running&&change==AudioManager.AUDIOFOCUS_GAIN)claim()},main).build()
    private val watcher=object:AudioDeviceCallback(){
        override fun onAudioDevicesAdded(added:Array<out AudioDeviceInfo>){if(running)devicesChanged()}
        override fun onAudioDevicesRemoved(removed:Array<out AudioDeviceInfo>){if(running)devicesChanged()}
    }
    private val listener=AudioManager.OnCommunicationDeviceChangedListener{if(running){refresh();check(400)}}

    fun start(){
        if(running)return
        running=true
        runCatching{manager.mode=AudioManager.MODE_IN_COMMUNICATION}
        runCatching{manager.requestAudioFocus(focus)}
        refresh()
        runCatching{manager.registerAudioDeviceCallback(watcher,main)}
        runCatching{manager.addOnCommunicationDeviceChangedListener({main.post(it)},listener)}
        AudioRoutes.initial(devices)?.let(::use)
    }
    fun choose(id:Int){refresh();devices.firstOrNull{it.id==id}?.let(::use)}
    fun stop(){
        if(!running)return
        running=false;main.removeCallbacks(review)
        runCatching{manager.unregisterAudioDeviceCallback(watcher)}
        runCatching{manager.removeOnCommunicationDeviceChangedListener(listener)}
        runCatching{manager.clearCommunicationDevice()}
        runCatching{manager.mode=AudioManager.MODE_NORMAL}
        runCatching{manager.abandonAudioFocusRequest(focus)}
    }

    private fun claim(){runCatching{manager.mode=AudioManager.MODE_IN_COMMUNICATION};wanted?.let{tries=0;ask(it)}}
    private fun read(d:AudioDeviceInfo)=RouteDevice(d.id,when(d.type){
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE->RouteKind.EARPIECE
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE->RouteKind.SPEAKER
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER->RouteKind.BLUETOOTH
        AudioDeviceInfo.TYPE_HEARING_AID->RouteKind.HEARING
        AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_USB_ACCESSORY->RouteKind.USB
        AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES->RouteKind.WIRED
        else->RouteKind.OTHER
    },d.productName?.toString().orEmpty(),d.type==AudioDeviceInfo.TYPE_BLE_HEADSET||d.type==AudioDeviceInfo.TYPE_BLE_SPEAKER)
    private fun current()=runCatching{manager.communicationDevice?.let(::read)}.getOrNull()
    private fun refresh(){
        infos=runCatching{manager.availableCommunicationDevices}.getOrDefault(emptyList())
        devices=AudioRoutes.tidy(infos.map(::read))
        val now=current()?:wanted
        val list=devices.map{it.id to it.label(devices)}
        val name=now?.label(devices)?:"System";val type=now?.kind?:RouteKind.OTHER
        if(list!=routes||name!=route||type!=kind){routes=list;route=name;kind=type;changed()}
    }
    private fun use(d:RouteDevice){
        val old=wanted
        if(old!=null&&!(old.kind==d.kind&&old.name==d.name))previous=old
        wanted=d;tries=0;ask(d)
    }
    private fun ask(d:RouteDevice){
        askedAt=SystemClock.elapsedRealtime()
        if(!SystemCalls.route(systemId,d.kind,d.name))direct(d)
        refresh();check(1200)
    }
    private fun direct(d:RouteDevice){infos.firstOrNull{it.id==d.id}?.let{runCatching{manager.setCommunicationDevice(it)}}}
    private fun check(delay:Long){main.removeCallbacks(review);main.postDelayed(review,delay)}
    private fun devicesChanged(){
        val before=devices;refresh()
        val w=wanted
        AudioRoutes.arrived(before,devices)?.let{use(it);return}
        if(w!=null&&AudioRoutes.find(devices,w)==null){
            // The headphones went away: back to what was used before them.
            val next=AudioRoutes.fallback(devices,previous);previous=null;wanted=null
            next?.let(::use)
        }
    }
    private fun review(){
        if(!running)return
        refresh()
        val w=wanted?:return
        val here=AudioRoutes.find(devices,w)?:run{devicesChanged();return}
        val now=current()?:return
        if(now.kind==w.kind&&(!w.kind.headset||now.name==w.name))return
        // Telecom picks its own output when it takes over a new call; correct that, but only while the call settles.
        if(SystemClock.elapsedRealtime()-askedAt<6_000&&tries<3){
            tries++
            if(tries>1||!SystemCalls.route(systemId,here.kind,here.name))direct(here)
            check(1500)
        }else{previous=w;wanted=now;direct(now);refresh()}
    }
}