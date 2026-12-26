package com.caratiempo.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

/** Reads the phone's temperature from Android's public interfaces only. */
internal class HeatReader(private val context:Context){
    private val power=context.getSystemService(PowerManager::class.java)
    private var headroom:Float?=null
    private var askedAt=Long.MIN_VALUE/2
    fun read(encoderBusy:Boolean):HeatSample{
        val now=SystemClock.elapsedRealtime()
        // Android answers this forecast only now and then, and asking costs energy.
        if(now-askedAt>=10_000){askedAt=now;headroom=runCatching{power.getThermalHeadroom(10)}.getOrNull()?.takeIf{it.isFinite()}}
        val battery=runCatching{context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0)?.takeIf{it>0}?.div(10f)}.getOrNull()
        return HeatSample(runCatching{power.currentThermalStatus}.getOrDefault(0),headroom,battery,encoderBusy)
    }
}

/**
 * The microphone, the camera and the sound of one call. A private call that becomes a group hands this object over
 * as it is, so nothing is opened, closed or interrupted when people are added.
 */
internal class CallMedia(private val context:Context){
    companion object{
        /** The screens need the drawing context of the call that is going on. */
        @Volatile var current:CallMedia?=null
        private const val STREAM="room"
        // Sound and picture must share a stream id, or WebRTC does not keep them in step.
        val streams=listOf(STREAM)
    }
    private val main=Handler(Looper.getMainLooper())
    val egl:EglBase=EglBase.create()
    val factory:PeerConnectionFactory
    val audioTrack:AudioTrack
    private val adm:JavaAudioDeviceModule
    private val audioSource:AudioSource
    private val systemEcho=Preferences.systemEcho(context)
    val echoLabel=if(systemEcho)"Device AEC requested" else "WebRTC AEC"
    /** Called on the main thread when the sound route, the camera or its quality changed. */
    var onChange:()->Unit={}
    val audio=CallAudio(context){onChange()}
    var videoTrack:VideoTrack?=null;private set
    var front=true;private set
    var switching=false;private set
    /** A problem to mention once; the call goes on. */
    var notice="";private set
    private var capturer:CameraVideoCapturer?=null
    private var helper:SurfaceTextureHelper?=null
    private var videoSource:VideoSource?=null
    private val heat=HeatReader(context)
    private val governor=HeatGovernor(Preferences.adaptiveHeat(context),Preferences.heatSensitivity(context))
    val load=EncoderLoad()
    /** The best rung this kind of call may use, on top of the person's own choice. */
    var floor=0
    private var rung=0
    var cooling=false;private set
    val step get()=VIDEO_LADDER[rung]
    private var released=false

    init{
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        // Exactly one echo canceller works at a time: WebRTC turns the phone's own one off unless it is chosen in
        // Settings, and then turns its own off instead.
        adm=JavaAudioDeviceModule.builder(context).setUseHardwareAcousticEchoCanceler(systemEcho).setUseHardwareNoiseSuppressor(true)
            .setAudioRecordErrorCallback(object:JavaAudioDeviceModule.AudioRecordErrorCallback{
                override fun onWebRtcAudioRecordInitError(message:String?)=microphone(message)
                override fun onWebRtcAudioRecordStartError(code:JavaAudioDeviceModule.AudioRecordStartErrorCode?,message:String?)=microphone(message)
                override fun onWebRtcAudioRecordError(message:String?)=microphone(message)
            }).createAudioDeviceModule()
        factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext,true,true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        audioSource=factory.createAudioSource(MediaConstraints().apply{optional.add(MediaConstraints.KeyValuePair("googEchoCancellation","true"))})
        audioTrack=factory.createAudioTrack("voice",audioSource)
        audioTrack.setEnabled(true)
        current=this
    }
    private fun microphone(message:String?){Log.w("CaraAudio","Microphone: $message");main.post{if(!released)tell("Microphone problem. Check that no other app is using it.")}}
    private fun tell(text:String){notice=text;onChange();main.postDelayed({if(notice==text){notice="";onChange()}},5_000)}

    val muted get()=!audioTrack.enabled()
    fun mute(){audioTrack.setEnabled(!audioTrack.enabled());onChange()}

