package com.caratiempo.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.net.ConnectivityManager
import android.net.Network
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.TimeUnit

class CallEngine(private val context:Context, private val ended:()->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val client=OkHttpClient.Builder().pingInterval(15,TimeUnit.SECONDS).build()
    val egl=EglBase.create()
    private val audio=context.getSystemService(AudioManager::class.java)
    private val adm:JavaAudioDeviceModule
    private val factory:PeerConnectionFactory
    private val audioSource:AudioSource
    private val audioTrack:AudioTrack
    private var oldMode=audio.mode
    private var socket:WebSocket?=null
    private var pc:PeerConnection?=null
    private var pair:String?=null
    private var servers=emptyList<PeerConnection.IceServer>()
    private var remoteSet=false
    private val queued=mutableListOf<IceCandidate>()
    private var videoSender:RtpSender?=null
    private var audioSender:RtpSender?=null
    // Both RTP senders must share an MSID for WebRTC lip-sync grouping.
    private val mediaStreamIds=listOf("room")
    private var capturer:CameraVideoCapturer?=null
    private var helper:SurfaceTextureHelper?=null
    private var videoSource:VideoSource?=null
    private var videoTrack:VideoTrack?=null
    private var stopped=false
    private var password=""
    private var room=""
    private var contactName="Private Room"
    private val power=context.getSystemService(PowerManager::class.java)
    private val connectivity=context.getSystemService(ConnectivityManager::class.java)
    private val heat=ThermalQualityPolicy()
    private var observedNetwork:Network?=connectivity.activeNetwork
    private var offlineSince=0L
    private var quality=Preferences.quality(context,Preferences.wifi(context))
    private var peerSyncSafe=false
    private val syncTracker=AvSyncTracker()
    private val audioBuffer=AudioBufferTracker()
    private val systemEcho=Preferences.systemEcho(context)
    private val echoLabel=if(systemEcho)"Device AEC requested" else "WebRTC AEC"
    private fun cameraFps()=if(peerSyncSafe)minOf(quality.fps,30) else quality.fps
    private fun cameraRate()=if(peerSyncSafe)minOf(quality.videoRate,8_000_000) else quality.videoRate
    private fun cameraLabel()=(if(peerSyncSafe&&quality.fps>30) "1080p · 30 FPS · iPhone compatibility" else quality.label)+(if(heat.limited) " · thermal protection" else "")
    private var reconnects=0
    private var requestInvite=true
    private var lastPong=0L
    private val signalingGate=SignalingGate()
    private var epoch=0
    private var wantCamera=false
    private var restartCount=0
    private val tick=object:Runnable {
        override fun run(){
            if(stopped)return
            if(lastPong>0&&System.currentTimeMillis()-lastPong>55_000){socket?.cancel();lastPong=0}
            send("ping")
            val activeNetwork=connectivity.activeNetwork
            if(activeNetwork!=null&&activeNetwork!=observedNetwork){
                observedNetwork=activeNetwork
                // Keep a healthy media path; restart only if ICE has stopped working.
                if(!Calls.state.value.connected&&pair!=null)restart()
            }
            val preferred=Preferences.quality(context,Preferences.wifi(context))
            val current=Quality.entries[heat.select(preferred.ordinal,power.currentThermalStatus,android.os.SystemClock.elapsedRealtime())]
            if(current!=quality){
                quality=current
                Calls.update{it.copy(quality=cameraLabel())}
                runCatching{capturer?.changeCaptureFormat(quality.width,quality.height,cameraFps())}
                cap()
            }
            refreshRoutes()
            val statsEpoch=epoch
            pc?.getStats { report ->
                val all=report.statsMap.values
                val selected=all.firstOrNull{it.type=="transport"}?.members?.get("selectedCandidatePairId") as? String
                val chosen=selected?.let{report.statsMap[it]} ?: all.firstOrNull{it.type=="candidate-pair"&&it.members["nominated"]==true&&it.members["state"]=="succeeded"}
                val rtt=(chosen?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
                val local=(chosen?.members?.get("localCandidateId") as? String)?.let{report.statsMap[it]}
                val remote=(chosen?.members?.get("remoteCandidateId") as? String)?.let{report.statsMap[it]}
                val path=if(local?.members?.get("candidateType")=="relay"||remote?.members?.get("candidateType")=="relay")"Relay" else "Direct"
                val video=all.firstOrNull{it.type=="outbound-rtp"&&(it.members["kind"]=="video"||it.members["mediaType"]=="video")}
                val fps=video?.members?.get("framesPerSecond")
                val w=video?.members?.get("frameWidth");val h=video?.members?.get("frameHeight")
                val audioIn=all.firstOrNull{it.type=="inbound-rtp"&&(it.members["kind"]=="audio"||it.members["mediaType"]=="audio")}
                val videoIn=all.firstOrNull{it.type=="inbound-rtp"&&(it.members["kind"]=="video"||it.members["mediaType"]=="video")}
                main.post{if(!stopped&&epoch==statsEpoch){
                    val sync=if(Calls.state.value.remoteCamera)syncTracker.sample(audioIn?.id,videoIn?.id,audioIn?.members,videoIn?.members) else {syncTracker.reset();null}
                    val buffer=audioBuffer.sample(audioIn?.id,audioIn?.members)
                    Calls.update{it.copy(audioDiagnostics=echoLabel+(buffer?.let{" · RX buffer $it ms"}?:""),metrics=if(rtt==null) "" else "$path · RTT ${(rtt*1000).toInt()} ms"+if(fps!=null&&w!=null&&h!=null)" · ${w}×${h} · $fps FPS" else "",avSync=if(it.remoteCamera)avSyncLabel(sync) else "")}}}
            }
            main.postDelayed(this,2000)
        }
    }
    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        // Some device AEC implementations leave audible speaker feedback. With hardware AEC
        // disabled WebRTC's voice engine performs echo cancellation in software.
        adm=JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(systemEcho)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext,true,true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        val constraints=MediaConstraints().apply{
            optional.add(MediaConstraints.KeyValuePair("googEchoCancellation","true"))
        }
        audioSource=factory.createAudioSource(constraints)
        audioTrack=factory.createAudioTrack("voice",audioSource)
        audioTrack.setEnabled(true)
    }
    fun start(pass:String,video:Boolean,roomId:String="",name:String="Private Room"){
        password=pass;room=roomId;contactName=name;requestInvite=room.isEmpty();wantCamera=video
        audio.mode=AudioManager.MODE_IN_COMMUNICATION
        val headset=available().firstOrNull{it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)}
        if(headset!=null)route(headset.id) else available().firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}?.let{route(it.id)}
        Calls.update{it.copy(active=true,status="Opening private room…",quality=cameraLabel(),contact=Contact(room.ifEmpty{"private"},contactName))}
        if(video)toggleCamera()
        connect()
        main.post(tick)
    }
    private fun available()=runCatching{audio.availableCommunicationDevices}.getOrDefault(emptyList())
    private fun name(d:AudioDeviceInfo)=when(d.type){
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER->"Speaker";AudioDeviceInfo.TYPE_BUILTIN_EARPIECE->"Earpiece"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET->"Bluetooth"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_USB_HEADSET->"Headphones"
        else->d.productName.toString()
    }
    private fun refreshRoutes(){
        val routes=available().map{it.id to name(it)}
        val current=runCatching{audio.communicationDevice?.let{ name(it) }}.getOrNull() ?: "System"
        Calls.update{it.copy(routes=routes,route=current)}
    }
    fun route(id:Int){
        val d=available().firstOrNull{it.id==id}?:return
        val ok=runCatching{audio.setCommunicationDevice(d)}.getOrDefault(false)
        refreshRoutes()
        if(!ok)Calls.update{it.copy(status="Audio route unavailable")}
    }
    fun mute(){val v=!Calls.state.value.muted;audioTrack.setEnabled(!v);Calls.update{it.copy(muted=v)}}
    fun invite(){if(Calls.state.value.canInvite)send("invite")}
    private fun connect(){
        if(stopped)return
        // A Wi-Fi/mobile switch can briefly leave no default network.
        if(connectivity.activeNetwork==null){
            val now=android.os.SystemClock.elapsedRealtime()
            if(offlineSince==0L)offlineSince=now
            if(now-offlineSince>=60_000){fail("Connection lost. Please call again.");return}
            main.postDelayed({connect()},1500);return
        }
        offlineSince=0
        signalingGate.reset()
        socket=client.newWebSocket(Request.Builder().url(BASE.replace("https://","wss://")+"/socket"+if(room.isNotEmpty())"/"+room else "").build(),object:WebSocketListener(){
            override fun onOpen(ws:WebSocket,response:Response){main.post{if(socket===ws&&!stopped){
                lastPong=System.currentTimeMillis();send("join",(if(room.isEmpty())"password" else "accountToken") to password,"deviceId" to Preferences.device(context),"mode" to "auto")
            }}}
            override fun onMessage(ws:WebSocket,text:String){main.post{if(socket===ws&&!stopped)runCatching{handle(JSONObject(text))}.onFailure{fail("Signaling error")}}}
            override fun onFailure(ws:WebSocket,t:Throwable,response:Response?){main.post{lost(ws)}}
            override fun onClosed(ws:WebSocket,code:Int,reason:String){main.post{lost(ws)}}
        })
    }
    private fun lost(ws:WebSocket){
        if(stopped||socket!==ws)return
        socket=null;signalingGate.reset();closePeer();lastPong=0
        if(connectivity.activeNetwork!=null&&reconnects++>=8){fail("Connection lost. Please call again.");return}
        requestInvite=room.isEmpty()
        Calls.update{it.copy(status="Reconnecting…",connected=false,invite=null,canInvite=false)}
        main.postDelayed({connect()},(1500L*reconnects.coerceAtLeast(1)).coerceAtMost(5000))
    }
    private fun send(type:String,vararg fields:Pair<String,Any?>){
        val activeSocket=socket?:return
        if(!signalingGate.allowSend(type))return
        val j=JSONObject().put("type",type)
        fields.forEach{j.put(it.first,it.second)}
        activeSocket.send(j.toString())
    }
    private fun handle(m:JSONObject){
        when(m.getString("type")){
            "pong"->lastPong=System.currentTimeMillis()
            "joined"->{
                if(!signalingGate.acceptJoined())return
                lastPong=System.currentTimeMillis()
                reconnects=0;restartCount=0
                val a=m.getJSONArray("iceServers")
                servers=(0 until a.length()).flatMap{i->
                    val o=a.getJSONObject(i);val urls=o.opt("urls")
                    val list=if(urls is JSONArray)(0 until urls.length()).map{urls.getString(it)}else listOf(urls.toString())
                    list.map{u->PeerConnection.IceServer.builder(u).setUsername(o.optString("username")).setPassword(o.optString("credential")).createIceServer()}
                }
                Calls.update{it.copy(status=if(room.isEmpty())"Waiting for guest" else "Waiting for "+contactName,canInvite=room.isEmpty())}
                if(requestInvite){requestInvite=false;send("invite")}
            }
            "invited"->{val link=BASE+"/#invite="+m.getString("token");Calls.update{it.copy(invite=link,shareId=it.shareId+1,status=if(room.isEmpty())"Waiting for guest" else "Waiting for "+contactName)}}
            "inviteError"->Calls.update{it.copy(status="Room already occupied; leave before making a new invitation.")}
            "error"->fail(when(m.optString("code")){"password"->"Incorrect room password";"full"->"Room is full. Close other sessions."; "replaced"->"Session replaced";"ended"->endedText(m.optString("reason"));"account"->"Call unavailable or sign-in expired";"deviceBusy"->"Answered on another device";else->"Room unavailable: "+m.optString("code")})
            "ready"->makePeer(m)
            "left"->if(m.optString("pair")==pair){closePeer();Calls.update{it.copy(status=if(room.isEmpty())"Waiting for guest" else "Waiting for "+contactName,connected=false,started=0,canInvite=room.isEmpty())}}
            "offer","answer"->{
                if(m.optString("pair")!=pair)return
                val p=pc?:return;val desc=m.getJSONObject("sdp")
                val offer=m.getString("type")=="offer";val current=epoch
                p.setRemoteDescription(object:SdpAdapter(){
                    override fun onSetSuccess(){main.post{
                        if(stopped||epoch!=current)return@post
                        remoteSet=true;queued.forEach{p.addIceCandidate(it)};queued.clear()
                        if(offer){videoSender=p.transceivers.firstOrNull{it.receiver.track()?.kind()=="video"}?.let{tr->tr.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);tr.sender};videoSender?.setStreams(mediaStreamIds);videoSender?.setTrack(videoTrack,false);createSdp(false)}
                        cap()
                    }}
                    override fun onSetFailure(error:String){main.post{if(epoch==current)fail("Media negotiation failed")}}
                },SessionDescription(if(offer)SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER,desc.getString("sdp")))
            }
            "ice"->{if(m.optString("pair")==pair){val c=m.getJSONObject("candidate");val ice=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.getString("candidate"));if(remoteSet)pc?.addIceCandidate(ice)else queued.add(ice)}}
            "media"->if(m.optString("pair")==pair){
                val camera=m.optBoolean("camera")
                if(Calls.state.value.remoteCamera!=camera)syncTracker.reset()
                if(m.optBoolean("syncSafe")&&!peerSyncSafe){
                    peerSyncSafe=true
                    runCatching{capturer?.changeCaptureFormat(quality.width,quality.height,cameraFps())}
                    cap()
                }
                Calls.update{it.copy(remoteCamera=camera,quality=cameraLabel())}
            }
        }
    }
    private fun makePeer(m:JSONObject){
        closePeer();pair=m.getString("pair");val current=epoch
        val selected=if(m.optBoolean("direct"))servers.filter{it.urls.any{u->u.startsWith("stun:")}}else servers
        val config=PeerConnection.RTCConfiguration(selected).apply{sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN}
        val offer=m.optBoolean("offer")
        val p=factory.createPeerConnection(config,object:PeerConnection.Observer{
            override fun onSignalingChange(s:PeerConnection.SignalingState){}
            override fun onIceConnectionChange(s:PeerConnection.IceConnectionState){main.post{
                if(stopped||epoch!=current)return@post
                when(s){
                    PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED->{
                        restartCount=0;Calls.update{it.copy(connected=true,status="Connected",started=if(it.started==0L)System.currentTimeMillis() else it.started)}
                        send("media","pair" to pair,"camera" to (videoTrack!=null));cap()
                    }
                    PeerConnection.IceConnectionState.FAILED->restart()
                    PeerConnection.IceConnectionState.DISCONNECTED->{Calls.update{it.copy(connected=false,status="Reconnecting…")};main.postDelayed({if(epoch==current&&!Calls.state.value.connected)restart()},4000)}
                    else->{}
                }
            }}
            override fun onIceConnectionReceivingChange(v:Boolean){}
            override fun onIceGatheringChange(s:PeerConnection.IceGatheringState){}
            override fun onIceCandidate(c:IceCandidate){main.post{if(epoch==current&&!stopped)send("ice","pair" to pair,"candidate" to JSONObject().put("candidate",c.sdp).put("sdpMid",c.sdpMid).put("sdpMLineIndex",c.sdpMLineIndex))}}
            override fun onIceCandidatesRemoved(c:Array<IceCandidate>){}
            override fun onAddStream(s:MediaStream){}
            override fun onRemoveStream(s:MediaStream){}
            override fun onDataChannel(d:DataChannel){}
            override fun onRenegotiationNeeded(){}
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>){val t=receiver.track();if(t is VideoTrack)main.post{if(epoch==current)Calls.update{it.copy(remote=t)}}}
            override fun onTrack(transceiver:RtpTransceiver){val t=transceiver.receiver.track();if(t is VideoTrack)main.post{if(epoch==current)Calls.update{it.copy(remote=t)}}}
        })?:run{fail("Could not initialize WebRTC");return}
        pc=p
        audioSender=p.addTrack(audioTrack,mediaStreamIds)
        if(offer){
            videoSender=p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)).sender
            videoSender?.setStreams(mediaStreamIds)
            videoSender?.setTrack(videoTrack,false)
            createSdp(true)
        }
        Calls.update{it.copy(status="Connecting…",canInvite=false)}
        main.postDelayed({if(epoch==current&&!Calls.state.value.connected&&!stopped)restart()},18000)
    }
    private fun restart(){if(stopped||pair==null)return;if(restartCount++>=3){socket?.cancel();return};send("restart","pair" to pair)}
    private fun createSdp(offer:Boolean){
        val p=pc?:return;val current=epoch
        val observer=object:SdpAdapter(){
            override fun onCreateSuccess(desc:SessionDescription){main.post{
                if(epoch!=current||stopped)return@post
                val edited=SessionDescription(desc.type,preferH264(opus(desc.description,quality.audioRate)))
                p.setLocalDescription(object:SdpAdapter(){
                    override fun onSetSuccess(){main.post{if(epoch==current&&!stopped){val actual=p.localDescription?:edited;send(if(offer)"offer" else "answer","pair" to pair,"sdp" to JSONObject().put("type",if(offer)"offer" else "answer").put("sdp",actual.description));cap()}}}
                    override fun onSetFailure(error:String){main.post{if(epoch==current)fail("Local media negotiation failed")}}
                },edited)
            }}
            override fun onCreateFailure(error:String){main.post{if(epoch==current)fail("Could not negotiate call")}}
        }
        if(offer)p.createOffer(observer,MediaConstraints())else p.createAnswer(observer,MediaConstraints())
    }
    // Favor H.264 where the platform exposes it, retaining every negotiated fallback.
    private fun preferH264(sdp:String):String {
        val lines=sdp.split("\r\n").toMutableList()
        val start=lines.indexOfFirst{it.startsWith("m=video ")}
        if(start<0)return sdp
        val end=(start+1 until lines.size).firstOrNull{lines[it].startsWith("m=")}?:lines.size
        val payloads=lines[start].split(" ")
        if(payloads.size<5)return sdp
        val h264=lines.subList(start+1,end).mapNotNull{Regex("^a=rtpmap:(\\d+) H264/90000",RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)}
        if(h264.isEmpty())return sdp
        val ids=payloads.drop(3);lines[start]=(payloads.take(3)+ids.filter{it in h264}+ids.filter{it !in h264}).joinToString(" ")
        return lines.joinToString("\r\n")
    }
    private fun opus(sdp:String,rate:Int):String {
        val pt=Regex("(?im)^a=rtpmap:(\\d+) opus/48000/2").find(sdp)?.groupValues?.get(1)?:return sdp
        val line=Regex("(?m)^a=fmtp:$pt ([^\\r\\n]*)")
        return line.replace(sdp){m->val params=m.groupValues[1].split(";").map{it.trim()}.filter{it.isNotEmpty()}.associateBy{it.substringBefore("=")}.toMutableMap()
            params["maxaveragebitrate"]="maxaveragebitrate=$rate";params["maxplaybackrate"]="maxplaybackrate=48000";params["usedtx"]="usedtx=0";"a=fmtp:$pt "+params.values.joinToString(";")}
    }
    private fun cap(){
        runCatching{audioSender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=quality.audioRate};s.setParameters(p)}}
        runCatching{videoSender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=cameraRate();it.maxFramerate=cameraFps()};s.setParameters(p)}}
    }
    fun toggleCamera(){
        if(videoTrack!=null){stopCamera();send("media","pair" to pair,"camera" to false);return}
        try{
            val cameras=Camera2Enumerator(context)
            val device=cameras.deviceNames.firstOrNull{cameras.isFrontFacing(it)}?:cameras.deviceNames.firstOrNull()?:error("No camera")
            capturer=cameras.createCapturer(device,null)?:error("No camera")
            helper=SurfaceTextureHelper.create("CaraTiempoCamera",egl.eglBaseContext)
            videoSource=factory.createVideoSource(false)
            capturer!!.initialize(helper,context,videoSource!!.capturerObserver)
            capturer!!.startCapture(quality.width,quality.height,cameraFps())
            videoTrack=factory.createVideoTrack("camera",videoSource!!)
            videoSender?.setTrack(videoTrack,false);cap()
            Calls.update{it.copy(camera=true,local=videoTrack,cameraFront=cameras.isFrontFacing(device),switchingCamera=false)}
            send("media","pair" to pair,"camera" to true)
        }catch(e:Exception){stopCamera();Calls.update{it.copy(status="Camera unavailable; voice remains active")}}
    }
    fun flip(){
        val current=capturer?:return
        if(Calls.state.value.switchingCamera)return
        Calls.update{it.copy(switchingCamera=true)}
        val callback=object:CameraVideoCapturer.CameraSwitchHandler{
            override fun onCameraSwitchDone(isFrontCamera:Boolean){
                main.post{if(!stopped&&capturer===current)Calls.update{it.copy(cameraFront=isFrontCamera,switchingCamera=false)}}
            }
            override fun onCameraSwitchError(errorDescription:String){
                main.post{if(!stopped&&capturer===current)Calls.update{it.copy(switchingCamera=false,status="Could not switch camera")}}
            }
        }
        runCatching{current.switchCamera(callback)}.onFailure{
            Calls.update{it.copy(switchingCamera=false,status="Could not switch camera")}
        }
    }
    private fun stopCamera(){
        videoSender?.setTrack(null,false)
        Calls.update{it.copy(camera=false,local=null,switchingCamera=false)}
        runCatching{capturer?.stopCapture()};runCatching{capturer?.dispose()};capturer=null
        // Renderer bindings are detached by the UI when the state clears.
        videoTrack?.dispose();videoTrack=null;videoSource?.dispose();videoSource=null;helper?.dispose();helper=null
    }
    private fun closePeer(){
        epoch++;syncTracker.reset();audioBuffer.reset();Calls.update{it.copy(remote=null,remoteCamera=false,connected=false,metrics="",avSync="",audioDiagnostics=echoLabel)}
        pc?.close();pc?.dispose();pc=null;pair=null;videoSender=null;audioSender=null;remoteSet=false;queued.clear()
    }
    private fun fail(message:String){stop(message);ended()}
    fun stop(message:String="Call ended"){
        if(stopped)return;stopped=true;main.removeCallbacksAndMessages(null)
        send("leave");socket?.close(1000,"left");socket=null;signalingGate.reset()
        stopCamera();closePeer();audioTrack.dispose();audioSource.dispose();factory.dispose();adm.release()
        runCatching{audio.clearCommunicationDevice();audio.mode=oldMode}
        password="";client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
        Calls.state.value=CallState(status=message)
        // EGL context is released after the Activity has dropped its renderer views.
        Handler(Looper.getMainLooper()).postDelayed({runCatching{egl.release()}},1000)
    }
}
open class SdpAdapter:SdpObserver{
    override fun onCreateSuccess(s:SessionDescription){}
    override fun onSetSuccess(){}
    override fun onCreateFailure(s:String){}
    override fun onSetFailure(s:String){}
}
