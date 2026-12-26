package com.caratiempo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val OFFLINE="No connection. Check the TV's internet."

/** The signed-in account as the TV screens see it. */
internal class TvAccount(private val context:Context,private val scope:CoroutineScope){
    var token by mutableStateOf(SecretStore.read(context,"account_session"));private set
    val photos=PhotoStore(context){token}
    var me by mutableStateOf(Person("",""));private set
    var people by mutableStateOf(emptyList<Person>());private set
    var incoming by mutableStateOf(emptyList<Ringing>());private set
    var continuation by mutableStateOf<Ringing?>(null);private set
    var calls by mutableStateOf(emptyList<RecentCall>());private set
    var onlyMissed by mutableStateOf(false);private set
    var callsLoaded by mutableStateOf(false);private set
    var loaded by mutableStateOf(false);private set
    var busy by mutableStateOf(false);private set
    var message by mutableStateOf("")
    private var next=""
    private var history=-1L
    private var fetching:Job?=null
    private val handled=mutableSetOf<String>()

    private fun clear(){
        SecretStore.clear(context,"account_session");fetching?.cancel();token="";photos.clear()
        me=Person("","");people=emptyList();incoming=emptyList();continuation=null;calls=emptyList();onlyMissed=false;callsLoaded=false;loaded=false;next="";history=-1
    }
    private fun handle(e:Exception){
        if(e is AccountError&&e.status==401&&token.isNotEmpty())clear()
        message=if(e is AccountError||e is IllegalStateException)e.message.orEmpty() else OFFLINE
    }
    private fun action(block:suspend ()->Unit){
        if(busy)return
        busy=true;message=""
        scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}finally{busy=false}}
    }
    private suspend fun refreshPeople(credential:String){
        val mine=AccountApi.request("me",credential)
        val list=AccountApi.request("friends",credential).optJSONArray("friends").objects().map(::person)
        if(token!=credential)return
        me=Person(mine.optString("id"),mine.getString("username"),alias=mine.optString("displayName"),photo=mine.optString("photo"))
        people=list;loaded=true
        photos.keep((list.map{it.photo}+me.photo).toSet())
    }
    private suspend fun refreshCalls(credential:String):Boolean{
        val reply=AccountApi.request("calls",credential)
        val active=runCatching{AccountApi.request("calls/continuation",credential).optJSONObject("call")}.getOrNull()
        if(token!=credential)return false
        // This app has no video, so it only answers and continues voice calls.
        incoming=reply.optJSONArray("calls").objects().filter{it.optInt("video")==0}.map(::ringing).filter{it.id !in handled}.map{known(it)}
        continuation=active?.takeIf{!it.optBoolean("video")}?.let{known(ringing(it))}
        val revision=reply.optLong("history",-1);val changed=revision!=history;history=revision
        if(message==OFFLINE)message=""
        return changed
    }
    private fun known(call:Ringing)=people.firstOrNull{it.username==call.person.username}?.let{Ringing(call.id,it)}?:call
    /** Runs only while the app is on screen and not in a call. */
    suspend fun poll(){
        val credential=token
        if(credential.isEmpty())return
        var round=0
        while(true){
            try{
                if(round%6==0)refreshPeople(credential)
                if(refreshCalls(credential)||!callsLoaded){load();if(round%6!=0)refreshPeople(credential)}
            }catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
            round=if(loaded)round+1 else 0
            delay(5000)
        }
    }
    fun filter(missed:Boolean){if(onlyMissed!=missed){onlyMissed=missed;calls=emptyList();callsLoaded=false;load()}}
    private fun load()=fetch("")
    fun loadMore(){if(next.isNotEmpty()&&fetching?.isActive!=true)fetch(next)}
    private fun fetch(before:String){
        fetching?.cancel()
        fetching=scope.launch{
            val credential=token
            try{
                val page=AccountApi.request("history?limit=30"+(if(onlyMissed)"&filter=missed" else "")+(if(before.isEmpty())"" else "&before=$before"),credential)
                if(token!=credential)return@launch
                val fresh=page.optJSONArray("calls").objects().map(::recentCall)
                calls=if(before.isEmpty())fresh else (calls+fresh).distinctBy{it.id}
                next=if(page.isNull("next"))"" else page.optString("next");callsLoaded=true
            }catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
        }
    }
    /** The latest calls with one person, or null when they could not be read. */
    suspend fun callsWith(id:String):List<RecentCall>?=try{AccountApi.request("history?limit=4&peer=$id",token).optJSONArray("calls").objects().map(::recentCall).filter{it.person.id==id}}
        catch(e:CancellationException){throw e}catch(_:Exception){null}
    fun signIn(name:String,password:String)=action{
        val session=AccountApi.login(context,name,password,false).getString("token")
        check(SecretStore.save(context,session,"account_session")){"Could not save your sign-in safely."}
        token=session
    }
    fun signOut()=action{AccountApi.request("logout",token,JSONObject());clear()}
    fun respond(person:Person,accept:Boolean)=action{
        AccountApi.request("friends/respond",token,JSONObject().put("id",person.id).put("action",if(accept)"accept" else "remove"));refreshPeople(token)
    }
    fun decline(call:Ringing){
        handled+=call.id;incoming=incoming.filter{it.id!=call.id}
        val credential=token
        scope.launch{try{AccountApi.request("calls/end",credential,JSONObject().put("id",call.id))}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}}
    }
    /** The other device keeps the call until this one joins it. */
    fun take(call:Ringing,onReady:()->Unit)=action{AccountApi.request("calls/transfer",token,JSONObject().put("id",call.id));onReady()}
}