    // --- Camera
    private fun best()=maxOf(floor,Preferences.quality(context,Preferences.wifi(context)).rung)
    /** What the camera itself records. Smaller sizes are cut down from that on the way to the encoder. */
    private fun capture(rung:Int)=when{rung==0->Triple(1920,1080,60);rung==1->Triple(1920,1080,30);else->Triple(1280,720,30)}
    private fun shape(){videoSource?.adaptOutputFormat(step.width,step.height,step.fps)}
    /** Asked every few seconds while the camera is on. Returns true when senders need new limits. */
    fun adapt(encoderBusy:Boolean):Boolean{
        if(videoTrack==null)return false
        val best=best();val next=maxOf(best,governor.take(heat.read(encoderBusy),SystemClock.elapsedRealtime()))
        val cool=governor.cooling(best)&&next>best
        if(next==rung){if(cool!=cooling){cooling=cool;onChange()};return false}
        val before=capture(rung);rung=next;cooling=cool
        shape()
        // Restarting the camera costs a moment of picture, so it only happens when it saves real work.
        val now=capture(rung);if(now!=before)runCatching{capturer?.changeCaptureFormat(now.first,now.second,now.third)}
        onChange();return true
    }
    fun openCamera():Boolean{
        if(videoTrack!=null)return true
        return try{
            val cameras=Camera2Enumerator(context)
            val device=cameras.deviceNames.firstOrNull{cameras.isFrontFacing(it)}?:cameras.deviceNames.firstOrNull()?:error("No camera")
            val events=object:CameraVideoCapturer.CameraEventsHandler{
                override fun onCameraError(message:String?)=gone();override fun onCameraDisconnected()=gone();override fun onCameraFreezed(message:String?){}
                override fun onCameraOpening(name:String?){};override fun onFirstFrameAvailable(){};override fun onCameraClosed(){}
            }
            val best=best();rung=maxOf(best,governor.take(heat.read(false),SystemClock.elapsedRealtime()));cooling=governor.cooling(best)
            val made=cameras.createCapturer(device,events)?:error("No camera");capturer=made
            helper=SurfaceTextureHelper.create("CaraTiempoCamera",egl.eglBaseContext)
            val source=factory.createVideoSource(false);videoSource=source
            made.initialize(helper,context,source.capturerObserver)
            capture(rung).let{made.startCapture(it.first,it.second,it.third)}
            shape();front=cameras.isFrontFacing(device);switching=false;load.reset()
            videoTrack=factory.createVideoTrack("camera",source)
            true
        }catch(e:Exception){closeCamera{};tell("Camera unavailable. Your voice still works.");false}
    }
    /** Android or another app took the camera away. */
    var onCameraLost:()->Unit={}
    private fun gone(){main.post{if(!released&&videoTrack!=null){onCameraLost();tell("The camera stopped. Your voice still works.")}}}
    /** [detach] takes the track out of every connection before it is destroyed. */
    fun closeCamera(detach:()->Unit){
        val track=videoTrack;videoTrack=null;detach();cooling=false;switching=false;onChange()
        runCatching{capturer?.stopCapture()};runCatching{capturer?.dispose()};capturer=null
        track?.dispose();videoSource?.dispose();videoSource=null;helper?.dispose();helper=null
    }
    fun flip(){
        val camera=capturer?:return
        if(switching)return
        switching=true;onChange()
        fun done(isFront:Boolean?){main.post{if(!released&&capturer===camera){switching=false;if(isFront!=null){front=isFront;onChange()}else tell("Could not switch camera.")}}}
        runCatching{camera.switchCamera(object:CameraVideoCapturer.CameraSwitchHandler{
            override fun onCameraSwitchDone(isFrontCamera:Boolean)=done(isFrontCamera)
            override fun onCameraSwitchError(error:String?)=done(null)
        })}.onFailure{done(null)}
    }
    /** Close every connection first. */
    fun release(){
        if(released)return
        onChange={};closeCamera{};released=true;main.removeCallbacksAndMessages(null)
        audioTrack.dispose();audioSource.dispose();factory.dispose();adm.release();audio.stop()
        if(current===this)current=null
        // The screens may still be letting go of their pictures.
        Handler(Looper.getMainLooper()).postDelayed({runCatching{egl.release()}},1000)
    }
}