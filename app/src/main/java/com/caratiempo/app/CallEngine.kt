package com.caratiempo.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.util.concurrent.TimeUnit

/** Everything a group needs to carry on where a private call was. Nothing in here is closed or opened again. */
internal class Handoff(val media:CallMedia,val link:PeerLink?,val token:String,val room:String,val video:Boolean,val started:Long,val remoteCamera:Boolean,val self:JSONObject?,val peer:JSONObject?)

/**
 * A one-to-one call. Two things can break independently and are repaired independently: the signaling socket to the
 * server, and the direct connection to the other person. Losing the socket never touches the sound.
 */
internal class CallEngine(private val context:Context,systemId:String,private val onGroup:(Handoff)->Unit,private val ended:()->Unit):PeerLink.Owner{
    private val main=Handler(Looper.getMainLooper())
    private val dialTone=DialTone()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).build()
    private val media=CallMedia(context).also{it.audio.systemId=systemId}
    private val network=NetworkWatch(context,::networkChanged)
    private val recovery=RecoveryPolicy()
    private val gate=SignalingGate()
    private var socket:WebSocket?=null
    private var servers=emptyList<PeerConnection.IceServer>()
    private var link:PeerLink?=null
    private var pair:String?=null
    private var stopped=false
    private var password=""
    private var room=""
    private var contactName="Private Room"
    private var requestInvite=true
    private var roomReady=false
    /** The other person lost their signaling, not necessarily the call. */
    private var peerAway=false
    private var probing=false
    private var attempt=0
    private var lastPong=0L
    private var pingAt=0L
    private var lostSince=0L
    private var interrupted=false
    private var peerSyncSafe=false
    private var ticks=0
    /** Numbers are only collected while someone is looking at them. */
    var details=false
    private val syncTracker=AvSyncTracker()
    private val audioBuffer=AudioBufferTracker()
    private var promoting:((String?)->Unit)?=null
    private fun now()=SystemClock.elapsedRealtime()
    private fun waiting()=if(room.isEmpty())"Waiting for guest" else "Waiting for $contactName"

    fun start(pass:String,video:Boolean,roomId:String="",name:String="Private Room"){
        password=pass;room=roomId;contactName=name;requestInvite=room.isEmpty()
        Calls.update{it.copy(active=true,status="Opening private room…",contact=Contact(room.ifEmpty{"private"},contactName))}
        media.onChange=::show;media.onCameraLost=::cameraOff
        media.audio.start();show()
        if(video)toggleCamera()
        network.start();connect();main.post(tick)
    }
    private fun show(){
        val m=media
        Calls.update{it.copy(routes=m.audio.routes,route=m.audio.route,routeKind=m.audio.kind,muted=m.muted,camera=m.videoTrack!=null,local=m.videoTrack,cameraFront=m.front,switchingCamera=m.switching,
            notice=m.notice,cooling=m.cooling,quality=m.step.label+(if(peerSyncSafe&&m.floor>0)" · iPhone compatibility" else "")+(if(m.cooling)" · cooling down" else ""),audioDiagnostics=it.audioDiagnostics.ifEmpty{m.echoLabel})}
    }

    // --- Signaling
    private fun send(type:String,vararg fields:Pair<String,Any?>):Boolean{
        val s=socket?:return false
        if(!gate.allowSend(type))return false
        val j=JSONObject().put("type",type)
        fields.forEach{j.put(it.first,it.second)}
        return s.send(j.toString())
    }
    private fun connect(){
        if(stopped||socket!=null)return
        main.removeCallbacks(retry);gate.reset()
        val s=client.newWebSocket(Request.Builder().url(BASE.replace("http","ws")+"/socket"+if(room.isNotEmpty())"/$room" else "").build(),object:WebSocketListener(){
            private fun on(ws:WebSocket,block:()->Unit){main.post{if(socket===ws&&!stopped)block()}}
            override fun onOpen(ws:WebSocket,response:Response)=on(ws){
                val account=room.isNotEmpty()
                send("join",(if(account)"accountToken" else "password") to password,"deviceId" to Preferences.device(context),"mode" to "auto","v" to 2,"groups" to account,
                    *(if(link?.negotiated==true)arrayOf<Pair<String,Any?>>("pair" to pair) else emptyArray()))
            }
            override fun onMessage(ws:WebSocket,text:String)=on(ws){runCatching{handle(JSONObject(text))}.onFailure{rebuild()}}
            override fun onClosing(ws:WebSocket,code:Int,reason:String){ws.close(1000,null);on(ws){closed(ws,code,reason)}}
            override fun onClosed(ws:WebSocket,code:Int,reason:String)=on(ws){closed(ws,code,reason)}
            override fun onFailure(ws:WebSocket,t:Throwable,response:Response?){val status=response?.code;on(ws){dropped(ws);if(status==410)checkRoom()}}
        })
        socket=s
        main.postDelayed({if(socket===s&&!roomReady)dropped(s)},12_000)
    }
    private fun closed(ws:WebSocket,code:Int,reason:String){
        when{
            code==4001->fail("Call moved to another device")
            code==4002&&reason!="expired"->{if(room.isNotEmpty()){roomReady=false;checkRoom();main.postDelayed({if(!stopped)fail("Call ended")},6_500)}else fail("Call ended")}
            code==1008->fail("Call unavailable or sign-in expired")
            else->dropped(ws)
        }
    }
    /** Only the socket is gone. The two people keep talking while it comes back. */
    private fun dropped(ws:WebSocket?){
        dialTone.stop()
        if(stopped||ws==null||socket!==ws)return
        socket=null;ws.cancel();roomReady=false;probing=false;gate.reset()
        if(link?.negotiated!=true){
            closePeer();requestInvite=room.isEmpty()
            Calls.update{it.copy(status="Reconnecting…",invite=null,canInvite=false)}
        }
        if(attempt<2||attempt%4==0)checkRoom()
        main.postDelayed(retry,signalDelay(attempt++))
    }
    private val retry=Runnable{connect()}
    /** Asks once in a while whether the call still exists, so nobody waits for a call that is over. */
    private fun checkRoom(){
        if(room.isEmpty()||!network.online)return
        scope.launch{
            val r=try{AccountApi.request("calls/status?id=$room",password,hurry=true)}catch(e:AccountError){if(e.status in setOf(401,403,404,410)&&!roomReady)fail("Call ended");return@launch}catch(_:Exception){return@launch}
            if(stopped||roomReady)return@launch
            // The other person added people while this phone was away: follow them.
            if(r.optBoolean("active")){if(r.optBoolean("group"))becomeGroup(null)} else endReason(r.optString("reply").ifBlank{r.optString("reason")})
        }
    }
    private fun networkChanged(){
        if(stopped)return
        attempt=0;if(link!=null)recovery.networkChanged(now())
        val s=socket
        if(s==null){connect();return}
        if(!roomReady)return
        // The old socket often looks open after a change of network. Ask it before relying on it.
        val asked=now();pingAt=asked;probing=true;send("ping")
        main.postDelayed({if(socket===s&&lastPong<asked)dropped(s)},3_000)
    }
    private fun handle(m:JSONObject){
        when(m.getString("type")){
            "pong"->{lastPong=now();if(probing){probing=false;repair()}}
            "joined"->{
                if(!gate.acceptJoined())return
                roomReady=true;attempt=0;lastPong=now();pingAt=lastPong
                servers=iceServers(m.optJSONArray("iceServers"))
                if(link?.negotiated!=true){
                    closePeer();Calls.update{it.copy(status=waiting(),canInvite=room.isEmpty())}
                    if(requestInvite){requestInvite=false;send("invite")}
                    if(room.isNotEmpty()&&!IncomingCalls.wasAnswered(room)&&Calls.state.value.started==0L)dialTone.start()
                }
            }
            "invited"->{val url=BASE+"/#invite="+m.getString("token");Calls.update{it.copy(invite=url,shareId=it.shareId+1,status=waiting())}}
            "inviteError"->Calls.update{it.copy(status="Room already occupied; leave before making a new invitation.")}
            "error"->when(m.optString("code")){
                "expired"->dropped(socket)
                "password"->fail("Incorrect room password");"full"->fail("Room is full. Close other sessions.");"replaced"->fail("Call moved to another device")
                "ended"->endReason(m.optString("reason"));"account"->fail("Call unavailable or sign-in expired");"deviceBusy"->fail("Answered on another device")
                else->fail("Room unavailable: "+m.optString("code"))
            }
            "ready","resumed"->{
                dialTone.stop()
                peerAway=false;Calls.update{it.copy(upgrade=m.optBoolean("upgrade"),peer=m.optString("peer"))}
                if(m.getString("type")=="ready"){makePeer(m);return}
                val l=link
                if(l==null||!l.negotiated||pair!=m.getString("pair")){pair=m.getString("pair");rebuild();return}
                if(l.up)tellCamera() else recovery.networkChanged(now())
                repair()
            }
            "away"->if(m.optString("pair")==pair)peerAway=true
            "left"->if(m.optString("pair")==pair){closePeer();recovery.reset();interrupted=false;Calls.update{it.copy(status=waiting(),started=0,canInvite=room.isEmpty())}}
            "promoted"->{promoting?.invoke(null);promoting=null;becomeGroup(m)}
            "promoteError"->{promoting?.invoke(m.optString("error").ifBlank{"Could not add people. Try again."});promoting=null}
            else->{
                val l=link?:return
                if(m.optString("pair")!=pair)return
                when(m.getString("type")){
                    "restart"->if(m.optBoolean("offer"))l.offer(restart=true) else recovery.underway(now())
                    "offer","answer"->l.accept(m.getString("type"),m.getJSONObject("sdp"))
                    "ice"->l.candidate(m.getJSONObject("candidate"))
                    "media"->{
                        val camera=m.optBoolean("camera")
                        if(Calls.state.value.remoteCamera!=camera)syncTracker.reset()
                        // iPhones only keep sound and picture together at up to 30 pictures a second.
                        if(m.optBoolean("syncSafe")&&!peerSyncSafe){peerSyncSafe=true;media.floor=1;media.adapt(false);show();cap()}
                        Calls.update{it.copy(remoteCamera=camera)}
                    }
                }
            }
        }
    }

    // --- The connection to the other person
    private fun makePeer(m:JSONObject){
        closePeer();pair=m.getString("pair")
        val usable=if(m.optBoolean("direct"))servers.filter{it.urls.any{u->u.startsWith("stun:")}} else servers
        val l=runCatching{PeerLink(media,usable,pair,this,audioRate())}.getOrElse{fail("Could not start the call on this phone");return}
        link=l;recovery.begin(now())
        if(m.optBoolean("offer")){l.addPicture();l.openPointer();l.offer()}
        Calls.update{it.copy(status=if(it.started>0)"Reconnecting…" else "Connecting…",canInvite=false)}
    }
    private fun audioRate()=Preferences.quality(context,Preferences.wifi(context)).audioRate
    fun point(p:CameraPoint):Boolean{
        val state=Calls.state.value
        if(!state.connected||!state.remoteCamera)return false
        if(link?.sendPointer(p)!=true)return false
        CallPointer.flash(p,false);return true
    }
    override fun pointer(link:PeerLink,point:CameraPoint){
        if(link===this.link&&Calls.state.value.camera)CallPointer.flash(point,true)
    }
    override fun candidate(link:PeerLink,candidate:JSONObject){if(link===this.link)send("ice","pair" to pair,"candidate" to candidate)}
    override fun description(link:PeerLink,type:String,sdp:JSONObject){if(link===this.link){send(type,"pair" to pair,"sdp" to sdp);cap()}}
    override fun picture(link:PeerLink){if(link===this.link)Calls.update{it.copy(remote=link.remote)}}
    override fun stuck(link:PeerLink){if(link===this.link)rebuild()}
    override fun state(link:PeerLink){
        if(link!==this.link)return
        if(link.up){
            recovery.healthy();lostSince=0
            val back=interrupted;interrupted=false
            Calls.update{it.copy(connected=true,status=if(back)"Connection restored" else "Connected",started=if(it.started==0L)System.currentTimeMillis() else it.started)}
            if(back)main.postDelayed({Calls.update{if(it.status=="Connection restored")it.copy(status="Connected") else it}},2_500)
            tellCamera();cap()
        }else{
            interrupted=Calls.state.value.started>0
            recovery.broken(now(),link.failed)
            Calls.update{it.copy(connected=false,status=if(interrupted)"Reconnecting…" else "Connecting…")}
            repair()
        }
    }
    private fun rebuild(){pair?.let{send("restart","pair" to it)}}
    /** Asked once a second, and at once when something changes. */
    private fun repair(){
        if(stopped||link==null)return
        when(recovery.step(now(),roomReady&&!probing&&!peerAway&&pair!=null)){
            RecoveryPolicy.Step.WAIT->{}
            RecoveryPolicy.Step.RESTART->if(link?.negotiated==true)send("restart","pair" to pair,"ice" to true) else rebuild()
            RecoveryPolicy.Step.REBUILD->rebuild()
            RecoveryPolicy.Step.LOST->{
                if(room.isNotEmpty())fail(if(Calls.state.value.started>0)"Connection lost" else "Could not connect")
                // The private room stays open: start over and wait there.
                else{closePeer();recovery.reset();interrupted=false;Calls.update{it.copy(status="Reconnecting…",started=0)};dropped(socket)}
            }
        }
    }
    private fun tellCamera(){send("media","pair" to pair,"camera" to (media.videoTrack!=null))}
    private fun cap(){val s=media.step;link?.cap(if(peerSyncSafe)minOf(s.rate,8_000_000) else s.rate,s.fps)}
    private fun closePeer(){
        CallPointer.clear()
        syncTracker.reset();audioBuffer.reset()
        // The screen lets go of the picture before the connection that owns it is destroyed.
        Calls.update{it.copy(remote=null,remoteCamera=false,connected=false,metrics="",avSync="",audioDiagnostics=media.echoLabel)}
        link?.close();link=null;pair=null
    }

    private val tick=object:Runnable{
        override fun run(){
            if(stopped)return
            val now=now();ticks++
            repair();if(stopped)return
            if(socket==null&&link?.up!=true){
                if(lostSince==0L)lostSince=now
                if(now-lostSince>60_000){fail("Connection lost. Please call again.");return}
            }else lostSince=0
            if(roomReady){
                if(now-lastPong>50_000)dropped(socket)
                else if(now-pingAt>=20_000){pingAt=now;send("ping")}
            }
            val camera=media.videoTrack!=null
            if(details&&ticks%2==0||camera&&ticks%4==0)measure()
            else if(!camera&&!details)media.load.reset()
            main.postDelayed(this,1_000)
        }
    }
    private fun measure(){
        val l=link?:return
        l.stats{report->
            if(stopped||l!==link)return@stats
            val all=report.values
            fun kind(type:String,kind:String)=all.firstOrNull{it.type==type&&(it.members["kind"]==kind||it.members["mediaType"]==kind)}
            val video=kind("outbound-rtp","video")
            if(media.videoTrack!=null&&ticks%4==0&&media.adapt(media.load.busy(video?.members,kind("media-source","video")?.members)))cap()
            if(!details)return@stats
            val selected=all.firstOrNull{it.type=="transport"}?.members?.get("selectedCandidatePairId") as? String
            val chosen=selected?.let{report[it]}?:all.firstOrNull{it.type=="candidate-pair"&&it.members["nominated"]==true&&it.members["state"]=="succeeded"}
            val rtt=(chosen?.members?.get("currentRoundTripTime") as? Number)?.toDouble()
            val ends=listOf("localCandidateId","remoteCandidateId").map{key->(chosen?.members?.get(key) as? String)?.let{report[it]}?.members}
            val path=if(ends.any{it?.get("candidateType")=="relay"})"Relay" else "Direct"
            val fps=video?.members?.get("framesPerSecond");val w=video?.members?.get("frameWidth");val h=video?.members?.get("frameHeight")
            // Says why the picture is small: a narrow network is not the same as a warm phone.
            val narrow=video?.members?.get("qualityLimitationReason")=="bandwidth"
            val audioIn=kind("inbound-rtp","audio");val videoIn=kind("inbound-rtp","video")
            val sync=if(Calls.state.value.remoteCamera)syncTracker.sample(audioIn?.id,videoIn?.id,audioIn?.members,videoIn?.members) else {syncTracker.reset();null}
            val buffer=audioBuffer.sample(audioIn?.id,audioIn?.members)
            Calls.update{it.copy(audioDiagnostics=media.echoLabel+(buffer?.let{" · RX buffer $it ms"}?:""),
                metrics=if(rtt==null)"" else "$path · RTT ${(rtt*1000).toInt()} ms"+(if(fps!=null&&w!=null&&h!=null)" · ${w}×$h · $fps FPS" else "")+if(narrow)" · limited by the network" else "",
                avSync=if(it.remoteCamera)avSyncLabel(sync) else "")}
        }
    }

    // --- What the person can do
    fun mute()=media.mute()
    fun route(id:Int)=media.audio.choose(id)
    fun invite(){if(Calls.state.value.canInvite)send("invite")}
    fun flip()=media.flip()
    fun toggleCamera(){
        if(media.videoTrack!=null){cameraOff();return}
        if(media.openCamera()){link?.camera();cap();tellCamera()}
        show()
    }
    private fun cameraOff(){media.closeCamera{link?.camera()};tellCamera()}
    /** Adds contacts to this call. [done] gets null, or a sentence that says why it did not work. */
    internal fun promote(ids:List<String>,done:(String?)->Unit){
        if(promoting!=null)return
        if(!roomReady||link?.up!=true){done("Wait until you are both connected.");return}
        promoting=done
        val state=Calls.state.value
        send("promote","ids" to JSONArray(ids),"video" to (state.camera||state.remoteCamera))
        main.postDelayed({if(promoting===done){promoting=null;done("Could not add people. Try again.")}},15_000)
    }
    /** The call goes on as a group with the same id. [m] is missing when this phone found out by itself. */
    private fun becomeGroup(m:JSONObject?){
        if(stopped)return
        val state=Calls.state.value
        val l=link?.takeIf{it.negotiated};if(l==null)closePeer()
        val video=if(m!=null)m.optBoolean("video") else state.camera||state.remoteCamera
        val token=password
        link=null;CallPointer.clear();leaveSignaling(false)
        media.onChange={};media.onCameraLost={}
        onGroup(Handoff(media,l,token,room,video,state.started,state.remoteCamera,m?.optJSONObject("self"),m?.optJSONObject("peer")))
    }
    private fun leaveSignaling(notify:Boolean){
        dialTone.stop()
        stopped=true
        val reachable=roomReady&&!probing
        if(notify)send("leave")
        // Without a working socket the hang-up still has to reach the other person.
        if(notify&&!reachable&&room.isNotEmpty()){val id=room;val token=password;CoroutineScope(Dispatchers.IO).launch{runCatching{AccountApi.request("calls/end",token,JSONObject().put("id",id))}}}
        main.removeCallbacksAndMessages(null);scope.cancel();network.stop()
        socket?.close(1000,"left");socket=null;gate.reset();promoting=null;password=""
        client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
    }
    private fun endReason(reason:String){
        if(room.isNotBlank()&&QuickReplies.receive(room,contactName,reason))fail("Call declined") else fail(endedText(reason))
    }
    private fun fail(message:String){if(stopped)return;stop(message);ended()}
    fun stop(message:String="Call ended"){
        if(stopped)return
        leaveSignaling(true)
        media.onChange={};Calls.update{it.copy(local=null,camera=false)}
        media.closeCamera{link?.camera()};closePeer();media.release()
        Calls.state.value=CallState(status=message)
    }
}
