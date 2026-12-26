package com.caratiempo.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import okhttp3.*
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.util.concurrent.TimeUnit

/**
 * A one-to-one voice call. Two things can break independently and are repaired independently: the signaling socket
 * to the server, and the direct connection to the other person. Losing the socket never touches the sound.
 */
internal class CallEngine(private val context:Context,private val ended:()->Unit):VoiceLink.Owner{
    private val main=Handler(Looper.getMainLooper())
    private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).build()
    private val media=VoiceMedia(context)
    private val audio=TvAudioRouter(context,::showRoutes)
    private val network=NetworkWatch(context,::networkChanged)
    private val recovery=RecoveryPolicy()
    private val gate=SignalingGate()
    private var socket:WebSocket?=null
    private var servers=emptyList<PeerConnection.IceServer>()
    private var link:VoiceLink?=null
    private var pair:String?=null
    var authorized=false
        private set
    private var stopped=false
    private var password=""
    private var room=""
    private var contactName="Private Room"
    private var roomReady=false
    /** The other person lost their signaling, not necessarily the call. */
    private var peerAway=false
    private var probing=false
    private var attempt=0
    private var lastPong=0L
    private var pingAt=0L
    private var lostSince=0L
    private var interrupted=false
    private var measuredAt=0L
    private fun now()=SystemClock.elapsedRealtime()

    fun start(pass:String,roomId:String,name:String){
        password=pass;room=roomId;contactName=name
        CallDiagnostics.stage(context,"Selecting communication audio")
        audio.start();showRoutes()
        Calls.update{it.copy(active=true,status="Calling…",contact=Contact(room,contactName))}
        network.start();connect();wake()
    }
    private fun showRoutes(){Calls.update{it.copy(routes=audio.routes(),route=audio.current(),audioInfo=audio.inputInfo())}}
    fun route(id:Int){
        val ok=audio.select(id)
        showRoutes()
        if(!ok)Calls.update{it.copy(audioInfo="Requested audio route unavailable. Check TV audio settings.")}
    }
    fun mute(){val v=!Calls.state.value.muted;media.mute(v);Calls.update{it.copy(muted=v)}}

    // --- Signaling
    private fun send(type:String,vararg fields:Pair<String,Any?>):Boolean{
        val s=socket?:return false
        if(!gate.allowSend(type))return false
        val j=JSONObject().put("type",type)
        fields.forEach{j.put(it.first,it.second)}
        return s.send(j.toString())
    }
    private val retry=Runnable{connect()}
    private fun connect(){
        if(stopped||socket!=null)return
        CallDiagnostics.stage(context,"Connecting signaling")
        main.removeCallbacks(retry);gate.reset()
        val s=client.newWebSocket(Request.Builder().url(BASE.replace("http","ws")+"/socket/"+room).build(),object:WebSocketListener(){
            private fun on(ws:WebSocket,block:()->Unit){main.post{if(socket===ws&&!stopped)block()}}
            override fun onOpen(ws:WebSocket,response:Response)=on(ws){
                send("join","accountToken" to password,"deviceId" to Preferences.device(context),"mode" to "auto","v" to 2,
                    *(if(link?.negotiated==true)arrayOf<Pair<String,Any?>>("pair" to pair) else emptyArray()))
            }
            override fun onMessage(ws:WebSocket,text:String)=on(ws){runCatching{handle(JSONObject(text))}.onFailure{rebuild()}}
            override fun onClosing(ws:WebSocket,code:Int,reason:String){ws.close(1000,null);on(ws){closed(ws,code,reason)}}
            override fun onClosed(ws:WebSocket,code:Int,reason:String)=on(ws){closed(ws,code,reason)}
            override fun onFailure(ws:WebSocket,t:Throwable,response:Response?){val status=response?.code;on(ws){if(status==410)fail("Call ended") else dropped(ws)}}
        })
        socket=s
        main.postDelayed({if(socket===s&&!roomReady)dropped(s)},12_000)
    }
    private fun closed(ws:WebSocket,code:Int,reason:String){
        when{
            code==4001->fail("Call moved to another device")
            code==4002&&reason!="expired"->fail("Call ended")
            code==1008->fail("Call unavailable or sign-in expired")
            else->dropped(ws)
        }
    }
    /** Only the socket is gone. The two people keep talking while it comes back. */
    private fun dropped(ws:WebSocket?){
        if(stopped||ws==null||socket!==ws)return
        socket=null;ws.cancel();roomReady=false;probing=false;gate.reset()
        if(link?.negotiated!=true){closePeer();Calls.update{it.copy(status="Reconnecting…")}}
        main.postDelayed(retry,signalDelay(attempt++));wake()
    }
    private fun networkChanged(){
        if(stopped)return
        attempt=0;if(link!=null)recovery.networkChanged(now())
        wake()
        val s=socket
        if(s==null){connect();return}
        if(!roomReady)return
        // The old socket often looks open after a change of network. Ask it before relying on it.
        val asked=now();pingAt=asked;probing=true;send("ping")
        main.postDelayed({if(socket===s&&lastPong<asked)dropped(s)},3_000)
    }
    private fun waiting(){Calls.update{it.copy(status="Waiting for $contactName")}}
    private fun handle(m:JSONObject){
        when(m.getString("type")){
            "pong"->{lastPong=now();if(probing){probing=false;repair()}}
            "joined"->{
                if(!gate.acceptJoined())return
                authorized=true;roomReady=true;attempt=0;lastPong=now();pingAt=lastPong
                servers=iceServers(m.optJSONArray("iceServers"))
                if(link?.negotiated!=true){CallDiagnostics.stage(context,"Waiting for the other person");closePeer();waiting()}
            }
            "error"->when(m.optString("code")){
                "expired"->dropped(socket)
                "password"->fail("Incorrect room password");"full"->fail("Room is full. Close other sessions.");"replaced"->fail("Call moved to another device")
                "ended"->fail("Call ended");"account"->fail("Call unavailable or sign-in expired");"deviceBusy"->fail("Already in this call on another device")
                else->fail("Room unavailable: "+m.optString("code"))
            }
            "ready"->{peerAway=false;makePeer(m)}
            "resumed"->{
                peerAway=false
                val l=link
                if(l==null||!l.negotiated||pair!=m.getString("pair")){pair=m.getString("pair");rebuild();return}
                if(l.up)tellCamera() else recovery.networkChanged(now())
                repair()
            }
            "away"->if(m.optString("pair")==pair)peerAway=true
            "left"->if(m.optString("pair")==pair){closePeer();recovery.reset();interrupted=false;Calls.update{it.copy(started=0)};waiting()}
            else->{
                val l=link?:return
                if(m.optString("pair")!=pair)return
                when(m.getString("type")){
                    "restart"->if(m.optBoolean("offer"))l.offer(restart=true) else recovery.underway(now())
                    "offer","answer"->l.accept(m.getString("type"),m.getJSONObject("sdp"))
                    "ice"->l.candidate(m.getJSONObject("candidate"))
                }
            }
        }
    }

    // --- The connection to the other person
    private fun makePeer(m:JSONObject){
        CallDiagnostics.stage(context,"Creating peer connection")
        closePeer();pair=m.getString("pair")
        val usable=if(m.optBoolean("direct"))servers.filter{it.urls.any{u->u.startsWith("stun:")}} else servers
        val l=runCatching{VoiceLink(media,usable,this)}.getOrElse{fail("Could not initialize WebRTC");return}
        link=l;recovery.begin(now());wake()
        if(m.optBoolean("offer"))l.offer()
        Calls.update{it.copy(status=if(it.started>0)"Reconnecting…" else "Connecting…")}
    }
    override fun candidate(link:VoiceLink,candidate:JSONObject){if(link===this.link)send("ice","pair" to pair,"candidate" to candidate)}
    override fun description(link:VoiceLink,type:String,sdp:JSONObject){if(link===this.link){send(type,"pair" to pair,"sdp" to sdp);if(!link.up)CallDiagnostics.stage(context,"Waiting for direct media connection")}}
    override fun stuck(link:VoiceLink){if(link===this.link)rebuild()}
    override fun state(link:VoiceLink){
        if(link!==this.link)return
        if(link.up){
            CallDiagnostics.stage(context,"Voice connected")
            recovery.healthy();lostSince=0
            val back=interrupted;interrupted=false
            Calls.update{it.copy(connected=true,status=if(back)"Connection restored" else "Connected",started=if(it.started==0L)System.currentTimeMillis() else it.started)}
            if(back)main.postDelayed({Calls.update{if(it.status=="Connection restored")it.copy(status="Connected") else it}},2_500)
            tellCamera()
        }else{
            interrupted=Calls.state.value.started>0
            recovery.broken(now(),link.failed)
            Calls.update{it.copy(connected=false,status=if(interrupted)"Reconnecting…" else "Connecting…")}
            repair();wake()
        }
    }
    private fun tellCamera(){send("media","pair" to pair,"camera" to false)}
    private fun rebuild(){pair?.let{send("restart","pair" to it)}}
    private fun repair(){
        if(stopped||link==null)return
        when(recovery.step(now(),roomReady&&!probing&&!peerAway&&pair!=null)){
            RecoveryPolicy.Step.WAIT->{}
            RecoveryPolicy.Step.RESTART->if(link?.negotiated==true)send("restart","pair" to pair,"ice" to true) else rebuild()
            RecoveryPolicy.Step.REBUILD->rebuild()
            RecoveryPolicy.Step.LOST->fail(if(Calls.state.value.started>0)"Connection lost" else "Could not connect")
        }
    }
    private fun closePeer(){Calls.update{it.copy(connected=false,metrics="")};link?.close();link=null;pair=null}

    private fun wake(){main.removeCallbacks(tick);main.post(tick)}
    /** Once a second while something is wrong, and rarely while everything is fine, so the processor can rest. */
    private val tick=object:Runnable{
        override fun run(){
            if(stopped)return
            val now=now()
            repair();if(stopped)return
            if(socket==null&&link?.up!=true){
                if(lostSince==0L)lostSince=now
                if(now-lostSince>60_000){fail("Connection lost. Please call again.");return}
            }else lostSince=0
            if(roomReady){
                if(now-lastPong>50_000)dropped(socket)
                else if(now-pingAt>=20_000){pingAt=now;send("ping")}
            }
            if(link?.up==true&&now-measuredAt>=10_000){measuredAt=now;showRoutes();measure()}
            main.removeCallbacks(this);main.postDelayed(this,if(link?.up==true&&roomReady&&!probing)5_000 else 1_000)
        }
    }
    private fun measure(){
        val l=link?:return
        l.stats{report->
            if(stopped||l!==link)return@stats
            val all=report.values
            val selected=all.firstOrNull{it.type=="transport"}?.members?.get("selectedCandidatePairId") as? String
            val chosen=selected?.let{report[it]}?:all.firstOrNull{it.type=="candidate-pair"&&it.members["nominated"]==true&&it.members["state"]=="succeeded"}
            val rtt=(chosen?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
            val ends=listOf("localCandidateId","remoteCandidateId").map{key->(chosen?.members?.get(key) as? String)?.let{report[it]}?.members}
            val path=if(ends.any{it?.get("candidateType")=="relay"})"Relay" else "Direct"
            Calls.update{it.copy(metrics=if(rtt==null)"" else "$path · ${(rtt*1000).toInt()} ms")}
        }
    }
    private fun fail(message:String){if(stopped)return;stop(message,false);ended()}
    fun stop(message:String="Call ended",notifyPeer:Boolean=true){
        if(stopped)return
        stopped=true
        if(notifyPeer)send("leave")
        main.removeCallbacksAndMessages(null);network.stop()
        socket?.close(1000,"left");socket=null;gate.reset()
        closePeer();audio.stop();media.release()
        password="";client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
        CallDiagnostics.finish(context,if(message=="Call ended")null else message)
        Calls.state.value=CallState(status=message)
    }
}
