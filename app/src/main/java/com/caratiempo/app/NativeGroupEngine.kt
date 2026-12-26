package com.caratiempo.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.*
import org.json.JSONObject
import org.webrtc.PeerConnection
import org.webrtc.VideoTrack
import java.util.UUID
import java.util.concurrent.TimeUnit

/** [state] is empty while someone can be heard, otherwise "Joining…" or "Reconnecting…". */
internal data class GroupTile(val id:String,val name:String,val track:VideoTrack?=null,val camera:Boolean=false,val local:Boolean=false,val state:String="")
internal data class NativeGroupState(val room:String="",val status:String="Connecting…",val video:Boolean=false,val muted:Boolean=false,val camera:Boolean=false,val front:Boolean=true,val switching:Boolean=false,
    val tiles:List<GroupTile> = emptyList(),val speaker:String="",val routes:List<Pair<Int,String>> = emptyList(),val route:String="",val routeKind:RouteKind=RouteKind.SPEAKER,
    val started:Long=0,val free:Int=0,val present:Set<String> = emptySet(),val notice:String="",val cooling:Boolean=false,
    /** This group grew out of a private call and stays on the screen where that call was. */
    val adopted:Boolean=false)
internal object NativeGroups {
    val state=MutableStateFlow(NativeGroupState())
    var engine:NativeGroupEngine?=null
    /** Who is talking is only measured while someone can see it. */
    var visible=false
    fun update(f:(NativeGroupState)->NativeGroupState){state.value=f(state.value)}
}

/**
 * One microphone and one camera, and one direct connection to each other person; no server carries media.
 *
 * Every connection has a session id. Losing the signaling socket never closes a connection: when a phone comes
 * back it says which session it still holds, and both carry on with it. Of two people, the one with the smaller id
 * makes the offers for repairs, so two repairs never collide. Same rules as the website (group-call.js).
 */
