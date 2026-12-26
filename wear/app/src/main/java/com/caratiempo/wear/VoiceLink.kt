package com.caratiempo.wear

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

private const val RATE=32_000
internal fun opusVoice(sdp:String,rate:Int=RATE):String{
    val pt=Regex("(?im)^a=rtpmap:(\\d+) opus/48000/2").find(sdp)?.groupValues?.get(1)?:return sdp
    val line=Regex("(?m)^a=fmtp:$pt ([^\\r\\n]*)")
    return line.replace(sdp){m->val params=m.groupValues[1].split(";").map{it.trim()}.filter{it.isNotEmpty()}.associateBy{it.substringBefore("=")}.toMutableMap()
        params["maxaveragebitrate"]="maxaveragebitrate=$rate";params["maxplaybackrate"]="maxplaybackrate=48000";params["usedtx"]="usedtx=1";params["useinbandfec"]="useinbandfec=1";"a=fmtp:$pt "+params.values.joinToString(";")}
}
internal fun iceServers(list:JSONArray?):List<PeerConnection.IceServer> =list.objects().flatMap{o->
    val urls=o.opt("urls")
    val all=if(urls is JSONArray)(0 until urls.length()).map{urls.getString(it)} else listOf(urls?.toString().orEmpty())
    all.map{PeerConnection.IceServer.builder(it).setUsername(o.optString("username")).setPassword(o.optString("credential")).createIceServer()}
}

/** The microphone and the voice engine. Made once per call; nothing that happens to the network touches it. */
internal class VoiceMedia(context:Context){
    private companion object{
        var ready=false
        @Synchronized fun initialize(context:Context){
            if(!ready){PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions());ready=true}
        }
    }
    private var adm:JavaAudioDeviceModule?=null
    lateinit var factory:PeerConnectionFactory;private set
    private var source:AudioSource?=null
    lateinit var track:AudioTrack;private set
    init{
        try{
            CallDiagnostics.stage(context,"Loading WebRTC native library")
            initialize(context)
            CallDiagnostics.stage(context,"Preparing microphone and speaker")
            // Wear hardware echo/noise effects can vary by firmware and route.
            // Let the WebRTC software audio processor handle these functions, and only it.
            adm=JavaAudioDeviceModule.builder(context).setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false).createAudioDeviceModule()
            CallDiagnostics.stage(context,"Creating WebRTC factory")
            // Compatible factories without EGL/GPU initialization: no video track is ever created here.
            factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm)
                .setVideoEncoderFactory(SoftwareVideoEncoderFactory()).setVideoDecoderFactory(SoftwareVideoDecoderFactory()).createPeerConnectionFactory()
            CallDiagnostics.stage(context,"Creating audio track")
            source=factory.createAudioSource(MediaConstraints())
            track=factory.createAudioTrack("voice",source).apply{setEnabled(true)}
        }catch(e:Throwable){release();throw e}
    }
    fun mute(on:Boolean){track.setEnabled(!on)}
    fun release(){
        if(::track.isInitialized)runCatching{track.dispose()}
        runCatching{source?.dispose()}
        if(::factory.isInitialized)runCatching{factory.dispose()}
        runCatching{adm?.release()}
    }
}

