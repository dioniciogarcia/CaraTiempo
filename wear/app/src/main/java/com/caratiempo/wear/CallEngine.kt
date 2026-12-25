package com.caratiempo.wear

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.TimeUnit

private object RtcBootstrap {
    private var ready=false
    @Synchronized fun initialize(context:Context){
        if(!ready){PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions());ready=true}
    }
}
class CallEngine(private val context:Context, private val ended:()->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val client=OkHttpClient.Builder().pingInterval(15,TimeUnit.SECONDS).build()
    private val audio=context.getSystemService(AudioManager::class.java)
    private lateinit var adm:JavaAudioDeviceModule
    private lateinit var factory:PeerConnectionFactory
    private lateinit var audioSource:AudioSource
    private lateinit var audioTrack:AudioTrack
    private var oldMode=audio.mode
    private var socket:WebSocket?=null
    private var pc:PeerConnection?=null
    private var pair:String?=null
    private var servers=emptyList<PeerConnection.IceServer>()
    private var remoteSet=false
    private val queued=mutableListOf<IceCandidate>()
    private var audioSender:RtpSender?=null
    var authorized=false
        private set
    private var stopped=false
    private var password=""
    private var room=""
    private var contactName="Private Room"
    private var reconnects=0
    private var lastPong=0L
    private val signalingGate=SignalingGate()
    private var epoch=0
    private var restartCount=0
    private val tick=object:Runnable {
        override fun run(){
            if(stopped)return
            if(lastPong>0&&System.currentTimeMillis()-lastPong>55_000){socket?.cancel();lastPong=0}
            send("ping")
            guarded("Collecting audio connection statistics"){
            refreshRoutes()
            pc?.getStats { report ->
                val all=report.statsMap.values
                val selected=all.firstOrNull{it.type=="transport"}?.members?.get("selectedCandidatePairId") as? String
                val chosen=selected?.let{report.statsMap[it]} ?: all.firstOrNull{it.type=="candidate-pair"&&it.members["nominated"]==true&&it.members["state"]=="succeeded"}
                val rtt=(chosen?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
                val local=(chosen?.members?.get("localCandidateId") as? String)?.let{report.statsMap[it]}
                val remote=(chosen?.members?.get("remoteCandidateId") as? String)?.let{report.statsMap[it]}
                val path=if(local?.members?.get("candidateType")=="relay"||remote?.members?.get("candidateType")=="relay")"Relay" else "Direct"
                main.post{if(!stopped)Calls.update{it.copy(metrics=if(rtt==null) "" else "$path · ${(rtt*1000).toInt()} ms")}}
            }
            }
            if(!stopped)main.postDelayed(this,10000)
        }
    }
    init {
        try {
            CallDiagnostics.stage(context,"Selecting communication audio")
            audio.mode=AudioManager.MODE_IN_COMMUNICATION
            val headset=available().firstOrNull{it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)}
            val target=headset?:available().firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
            if(target!=null)runCatching{audio.setCommunicationDevice(target)}
            CallDiagnostics.stage(context,"Loading WebRTC native library")
            RtcBootstrap.initialize(context)
            CallDiagnostics.stage(context,"Preparing microphone and speaker")
            // Wear hardware echo/noise effects can vary by firmware and route.
            // Let the WebRTC software audio processor handle these functions.
            adm=JavaAudioDeviceModule.builder(context)
                .setUseHardwareAcousticEchoCanceler(false)
                .setUseHardwareNoiseSuppressor(false)
                .createAudioDeviceModule()
            CallDiagnostics.stage(context,"Creating WebRTC factory")
            // Provide compatible factories without EGL/GPU initialization. The
            // watch never creates a video track and rejects incoming video.
            factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm)
                .setVideoEncoderFactory(SoftwareVideoEncoderFactory())
                .setVideoDecoderFactory(SoftwareVideoDecoderFactory())
                .createPeerConnectionFactory()
            CallDiagnostics.stage(context,"Creating audio track")
            audioSource=factory.createAudioSource(MediaConstraints())
            audioTrack=factory.createAudioTrack("voice",audioSource)
            audioTrack.setEnabled(true)
        }catch(e:Throwable){
            releaseMedia();throw e
        }
    }
    private fun releaseMedia(){
        if(::audioTrack.isInitialized)runCatching{audioTrack.dispose()}
        if(::audioSource.isInitialized)runCatching{audioSource.dispose()}
        if(::factory.isInitialized)runCatching{factory.dispose()}
        if(::adm.isInitialized)runCatching{adm.release()}
        runCatching{audio.clearCommunicationDevice();audio.mode=oldMode}
    }
    private inline fun guarded(stage:String,block:()->Unit){
        if(stopped)return
        try{block()}catch(e:Exception){CallDiagnostics.stage(context,stage);fail("Call error: "+stage)}
        catch(e:LinkageError){CallDiagnostics.stage(context,stage);fail("WebRTC library unavailable")}
    }
    fun start(pass:String,roomId:String,name:String){
        password=pass;room=roomId;contactName=name
        refreshRoutes()
        Calls.update{it.copy(active=true,status="Calling…",contact=Contact(room,contactName))}
        connect()
        main.post(tick)
    }
    private fun available()=runCatching{audio.availableCommunicationDevices.filter{it.type in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)}}.getOrDefault(emptyList())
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
    fun mute(){guarded("Muting microphone"){val v=!Calls.state.value.muted;audioTrack.setEnabled(!v);Calls.update{it.copy(muted=v)}}}
    private fun connect(){
        if(stopped)return
        CallDiagnostics.stage(context,"Connecting signaling")
        signalingGate.reset()
        socket=client.newWebSocket(Request.Builder().url(BASE.replace("https://","wss://")+"/socket/"+room).build(),object:WebSocketListener(){
            override fun onOpen(ws:WebSocket,response:Response){main.post{if(socket===ws&&!stopped){
                lastPong=System.currentTimeMillis();send("join","accountToken" to password,"deviceId" to Preferences.device(context),"mode" to "auto")
            }}}
            override fun onMessage(ws:WebSocket,text:String){main.post{if(socket===ws&&!stopped)guarded("Processing signaling"){handle(JSONObject(text))}}}
            override fun onFailure(ws:WebSocket,t:Throwable,response:Response?){main.post{lost(ws)}}
            override fun onClosed(ws:WebSocket,code:Int,reason:String){main.post{lost(ws)}}
        })
    }
    private fun lost(ws:WebSocket){
        if(stopped||socket!==ws)return
        socket=null;signalingGate.reset();closePeer();lastPong=0
        if(reconnects++>=3){fail("Connection lost. Please call again.");return}
        Calls.update{it.copy(status="Reconnecting…",connected=false)}
        main.postDelayed({guarded("Reconnecting signaling"){connect()}},1500L*reconnects)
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
                authorized=true
                CallDiagnostics.stage(context,"Waiting for the other person")
                lastPong=System.currentTimeMillis()
                reconnects=0;restartCount=0
                val a=m.getJSONArray("iceServers")
                servers=(0 until a.length()).flatMap{i->
                    val o=a.getJSONObject(i);val urls=o.opt("urls")
                    val list=if(urls is JSONArray)(0 until urls.length()).map{urls.getString(it)}else listOf(urls.toString())
                    list.map{u->PeerConnection.IceServer.builder(u).setUsername(o.optString("username")).setPassword(o.optString("credential")).createIceServer()}
                }
                Calls.update{it.copy(status="Waiting for "+contactName)}
            }
            "error"->fail(when(m.optString("code")){"password"->"Incorrect room password";"full"->"Room is full. Close other sessions."; "replaced"->"Session replaced";"ended"->"Call ended";"account"->"Call unavailable or sign-in expired";"deviceBusy"->"Already in this call on another device";else->"Room unavailable: "+m.optString("code")})
            "ready"->makePeer(m)
            "left"->if(m.optString("pair")==pair){closePeer();Calls.update{it.copy(status="Waiting for "+contactName,connected=false,started=0)}}
            "offer","answer"->{
                if(m.optString("pair")!=pair)return
                val p=pc?:return;val desc=m.getJSONObject("sdp")
                val offer=m.getString("type")=="offer";val current=epoch
                CallDiagnostics.stage(context,"Setting remote description")
                p.setRemoteDescription(object:SdpAdapter(){
                    override fun onSetSuccess(){main.post{
                        if(stopped||epoch!=current)return@post
                        guarded("Applying remote description"){
                        remoteSet=true;queued.forEach{p.addIceCandidate(it)};queued.clear()
                        if(offer){p.transceivers.filter{it.receiver.track()?.kind()=="video"}.forEach{it.setDirection(RtpTransceiver.RtpTransceiverDirection.INACTIVE)};createSdp(false)}
                        cap()
                        }
                    }}
                    override fun onSetFailure(error:String){main.post{if(epoch==current)fail("Media negotiation failed")}}
                },SessionDescription(if(offer)SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER,desc.getString("sdp")))
            }
            "ice"->{if(m.optString("pair")==pair){val c=m.getJSONObject("candidate");val ice=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.getString("candidate"));if(remoteSet)pc?.addIceCandidate(ice)else queued.add(ice)}}
            "media"->Unit
        }
    }
    private fun makePeer(m:JSONObject){
        CallDiagnostics.stage(context,"Creating peer connection")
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
                        CallDiagnostics.stage(context,"Voice connected");restartCount=0;Calls.update{it.copy(connected=true,status="Connected",started=if(it.started==0L)System.currentTimeMillis() else it.started)}
                        send("media","pair" to pair,"camera" to false);cap()
                    }
                    PeerConnection.IceConnectionState.FAILED->restart()
                    PeerConnection.IceConnectionState.DISCONNECTED->{Calls.update{it.copy(connected=false,status="Reconnecting…")};main.postDelayed({if(epoch==current&&!Calls.state.value.connected)guarded("Restarting media"){restart()}},4000)}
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
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>){}
            override fun onTrack(transceiver:RtpTransceiver){}
        })?:run{fail("Could not initialize WebRTC");return}
        pc=p
        CallDiagnostics.stage(context,"Adding microphone track")
        audioSender=p.addTrack(audioTrack,listOf("room"))
        if(offer)createSdp(true)
        Calls.update{it.copy(status="Connecting…")}
        main.postDelayed({if(epoch==current&&!Calls.state.value.connected&&!stopped)guarded("Restarting media"){restart()}},18000)
    }
    private fun restart(){if(stopped||pair==null)return;if(restartCount++>=3){socket?.cancel();return};send("restart","pair" to pair)}
    private fun createSdp(offer:Boolean){
        val p=pc?:return;val current=epoch
        CallDiagnostics.stage(context,if(offer)"Creating voice offer" else "Creating voice answer")
        val observer=object:SdpAdapter(){
            override fun onCreateSuccess(desc:SessionDescription){main.post{
                if(epoch!=current||stopped)return@post
                guarded("Setting local description"){
                val edited=SessionDescription(desc.type,opus(desc.description,32000))
                CallDiagnostics.stage(context,"Setting local description")
                p.setLocalDescription(object:SdpAdapter(){
                    override fun onSetSuccess(){main.post{if(epoch==current&&!stopped)guarded("Sending local description"){val actual=p.localDescription?:edited;send(if(offer)"offer" else "answer","pair" to pair,"sdp" to JSONObject().put("type",if(offer)"offer" else "answer").put("sdp",actual.description));cap();CallDiagnostics.stage(context,"Waiting for direct media connection")}}}
                    override fun onSetFailure(error:String){main.post{if(epoch==current)fail("Local media negotiation failed")}}
                },edited)
                }
            }}
            override fun onCreateFailure(error:String){main.post{if(epoch==current)fail("Could not negotiate call")}}
        }
        if(offer)p.createOffer(observer,MediaConstraints())else p.createAnswer(observer,MediaConstraints())
    }
    private fun opus(sdp:String,rate:Int):String {
        val pt=Regex("(?im)^a=rtpmap:(\\d+) opus/48000/2").find(sdp)?.groupValues?.get(1)?:return sdp
        val line=Regex("(?m)^a=fmtp:$pt ([^\\r\\n]*)")
        return line.replace(sdp){m->val params=m.groupValues[1].split(";").map{it.trim()}.filter{it.isNotEmpty()}.associateBy{it.substringBefore("=")}.toMutableMap()
            params["maxaveragebitrate"]="maxaveragebitrate=$rate";params["maxplaybackrate"]="maxplaybackrate=48000";params["usedtx"]="usedtx=1";params["useinbandfec"]="useinbandfec=1";"a=fmtp:$pt "+params.values.joinToString(";")}
    }
    private fun cap(){
        runCatching{audioSender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=32000};s.setParameters(p)}}
    }
    private fun closePeer(){
        epoch++;Calls.update{it.copy(connected=false,metrics="")}
        val old=pc;pc=null;runCatching{old?.close()};runCatching{old?.dispose()};pair=null;audioSender=null;remoteSet=false;queued.clear()
    }
    private fun fail(message:String){stop(message,false);ended()}
    fun stop(message:String="Call ended",notifyPeer:Boolean=true){
        if(stopped)return;stopped=true;main.removeCallbacksAndMessages(null)
        if(notifyPeer)send("leave");socket?.close(1000,"left");socket=null;signalingGate.reset()
        closePeer();releaseMedia()
        password="";client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
        CallDiagnostics.finish(context,if(message=="Call ended")null else message)
        Calls.state.value=CallState(status=message)
    }
}
open class SdpAdapter:SdpObserver{
    override fun onCreateSuccess(s:SessionDescription){}
    override fun onSetSuccess(){}
    override fun onCreateFailure(s:String){}
    override fun onSetFailure(s:String){}
}