internal class NativeGroupEngine(private val context:Context,private val token:String,private val room:String,private var video:Boolean,systemId:String,
    private val media:CallMedia=CallMedia(context),private val ended:()->Unit):PeerLink.Owner{
    private class Peer(val id:String,var name:String){
        var v=1
        var link:PeerLink?=null
        var session:String?=null
        var camera=false
        var wasUp=false
        /** Their signaling is gone; the sound may still be fine. */
        var away=false
        var restartedAt=Long.MIN_VALUE/2
        var offeredOn:WebSocket?=null
        val early=mutableListOf<JSONObject>()
        val recovery=RecoveryPolicy()
        val up get()=link?.up==true
        val negotiated get()=link?.negotiated==true
    }
    private val main=Handler(Looper.getMainLooper())
    private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).build()
    private val device=Preferences.device(context)
    private val network=NetworkWatch(context,::networkChanged)
    private val peers=linkedMapOf<String,Peer>()
    private val levels=mutableMapOf<String,Double>()
    private var members=emptyList<Member>()
    private var servers=listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
    private var ws:WebSocket?=null
    private var ready=false
    private var probing=false
    private var stopped=false
    private var attempt=0
    private var self=""
    private var selfName="You"
    private var lastPong=0L
    private var pingAt=0L
    private var reported=false
    private var started=0L
    private var note=""
    private var noteUntil=0L
    private var aloneSince=0L
    private var lostSince=0L
    private var ticks=0
    /** The private call became a group while this phone was away: we learn who the other person is when we join. */
    private var orphan:Handoff?=null
    private fun now()=SystemClock.elapsedRealtime()

    init{media.audio.systemId=systemId;media.floor=maxOf(media.floor,2)}
    fun start(){
        begin()
        media.audio.start()
        if(video&&context.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)media.openCamera()
        run()
    }
    /** From a private call: keep its connection, microphone, camera, sound route and clock. */
    fun adopt(h:Handoff){
        begin(true);started=h.started
        val me=h.self;val other=h.peer
        if(me!=null&&other!=null){
            self=me.getString("id");selfName=personName(me)+" (you)"
            if(h.link!=null)adoptPeer(other.getString("id"),personName(other),h)
        }else if(h.link!=null)orphan=h
        run()
    }
    private fun begin(adopted:Boolean=false){
        NativeGroups.state.value=NativeGroupState(room=room,video=video,adopted=adopted)
        media.onChange=::publish;media.onCameraLost=::cameraOff
    }
    private fun run(){media.adapt(false);tune();publish();network.start();connect();main.post(tick)}
    private fun adoptPeer(id:String,name:String,h:Handoff){
        val link=h.link?:return
        val p=Peer(id,name).also{it.v=2;it.link=link;it.session=link.session;it.camera=h.remoteCamera;it.wasUp=true}
        peers[id]=p;link.owner=this
        if(!link.up)p.recovery.broken(now(),link.failed)
    }

    // --- What is on screen
    private fun say(text:String,ms:Long=4_000){note=text;noteUntil=now()+ms;publish()}
    private fun publish(){
        if(stopped)return
        if(note.isNotEmpty()&&now()>noteUntil)note=""
        val list=peers.values
        val ringing=members.filter{it.ringing&&it.id!=self&&it.id !in peers}
        val broken=started>0&&(list.any{it.wasUp&&!it.up}||!ready&&list.none{it.up})
        val m=media
        NativeGroups.update{it.copy(
            status=GroupRules.status(broken,note,list.any{p->p.up},list.isNotEmpty(),ringing.map{r->r.name}),
            muted=m.muted,camera=m.videoTrack!=null,front=m.front,switching=m.switching,routes=m.audio.routes,route=m.audio.route,routeKind=m.audio.kind,notice=m.notice,cooling=m.cooling,
            started=started,free=GroupRules.free(members,peers.size),present=GroupRules.present(members,self)+peers.keys,
            tiles=listOf(GroupTile(self.ifBlank{"local"},selfName,m.videoTrack,m.videoTrack!=null,true))+list.map{p->
                GroupTile(p.id,p.name,p.link?.remote,p.camera&&p.link?.remote!=null,false,if(p.up)"" else if(p.wasUp)"Reconnecting…" else "Joining…")})}
    }
    private fun setMembers(list:List<Member>){
        val news=GroupRules.news(members,list);members=list
        if(news!=null)say(news) else publish()
    }

    // --- Signaling
    private fun send(type:String,vararg fields:Pair<String,Any?>){
        val j=JSONObject().put("type",type);fields.forEach{j.put(it.first,it.second)}
        if(type in setOf("join","ping","connected","leave"))j.put("token",token).put("deviceId",device)
        ws?.send(j.toString())
    }
    private val retry=Runnable{connect()}
    private fun connect(){
        if(stopped||ws!=null)return
        main.removeCallbacks(retry)
        val socket=client.newWebSocket(Request.Builder().url(BASE.replace("http","ws")+"/group-socket/"+room).build(),object:WebSocketListener(){
            private fun on(s:WebSocket,block:()->Unit){main.post{if(ws===s&&!stopped)block()}}
            override fun onOpen(webSocket:WebSocket,response:Response)=on(webSocket){send("join","v" to 2)}
            // One bad step is repaired by the recovery rules.
            override fun onMessage(webSocket:WebSocket,text:String)=on(webSocket){runCatching{receive(JSONObject(text))}}
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(1000,null);on(webSocket){dropped(webSocket)}}
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String)=on(webSocket){dropped(webSocket)}
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?)=on(webSocket){dropped(webSocket)}
        })
        ws=socket
        main.postDelayed({if(ws===socket&&!ready)dropped(socket)},12_000)
    }
    /** Only this socket is gone. The connections between people stay as they are. */
    private fun dropped(socket:WebSocket?){
        if(stopped||socket==null||ws!==socket)return
        ws=null;ready=false;probing=false;socket.cancel()
        main.removeCallbacks(retry);main.postDelayed(retry,signalDelay(attempt++));publish()
    }
    private fun networkChanged(){
        if(stopped)return
        val now=now();peers.values.forEach{it.recovery.networkChanged(now)};attempt=0
        val socket=ws
        if(socket==null){connect();return}
        if(!ready)return
        pingAt=now;probing=true;send("ping")
        main.postDelayed({if(ws===socket&&lastPong<now)dropped(socket)},3_000)
    }
    private fun report(){if(!reported&&ready&&started>0){reported=true;send("connected")}}
    private fun receive(m:JSONObject){
        when(m.getString("type")){
            "pong"->{lastPong=now();if(probing){probing=false;step()};return}
            "error"->{
                if(m.optString("code")=="expired"){dropped(ws);return}
                finish(false,when(m.optString("code")){"replaced","transferred"->"Call moved to another device";"deviceBusy"->"Answered on another device";"full"->"Group calls have room for four people";"ended"->"Call ended";else->"Group call unavailable"});return
            }
            "joined"->{joined(m);return}
            "roster"->{setMembers(m.optJSONArray("members").objects().map(::member));return}
            "peer"->{
                val o=m.getJSONObject("peer");val known=peers[o.getString("id")]
                val keep=known!=null&&known.v==2&&o.optInt("v",1)==2&&known.negotiated
                val p=ensure(o)?:return;p.away=false
                // They send the offer, or say which connection they still have.
                if(!keep){p.link?.close();p.link=null;p.session=null;p.recovery.begin(now())}
                publish();return
            }
            "left"->{peers[m.optString("id")]?.let{remove(it);say(it.name+" left",3_000)};return}
            "away"->{peers[m.optString("id")]?.away=true;return}
            "profile"->{val o=m.getJSONObject("peer");peers[o.optString("id")]?.name=personName(o);publish();return}
        }
        val p=peers[m.optString("from")]?:return
        p.away=false
        val session=m.optString("session").ifEmpty{null}
        val same=p.link!=null&&(p.v!=2||p.session==session)
        when(m.getString("type")){
            "media"->{p.camera=m.optBoolean("camera");publish()}
            "resume"->if(same){if(!p.up)p.recovery.networkChanged(now())} else send("renew","to" to p.id,"session" to session)
            "renew"->fresh(p)
            "restart"->if(same&&p.negotiated)restart(p) else fresh(p)
            "ice"->{val c=m.getJSONObject("candidate");if(same)p.link?.candidate(c) else if(p.link==null)p.early.add(c)}
            "answer"->if(same)p.link?.accept("answer",m.getJSONObject("sdp"))
            "offer"->{
                // Both offered at once: the smaller id leads, unless our own offer never reached the server.
                if(p.link?.offering==true&&elected(p)&&p.offeredOn===ws)return
                if(p.v!=2||!same)open(p,session)
                p.link?.accept("offer",m.getJSONObject("sdp"))
            }
        }
    }
    private fun joined(m:JSONObject){
        val me=m.getJSONObject("self");self=me.getString("id");selfName=personName(me)+" (you)"
        ready=true;attempt=0;reported=false;lastPong=now();pingAt=lastPong
        video=video||m.optBoolean("video");NativeGroups.update{it.copy(video=video)}
        iceServers(m.optJSONArray("iceServers")).takeIf{it.isNotEmpty()}?.let{servers=it}
        val all=m.optJSONArray("members").objects().map(::member);setMembers(all)
        orphan?.let{h->
            orphan=null
            val other=all.firstOrNull{it.origin&&it.id!=self}
            if(other!=null)adoptPeer(other.id,other.name,h) else h.link?.close()
        }
        val here=m.optJSONArray("peers").objects()
        for(o in here){
            val known=peers[o.getString("id")];val p=ensure(o)?:continue
            p.away=false
            if(p.v==2&&known?.negotiated==true){send("resume","to" to p.id,"session" to p.session);if(p.up)send("media","to" to p.id,"camera" to (media.videoTrack!=null)) else p.recovery.networkChanged(now())}
            else fresh(p)
        }
        val ids=here.map{it.getString("id")}.toSet()
        for(p in peers.values.toList())if(p.id !in ids){if(p.v==2)p.away=true else remove(p)}
        report();publish()
    }

    // --- One connection per person
    private fun elected(p:Peer)=self<p.id
    private fun ensure(o:JSONObject):Peer?{
        val id=o.getString("id")
        if(id==self||id !in peers&&peers.size>=GroupRules.LIMIT-1)return null
        val p=peers.getOrPut(id){Peer(id,personName(o))}
        p.name=personName(o);p.v=o.optInt("v",1);aloneSince=0
        return p
    }
    private fun remove(p:Peer){
        peers.remove(p.id);levels.remove(p.id)
        // The screen lets go of the picture before the connection that owns it is destroyed.
        publish();p.link?.close();p.link=null;tune()
    }
    private fun open(p:Peer,session:String?){
        val old=p.link;p.link=null;if(old!=null){publish();old.close()}
        p.session=session;p.recovery.begin(now())
        p.link=runCatching{PeerLink(media,servers,session,this,96_000)}.getOrNull()?.also{l->p.early.forEach(l::candidate)}
        p.early.clear()
    }
    private fun fresh(p:Peer){
        open(p,if(p.v==2)UUID.randomUUID().toString() else null)
        val l=p.link?:return
        // Older apps only expect a picture line in video calls.
        if(p.v==2||video)l.addPicture()
        p.offeredOn=ws;l.offer();publish()
    }
    private fun restart(p:Peer){if(now()-p.restartedAt<3_000)return;p.restartedAt=now();p.offeredOn=ws;p.link?.offer(restart=true)}
    private fun rebuild(p:Peer){if(p.v!=2)dropped(ws) else if(elected(p))fresh(p) else send("renew","to" to p.id,"session" to (p.session?:UUID.randomUUID().toString()))}
    private fun of(link:PeerLink)=peers.values.firstOrNull{it.link===link}
    override fun candidate(link:PeerLink,candidate:JSONObject){of(link)?.let{send("ice","to" to it.id,"session" to it.session,"candidate" to candidate)}}
    override fun description(link:PeerLink,type:String,sdp:JSONObject){of(link)?.let{send(type,"to" to it.id,"session" to it.session,"sdp" to sdp);tune()}}
    override fun picture(link:PeerLink)=publish()
    override fun stuck(link:PeerLink){of(link)?.let(::rebuild)}
    override fun state(link:PeerLink){
        val p=of(link)?:return
        if(link.up){
            val back=p.wasUp&&p.recovery.healthy();p.recovery.healthy();p.wasUp=true
            if(started==0L)started=System.currentTimeMillis()
            lostSince=0;report();send("media","to" to p.id,"camera" to (media.videoTrack!=null));tune()
            if(back&&peers.values.none{it.wasUp&&!it.up}){say("Connection restored",2_500);return}
        }else{p.recovery.broken(now(),link.failed);if(link.failed)step()}
        publish()
    }
    private fun tune(){for(p in peers.values)p.link?.cap(GroupRules.rate(peers.size,media.step),media.step.fps)}
    /** Asked once a second, and at once when something changes. */
    private fun step(){
        if(stopped)return
        val now=now()
        for(p in peers.values.toList())when(p.recovery.step(now,ready&&!probing&&!p.away)){
            RecoveryPolicy.Step.WAIT->{}
            // An older app only knows how to start over, which it does when we join again.
            RecoveryPolicy.Step.RESTART->if(p.v!=2||!p.negotiated)rebuild(p) else if(elected(p))restart(p) else send("restart","to" to p.id,"session" to p.session)
            RecoveryPolicy.Step.REBUILD->rebuild(p)
            RecoveryPolicy.Step.LOST->{remove(p);say(p.name+" lost the connection")}
        }
        if(ready&&peers.isEmpty()&&members.none{it.ringing&&it.id!=self}){
            if(aloneSince==0L)aloneSince=now
            if(now-aloneSince>15_000){finish(message="Call ended");return}
        }else aloneSince=0
        if(!ready&&peers.values.none{it.up}){
            if(lostSince==0L)lostSince=now
            if(now-lostSince>60_000){finish(message="Connection lost");return}
        }else lostSince=0
        if(ready){
            if(now-lastPong>60_000)dropped(ws)
            else if(now-pingAt>=25_000){pingAt=now;send("ping")}
        }
    }
    private val tick=object:Runnable{
        override fun run(){
            if(stopped)return
            step();if(stopped)return
            ticks++
            if(note.isNotEmpty())publish()
            measure()
            main.postDelayed(this,1_000)
        }
    }
    private fun measure(){
        val load=media.videoTrack!=null&&ticks%4==0
        val first=peers.values.firstOrNull{it.up}
        if(!NativeGroups.visible&&!load)return
        for(p in peers.values.toList()){
            if(!p.up||!NativeGroups.visible&&p!==first)continue
            val link=p.link?:continue
            link.stats{report->
                if(stopped||p.link!==link)return@stats
                fun kind(type:String,kind:String)=report.values.firstOrNull{it.type==type&&(it.members["kind"]==kind||it.members["mediaType"]==kind)}?.members
                if(load&&p===first&&media.adapt(media.load.busy(kind("outbound-rtp","video"),kind("media-source","video"))))tune()
                levels[p.id]=(kind("inbound-rtp","audio")?.get("audioLevel") as? Number)?.toDouble()?:0.0
                if(self.isNotEmpty())levels[self]=if(media.muted)0.0 else (kind("media-source","audio")?.get("audioLevel") as? Number)?.toDouble()?:0.0
                val loudest=levels.maxByOrNull{it.value}
                NativeGroups.update{it.copy(speaker=if((loudest?.value?:0.0)>.015)loudest?.key.orEmpty() else "")}
            }
        }
    }

    // --- What the person can do
    fun mute()=media.mute()
    fun route(id:Int)=media.audio.choose(id)
    fun flip()=media.flip()
    fun toggleCamera(){
        if(media.videoTrack!=null){cameraOff();return}
        if(media.openCamera()){peers.values.forEach{it.link?.camera()};tune();tellCamera()}
        publish()
    }
    private fun cameraOff(){media.closeCamera{peers.values.forEach{it.link?.camera()}};tellCamera()}
    private fun tellCamera(){peers.values.forEach{send("media","to" to it.id,"camera" to (media.videoTrack!=null))}}
    fun finish(notify:Boolean=true,message:String="Call ended"){
        if(stopped)return
        stopped=true;main.removeCallbacksAndMessages(null);network.stop()
        if(notify){
            send("leave")
            CoroutineScope(Dispatchers.IO).launch{runCatching{AccountApi.request("calls/end",token,JSONObject().put("id",room))}}
        }
        ws?.close(1000,"left");ws=null
        // The screen lets go of every picture first.
        NativeGroups.state.value=NativeGroupState(status=message)
        media.onChange={};media.closeCamera{peers.values.forEach{it.link?.camera()}}
        peers.values.forEach{it.link?.close()};peers.clear();orphan?.link?.close();orphan=null
        media.release();client.dispatcher.executorService.shutdown();client.connectionPool.evictAll()
        Calls.update{if(it.active)it else it.copy(status=message)}
        ended()
    }
}