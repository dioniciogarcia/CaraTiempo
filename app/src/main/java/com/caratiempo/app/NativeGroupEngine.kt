package com.caratiempo.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import okhttp3.*
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

internal data class GroupTile(val id:String,val name:String,val track:VideoTrack?=null,val camera:Boolean=false,val local:Boolean=false,val connected:Boolean=false)
internal data class NativeGroupState(val room:String="",val status:String="Connecting…",val video:Boolean=false,val muted:Boolean=false,val camera:Boolean=false,val front:Boolean=true,val tiles:List<GroupTile> = emptyList(),val speaker:String="",val routes:List<Pair<Int,String>> = emptyList(),val route:String="")
internal object NativeGroups {
    val state=MutableStateFlow(NativeGroupState())
    var engine:NativeGroupEngine?=null
    fun update(f:(NativeGroupState)->NativeGroupState){state.value=f(state.value)}
}

/** One local capture and audio device, one direct PeerConnection per other participant. */
internal class NativeGroupEngine(private val context:Context, private val token:String,private val room:String,private val video:Boolean,private val ended:()->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val client=OkHttpClient.Builder().pingInterval(15,TimeUnit.SECONDS).build()
    private val device=Preferences.device(context)
    private val audio=context.getSystemService(AudioManager::class.java)
    private val oldMode=audio.mode
    private val power=context.getSystemService(PowerManager::class.java)
    val egl=EglBase.create()
    private val adm:JavaAudioDeviceModule
    private val factory:PeerConnectionFactory
    private val audioSource:AudioSource
    private val audioTrack:AudioTrack
    private var videoSource:VideoSource?=null
    private var videoTrack:VideoTrack?=null
    private var camera:CameraVideoCapturer?=null
    private var helper:SurfaceTextureHelper?=null
    private var ws:WebSocket?=null
    private var stopped=false
    private var attempt=0
    private var self=""
    private var selfName="You"
    private var lastPong=0L
    private val peers=linkedMapOf<String,Peer>()
    private val levels=mutableMapOf<String,Double>()
    private var thermalLimited=false
    private class Peer(val id:String,var name:String){
        var pc:PeerConnection?=null
        var sender:RtpSender?=null
        var remote:VideoTrack?=null
        var camera=false
        var connected=false
        var remoteSet=false
        val queued=mutableListOf<IceCandidate>()
    }
    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        adm=JavaAudioDeviceModule.builder(context).setUseHardwareAcousticEchoCanceler(Preferences.systemEcho(context)).setUseHardwareNoiseSuppressor(true).createAudioDeviceModule()
        factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext,true,true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        audioSource=factory.createAudioSource(MediaConstraints().apply{optional.add(MediaConstraints.KeyValuePair("googEchoCancellation","true"))})
        audioTrack=factory.createAudioTrack("voice",audioSource)
    }
    fun start(){
        NativeGroups.state.value=NativeGroupState(room=room,video=video)
        audio.mode=AudioManager.MODE_IN_COMMUNICATION
        val devices=available()
        val route=devices.firstOrNull{it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)}
            ?:devices.firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
        route?.let{this.route(it.id)}
        if(video&&context.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)toggleCamera()
        connect()
        main.post(tick)
    }
    private fun available()=runCatching{audio.availableCommunicationDevices}.getOrDefault(emptyList())
    private fun routeLabel(d:AudioDeviceInfo)=when(d.type){
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER->"Speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE->"Earpiece"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET->"Bluetooth"
        else->d.productName.toString()
    }
    fun route(id:Int){available().firstOrNull{it.id==id}?.let{runCatching{audio.setCommunicationDevice(it)}};refreshRoutes()}
    private fun refreshRoutes(){NativeGroups.update{it.copy(routes=available().map{d->d.id to routeLabel(d)},route=runCatching{audio.communicationDevice?.let{d->routeLabel(d)}}.getOrNull()?:"System")}}
    private fun profile(o:JSONObject)=o.optString("displayName").ifBlank{o.optString("username","Participant")}
    private fun publish(){
        NativeGroups.update{state->state.copy(tiles=listOf(GroupTile(self.ifBlank{"local"},selfName,videoTrack,state.camera,true,true))+peers.values.map{GroupTile(it.id,it.name,it.remote,it.camera,false,it.connected)})}
    }
    private fun send(type:String,vararg fields:Pair<String,Any?>){
        val j=JSONObject().put("type",type);fields.forEach{j.put(it.first,it.second)}
        if(type in setOf("join","ping","connected","leave"))j.put("token",token).put("deviceId",device)
        ws?.send(j.toString())
    }
    private fun connect(){
        if(stopped)return
        ws=client.newWebSocket(Request.Builder().url(BASE.replace("https://","wss://")+"/group-socket/"+room).build(),object:WebSocketListener(){
            override fun onOpen(webSocket:WebSocket,response:Response){main.post{if(ws===webSocket&&!stopped){lastPong=System.currentTimeMillis();send("join")}}}
            override fun onMessage(webSocket:WebSocket,text:String){main.post{if(ws===webSocket&&!stopped)runCatching{receive(JSONObject(text))}.onFailure{lost(webSocket)}}}
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){main.post{lost(webSocket)}}
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String){main.post{lost(webSocket)}}
        })
    }
    private fun lost(socket:WebSocket){
        if(stopped||ws!==socket)return
        ws=null;socket.cancel();peers.keys.toList().forEach(::closePeer)
        if(++attempt>8){finish(false,"Connection lost");return}
        NativeGroups.update{it.copy(status="Reconnecting…")}
        main.postDelayed({connect()},(attempt*1000L).coerceAtMost(6000))
    }
    private fun receive(m:JSONObject){
        when(m.getString("type")){
            "error"->finish(false,when(m.optString("code")){"replaced","deviceBusy","transferred"->"Call moved to another device";else->"Group call unavailable"})
            "pong"->lastPong=System.currentTimeMillis()
            "joined"->{attempt=0;val p=m.getJSONObject("self");self=p.getString("id");selfName=profile(p)+" (you)";NativeGroups.update{it.copy(status="Waiting for participants…")};publish();m.optJSONArray("peers").objects().forEach{newPeer(it,true)}}
            "peer"->newPeer(m.getJSONObject("peer"),false)
            "left"->{closePeer(m.getString("id"));status()}
            "profile"->{val p=m.getJSONObject("peer");peers[p.optString("id")]?.name=profile(p);publish()}
            "media"->{peers[m.optString("from")]?.camera=m.optBoolean("camera");publish()}
            "ice"->{val p=peers[m.optString("from")]?:return;val c=m.getJSONObject("candidate");val ice=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.getString("candidate"));if(p.remoteSet)p.pc?.addIceCandidate(ice)else p.queued.add(ice)}
            "offer","answer"->{val p=peers[m.optString("from")]?:return;val d=m.getJSONObject("sdp");val offer=m.getString("type")=="offer"
                p.pc?.setRemoteDescription(object:SdpAdapter(){
                    override fun onSetSuccess(){main.post{if(current(p)){p.remoteSet=true;p.queued.forEach{p.pc?.addIceCandidate(it)};p.queued.clear();if(offer)describe(p,false)}}}
                    override fun onSetFailure(error:String){main.post{if(current(p))ws?.let(::lost)}}
                },SessionDescription(if(offer)SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER,d.getString("sdp")))
            }
        }
    }
    private fun current(p:Peer)=!stopped&&peers[p.id]===p
    private fun newPeer(j:JSONObject,offer:Boolean){
        val id=j.getString("id");if(id==self||peers.containsKey(id)||peers.size>=3)return
        val p=Peer(id,profile(j));peers[id]=p
        val config=PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())).apply{sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN}
        val pc=factory.createPeerConnection(config,object:PeerConnection.Observer{
            override fun onSignalingChange(s:PeerConnection.SignalingState){}
            override fun onIceConnectionChange(s:PeerConnection.IceConnectionState){main.post{if(current(p)){
                p.connected=s==PeerConnection.IceConnectionState.CONNECTED||s==PeerConnection.IceConnectionState.COMPLETED
                if(p.connected){send("connected");send("media","to" to p.id,"camera" to NativeGroups.state.value.camera)}
                if(s==PeerConnection.IceConnectionState.FAILED)ws?.let(::lost)
                if(s==PeerConnection.IceConnectionState.DISCONNECTED)main.postDelayed({if(current(p)&&!p.connected)ws?.let(::lost)},8000)
                publish();status()
            }}}
            override fun onIceConnectionReceivingChange(v:Boolean){}
            override fun onIceGatheringChange(s:PeerConnection.IceGatheringState){}
            override fun onIceCandidate(c:IceCandidate){main.post{if(current(p))send("ice","to" to p.id,"candidate" to JSONObject().put("candidate",c.sdp).put("sdpMid",c.sdpMid).put("sdpMLineIndex",c.sdpMLineIndex))}}
            override fun onIceCandidatesRemoved(c:Array<IceCandidate>){}
            override fun onAddStream(s:MediaStream){}
            override fun onRemoveStream(s:MediaStream){}
            override fun onDataChannel(d:DataChannel){}
            override fun onRenegotiationNeeded(){}
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>){val t=receiver.track();if(t is VideoTrack)main.post{if(current(p)){p.remote=t;publish()}}}
            override fun onTrack(transceiver:RtpTransceiver){val t=transceiver.receiver.track();if(t is VideoTrack)main.post{if(current(p)){p.remote=t;publish()}}}
        })?:run{peers.remove(id);return}
        p.pc=pc
        pc.addTrack(audioTrack,listOf("group"))
        // An answering client attaches its camera to the transceiver created by the remote offer.
        if(video&&offer){p.sender=pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)).sender;p.sender?.setStreams(listOf("group"));p.sender?.setTrack(videoTrack,false)}
        if(offer)describe(p,true)
        publish()
    }
    private fun describe(p:Peer,offer:Boolean){
        val pc=p.pc?:return
        if(!offer&&video){
            val tr=pc.transceivers.firstOrNull{it.receiver.track()?.kind()=="video"}
            tr?.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);p.sender=tr?.sender;p.sender?.setStreams(listOf("group"));p.sender?.setTrack(videoTrack,false)
        }
        val cb=object:SdpAdapter(){
            override fun onCreateSuccess(d:SessionDescription){main.post{if(current(p))pc.setLocalDescription(object:SdpAdapter(){
                override fun onSetSuccess(){main.post{if(current(p)){val actual=pc.localDescription?:d;val type=if(offer)"offer" else "answer";send(type,"to" to p.id,"sdp" to JSONObject().put("type",type).put("sdp",actual.description));cap(p)}}}
                override fun onSetFailure(error:String){main.post{if(current(p))ws?.let(::lost)}}
            },d)}}
            override fun onCreateFailure(error:String){main.post{if(current(p))ws?.let(::lost)}}
        }
        if(offer)pc.createOffer(cb,MediaConstraints())else pc.createAnswer(cb,MediaConstraints())
    }
    private fun cap(p:Peer){runCatching{p.sender?.let{s->val q=s.parameters;q.encodings.forEach{it.maxBitrateBps=if(thermalLimited)800_000 else 2_500_000;it.maxFramerate=if(thermalLimited)15 else 30};s.setParameters(q)}}}
    private fun status(){val n=peers.values.count{it.connected};NativeGroups.update{it.copy(status=if(n>0)"Connected · ${n+1} people" else "Waiting for participants…")}}
    private fun closePeer(id:String){val p=peers.remove(id)?:return;levels.remove(id);publish();p.pc?.close();p.pc?.dispose()}
    fun mute(){val muted=!NativeGroups.state.value.muted;audioTrack.setEnabled(!muted);NativeGroups.update{it.copy(muted=muted)}}
    fun toggleCamera(){
        if(videoTrack!=null){val on=!NativeGroups.state.value.camera;videoTrack?.setEnabled(on);if(on)runCatching{camera?.startCapture(if(thermalLimited)640 else 1280,if(thermalLimited)480 else 720,if(thermalLimited)15 else 30)}else runCatching{camera?.stopCapture()};NativeGroups.update{it.copy(camera=on)};publish();peers.values.forEach{send("media","to" to it.id,"camera" to on)};return}
        if(!video)return
        runCatching{
            val cams=Camera2Enumerator(context);val name=cams.deviceNames.firstOrNull{cams.isFrontFacing(it)}?:cams.deviceNames.first()
            camera=cams.createCapturer(name,null)?:error("Camera unavailable");helper=SurfaceTextureHelper.create("GroupCamera",egl.eglBaseContext)
            videoSource=factory.createVideoSource(false);camera!!.initialize(helper,context,videoSource!!.capturerObserver)
            camera!!.startCapture(1280,720,30);videoTrack=factory.createVideoTrack("camera",videoSource!!)
            peers.values.forEach{it.sender?.setTrack(videoTrack,false);cap(it)};NativeGroups.update{it.copy(camera=true,front=cams.isFrontFacing(name))}
        }.onFailure{NativeGroups.update{it.copy(status="Camera unavailable · voice still works")}}
        publish()
    }
    fun flip(){camera?.switchCamera(object:CameraVideoCapturer.CameraSwitchHandler{
        override fun onCameraSwitchDone(front:Boolean){main.post{if(!stopped)NativeGroups.update{it.copy(front=front)}}}
        override fun onCameraSwitchError(error:String){}
    })}
    private var pingTicks=0
    private val tick=object:Runnable{
        override fun run(){
            if(stopped)return
            if(++pingTicks%15==0){if(lastPong>0&&System.currentTimeMillis()-lastPong>50_000)ws?.let(::lost)else send("ping");refreshRoutes()}
            val limit=power.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE
            if(limit!=thermalLimited){thermalLimited=limit;if(NativeGroups.state.value.camera)runCatching{camera?.changeCaptureFormat(if(limit)640 else 1280,if(limit)480 else 720,if(limit)15 else 30)};peers.values.forEach(::cap)}
            for(p in peers.values) p.pc?.getStats{r->
                val l=r.statsMap.values.firstOrNull{it.type=="inbound-rtp"&&(it.members["kind"]=="audio"||it.members["mediaType"]=="audio")}?.members?.get("audioLevel") as? Number
                val local=r.statsMap.values.firstOrNull{it.type=="media-source"&&it.members["kind"]=="audio"}?.members?.get("audioLevel") as? Number
                main.post{if(current(p)){levels[p.id]=l?.toDouble()?:0.0;if(self.isNotEmpty())levels[self]=if(NativeGroups.state.value.muted)0.0 else local?.toDouble()?:0.0;val candidate=levels.maxByOrNull{it.value};NativeGroups.update{it.copy(speaker=if((candidate?.value?:0.0)>.015)candidate?.key.orEmpty() else "")}}}
            }
            main.postDelayed(this,1000)
        }
    }
    fun finish(notify:Boolean=true,message:String="Call ended"){
        if(stopped)return
        stopped=true;main.removeCallbacksAndMessages(null)
        if(notify){
            send("leave")
            CoroutineScope(Dispatchers.IO).launch{runCatching{AccountApi.request("calls/end",token,JSONObject().put("id",room))}}
        }
        ws?.close(1000,"left");ws=null
        NativeGroups.state.value=NativeGroupState(status=message)
        peers.values.forEach{it.pc?.close();it.pc?.dispose()};peers.clear()
        runCatching{camera?.stopCapture()};runCatching{camera?.dispose()};videoTrack?.dispose();videoSource?.dispose();helper?.dispose()
        audioTrack.dispose();audioSource.dispose();factory.dispose();adm.release()
        runCatching{audio.clearCommunicationDevice();audio.mode=oldMode};client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
        Handler(Looper.getMainLooper()).postDelayed({runCatching{egl.release()}},1000)
        ended()
    }
}