/** The direct voice connection to the other person. It outlives the signaling socket. The phone app has the same with video. */
internal class VoiceLink(media:VoiceMedia,servers:List<PeerConnection.IceServer>,private val owner:Owner){
    interface Owner{
        fun candidate(link:VoiceLink,candidate:JSONObject)
        fun description(link:VoiceLink,type:String,sdp:JSONObject)
        /** [VoiceLink.up] or [VoiceLink.failed] changed. */
        fun state(link:VoiceLink)
        /** One step of the negotiation went wrong; a new connection is needed. */
        fun stuck(link:VoiceLink)
    }
    private val main=Handler(Looper.getMainLooper())
    private var closed=false
    private var remoteSet=false
    private val queued=mutableListOf<IceCandidate>()
    private var sender:RtpSender?=null
    var up=false;private set
    var failed=false;private set
    /** Offer and answer are done, so this connection can be repaired and resumed. */
    var negotiated=false;private set
    private val pc:PeerConnection
    private inline fun post(crossinline block:()->Unit){main.post{if(!closed)block()}}
    init{
        val config=PeerConnection.RTCConfiguration(servers).apply{
            sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN
            // New networks are noticed and offered to the other side while the call goes on.
            continualGatheringPolicy=PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            // Catch up quickly after a gap instead of staying late for the rest of the call.
            audioJitterBufferFastAccelerate=true
            enableImplicitRollback=true
        }
        pc=media.factory.createPeerConnection(config,object:PeerConnection.Observer{
            override fun onSignalingChange(s:PeerConnection.SignalingState){}
            override fun onIceConnectionChange(s:PeerConnection.IceConnectionState)=post{
                val was=up to failed
                when(s){
                    PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED->{up=true;failed=false}
                    PeerConnection.IceConnectionState.FAILED->{up=false;failed=true}
                    PeerConnection.IceConnectionState.DISCONNECTED->up=false
                    else->{}
                }
                if(was!=(up to failed))owner.state(this@VoiceLink)
            }
            override fun onIceConnectionReceivingChange(v:Boolean){}
            override fun onIceGatheringChange(s:PeerConnection.IceGatheringState){}
            override fun onIceCandidate(c:IceCandidate)=post{owner.candidate(this@VoiceLink,JSONObject().put("candidate",c.sdp).put("sdpMid",c.sdpMid).put("sdpMLineIndex",c.sdpMLineIndex))}
            override fun onIceCandidatesRemoved(c:Array<IceCandidate>){}
            override fun onAddStream(s:MediaStream){}
            override fun onRemoveStream(s:MediaStream){}
            override fun onDataChannel(d:DataChannel){}
            override fun onRenegotiationNeeded(){}
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>){}
            override fun onTrack(transceiver:RtpTransceiver){}
        })?:error("Could not initialize WebRTC")
        sender=pc.addTrack(media.track,listOf("room"))
    }
    fun offer(restart:Boolean=false)=describe(true,restart)
    private fun describe(offer:Boolean,restart:Boolean=false){
        val observer=object:SdpAdapter(){
            override fun onCreateSuccess(s:SessionDescription)=post{
                val edited=SessionDescription(s.type,opusVoice(s.description))
                pc.setLocalDescription(object:SdpAdapter(){
                    override fun onSetSuccess()=post{
                        if(!offer)negotiated=true
                        val type=if(offer)"offer" else "answer"
                        owner.description(this@VoiceLink,type,JSONObject().put("type",type).put("sdp",(pc.localDescription?:edited).description));cap()
                    }
                    override fun onSetFailure(s:String)=post{owner.stuck(this@VoiceLink)}
                },edited)
            }
            override fun onCreateFailure(s:String)=post{owner.stuck(this@VoiceLink)}
        }
        val wishes=MediaConstraints().apply{if(restart)mandatory.add(MediaConstraints.KeyValuePair("IceRestart","true"))}
        if(offer)pc.createOffer(observer,wishes) else pc.createAnswer(observer,wishes)
    }
    private val offering get()=pc.signalingState()==PeerConnection.SignalingState.HAVE_LOCAL_OFFER
    fun accept(type:String,sdp:JSONObject){
        val offer=type=="offer"
        if(!offer&&!offering)return
        pc.setRemoteDescription(object:SdpAdapter(){
            override fun onSetSuccess()=post{
                remoteSet=true;queued.forEach{pc.addIceCandidate(it)};queued.clear()
                if(offer){
                    // Voice only: a picture that the other side offers is declined.
                    pc.transceivers.filter{it.receiver.track()?.kind()=="video"}.forEach{it.setDirection(RtpTransceiver.RtpTransceiverDirection.INACTIVE)}
                    describe(false)
                }else negotiated=true
            }
            override fun onSetFailure(s:String)=post{owner.stuck(this@VoiceLink)}
        },SessionDescription(if(offer)SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER,sdp.getString("sdp")))
    }
    fun candidate(c:JSONObject){
        val ice=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.getString("candidate"))
        if(remoteSet)pc.addIceCandidate(ice) else queued.add(ice)
    }
    private fun cap(){runCatching{sender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=RATE;it.networkPriority=Priority.HIGH};s.setParameters(p)}}}
    fun stats(use:(Map<String,RTCStats>)->Unit){if(!closed)pc.getStats{report->post{use(report.statsMap)}}}
    fun close(){if(closed)return;closed=true;up=false;main.removeCallbacksAndMessages(null);pc.close();pc.dispose()}
}
open class SdpAdapter:SdpObserver{
    override fun onCreateSuccess(s:SessionDescription){}
    override fun onSetSuccess(){}
    override fun onCreateFailure(s:String){}
    override fun onSetFailure(s:String){}
}
