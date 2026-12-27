package com.caratiempo.app

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*

/** Favor H.264, which phones compress in hardware, and keep every other codec as a fallback. */
internal fun preferH264(sdp:String):String{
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
internal fun opusQuality(sdp:String,rate:Int):String{
    val pt=Regex("(?im)^a=rtpmap:(\\d+) opus/48000/2").find(sdp)?.groupValues?.get(1)?:return sdp
    val line=Regex("(?m)^a=fmtp:$pt ([^\\r\\n]*)")
    return line.replace(sdp){m->val params=m.groupValues[1].split(";").map{it.trim()}.filter{it.isNotEmpty()}.associateBy{it.substringBefore("=")}.toMutableMap()
        params["maxaveragebitrate"]="maxaveragebitrate=$rate";params["maxplaybackrate"]="maxplaybackrate=48000";params["usedtx"]="usedtx=0";"a=fmtp:$pt "+params.values.joinToString(";")}
}
internal fun iceServers(list:JSONArray?):List<PeerConnection.IceServer> =list.objects().flatMap{o->
    val urls=o.opt("urls")
    val all=if(urls is JSONArray)(0 until urls.length()).map{urls.getString(it)} else listOf(urls?.toString().orEmpty())
    all.map{PeerConnection.IceServer.builder(it).setUsername(o.optString("username")).setPassword(o.optString("credential")).createIceServer()}
}

/**
 * The direct connection to one other person. It outlives the signaling socket, and it can change owner: when a
 * private call becomes a group, the group carries on with this same connection.
 */
internal class PeerLink(private val media:CallMedia,servers:List<PeerConnection.IceServer>,val session:String?,var owner:Owner,private val audioRate:Int){
    interface Owner{
        fun candidate(link:PeerLink,candidate:JSONObject)
        fun description(link:PeerLink,type:String,sdp:JSONObject)
        /** [PeerLink.up] or [PeerLink.failed] changed. */
        fun state(link:PeerLink)
        fun picture(link:PeerLink)
        /** One step of the negotiation went wrong; a new connection is needed. */
        fun stuck(link:PeerLink)
        fun pointer(link:PeerLink,point:CameraPoint){}
    }
    private val main=Handler(Looper.getMainLooper())
    private var closed=false
    private var remoteSet=false
    private val queued=mutableListOf<IceCandidate>()
    private var audioSender:RtpSender?=null
    private var videoSender:RtpSender?=null
    private var pointerChannel:DataChannel?=null
    private var lastPointer=0L
    var remote:VideoTrack?=null;private set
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
                if(was!=(up to failed))owner.state(this@PeerLink)
            }
            override fun onIceConnectionReceivingChange(v:Boolean){}
            override fun onIceGatheringChange(s:PeerConnection.IceGatheringState){}
            override fun onIceCandidate(c:IceCandidate)=post{owner.candidate(this@PeerLink,JSONObject().put("candidate",c.sdp).put("sdpMid",c.sdpMid).put("sdpMLineIndex",c.sdpMLineIndex))}
            override fun onIceCandidatesRemoved(c:Array<IceCandidate>){}
            override fun onAddStream(s:MediaStream){}
            override fun onRemoveStream(s:MediaStream){}
            override fun onDataChannel(d:DataChannel){if(d.label()=="ct-pointer-1")post{bindPointer(d)}}
            override fun onRenegotiationNeeded(){}
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>)=take(receiver)
            override fun onTrack(transceiver:RtpTransceiver)=take(transceiver.receiver)
            private fun take(receiver:RtpReceiver){val t=receiver.track();if(t is VideoTrack)post{if(remote==null){remote=t;owner.picture(this@PeerLink)}}}
        })?:error("Could not initialize WebRTC")
        audioSender=pc.addTrack(media.audioTrack,CallMedia.streams)
    }
    fun openPointer(){
        if(pointerChannel==null)runCatching{bindPointer(pc.createDataChannel("ct-pointer-1",DataChannel.Init().apply{ordered=false;maxRetransmits=0}))}
    }
    private fun bindPointer(ch:DataChannel){
        if(pointerChannel!=null){ch.close();ch.dispose();return}
        pointerChannel=ch
        ch.registerObserver(object:DataChannel.Observer{
            override fun onBufferedAmountChange(previousAmount:Long){}
            override fun onStateChange(){}
            override fun onMessage(buffer:DataChannel.Buffer){
                if(buffer.binary||buffer.data.remaining()>128)return
                val bytes=ByteArray(buffer.data.remaining());buffer.data.get(bytes)
                val p=runCatching{val j=JSONObject(String(bytes,Charsets.UTF_8));CameraPoint(j.getDouble("x").toFloat(),j.getDouble("y").toFloat())}.getOrNull()?:return
                if(PointerMath.valid(p.x,p.y))post{
                    val time=android.os.SystemClock.elapsedRealtime()
                    if(time-lastPointer>=150){lastPointer=time;owner.pointer(this@PeerLink,p)}
                }
            }
        })
    }
    fun sendPointer(p:CameraPoint):Boolean{
        val channel=pointerChannel?:return false
        if(channel.state()!=DataChannel.State.OPEN||channel.bufferedAmount()>1024||!PointerMath.valid(p.x,p.y))return false
        val bytes=JSONObject().put("x",p.x.toDouble()).put("y",p.y.toDouble()).toString().toByteArray(Charsets.UTF_8)
        return runCatching{channel.send(DataChannel.Buffer(java.nio.ByteBuffer.wrap(bytes),false))}.getOrDefault(false)
    }
    /** A picture line from the start lets anyone turn on the camera later without negotiating again. */
    fun addPicture(){
        videoSender=pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)).sender
        videoSender?.setStreams(CallMedia.streams);camera()
    }
    private fun acceptPicture(){
        val line=pc.transceivers.firstOrNull{it.receiver.track()?.kind()=="video"&&it.mid!=null}?:return
        line.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
        videoSender=line.sender;videoSender?.setStreams(CallMedia.streams);camera()
    }
    val hasPicture get()=videoSender!=null
    /** Sends the camera as it is now, or nothing. */
    fun camera(){runCatching{videoSender?.setTrack(media.videoTrack,false)}}
    fun offer(restart:Boolean=false)=describe(true,restart)
    private fun describe(offer:Boolean,restart:Boolean=false){
        val observer=object:SdpAdapter(){
            override fun onCreateSuccess(s:SessionDescription)=post{
                val edited=SessionDescription(s.type,preferH264(opusQuality(s.description,audioRate)))
                pc.setLocalDescription(object:SdpAdapter(){
                    override fun onSetSuccess()=post{
                        if(!offer)negotiated=true
                        val type=if(offer)"offer" else "answer"
                        owner.description(this@PeerLink,type,JSONObject().put("type",type).put("sdp",(pc.localDescription?:edited).description))
                    }
                    override fun onSetFailure(s:String)=post{owner.stuck(this@PeerLink)}
                },edited)
            }
            override fun onCreateFailure(s:String)=post{owner.stuck(this@PeerLink)}
        }
        val wishes=MediaConstraints().apply{if(restart)mandatory.add(MediaConstraints.KeyValuePair("IceRestart","true"))}
        if(offer)pc.createOffer(observer,wishes) else pc.createAnswer(observer,wishes)
    }
    val offering get()=pc.signalingState()==PeerConnection.SignalingState.HAVE_LOCAL_OFFER
    fun accept(type:String,sdp:JSONObject){
        val offer=type=="offer"
        if(!offer&&!offering)return
        pc.setRemoteDescription(object:SdpAdapter(){
            override fun onSetSuccess()=post{
                remoteSet=true;queued.forEach{pc.addIceCandidate(it)};queued.clear()
                if(offer){acceptPicture();describe(false)} else negotiated=true
            }
            override fun onSetFailure(s:String)=post{owner.stuck(this@PeerLink)}
        },SessionDescription(if(offer)SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER,sdp.getString("sdp")))
    }
    fun candidate(c:JSONObject){
        val ice=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.getString("candidate"))
        if(remoteSet)pc.addIceCandidate(ice) else queued.add(ice)
    }
    /** Limits for what this phone sends. When a network gets narrow, the picture gives way before the voice. */
    fun cap(videoRate:Int,fps:Int){
        runCatching{audioSender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=audioRate;it.bitratePriority=4.0;it.networkPriority=Priority.HIGH};s.setParameters(p)}}
        runCatching{videoSender?.let{s->val p=s.parameters;p.encodings.forEach{it.maxBitrateBps=videoRate;it.maxFramerate=fps};s.setParameters(p)}}
    }
    fun stats(use:(Map<String,RTCStats>)->Unit){if(!closed)pc.getStats{report->post{use(report.statsMap)}}}
    fun close(){if(closed)return;closed=true;up=false;main.removeCallbacksAndMessages(null);pointerChannel?.let{runCatching{it.unregisterObserver();it.close();it.dispose()}};pointerChannel=null;pc.close();pc.dispose()}
}
open class SdpAdapter:SdpObserver{
    override fun onCreateSuccess(s:SessionDescription){}
    override fun onSetSuccess(){}
    override fun onCreateFailure(s:String){}
    override fun onSetFailure(s:String){}
}
