package com.caratiempo.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class LastCall(val video:Boolean,val outgoing:Boolean,val status:String,val created:Long){val missed get()=!outgoing&&status=="missed"}
/** [photo] is the version of the picture to show; [photoMine] means this person chose it for the contact. */
internal data class Person(val id:String,val username:String,val status:String,val outgoing:Boolean=false,val alias:String="",val photo:String="",val photoMine:Boolean=false,val last:LastCall?=null){
    val label get()=alias.ifBlank{displayName(username)}
}
internal data class Device(val id:String,val name:String,val platform:String,val current:Boolean)

/** Everything the screens know about the signed-in account. Drawing code never talks to the server directly. */
internal class AccountState(private val context:Context,private val scope:CoroutineScope){
    var token by mutableStateOf(SecretStore.read(context,"account_session"));private set
    var username by mutableStateOf("");private set
    var alias by mutableStateOf("");private set
    var userId by mutableStateOf("");private set
    var photo by mutableStateOf("");private set
    val photos=PhotoStore(context){token}
    var people by mutableStateOf(emptyList<Person>());private set
    var results by mutableStateOf(emptyList<Person>());private set
    var devices by mutableStateOf(emptyList<Device>());private set
    var busy by mutableStateOf(false);private set
    var message by mutableStateOf("")
    /** Call history. It follows the account, so signing in again brings it back. */
    val recents=RecentsState(scope,{token},::handle)

    private fun clear(){
        SecretStore.clear(context,"account_session");IncomingCalls.clear(context);recents.reset();token="";photos.clear();username="";alias="";userId="";photo="";people=emptyList();results=emptyList();devices=emptyList()
    }
    private fun handle(e:Exception){
        if(e is AccountError&&e.status==401&&token.isNotEmpty())clear()
        message=if(e is AccountError)e.message.orEmpty() else "Could not reach the account server. Try again."
    }
    private fun action(block:suspend ()->Unit){
        if(busy)return
        busy=true;message=""
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}finally{busy=false}
        }
    }
    private fun person(o:JSONObject)=Person(o.getString("id"),o.getString("username"),o.optString("status"),o.optBoolean("outgoing"),o.optString("displayName"),o.optString("photo"),o.optBoolean("photoMine"),
        o.optJSONObject("last")?.let{LastCall(it.optBoolean("video"),it.optBoolean("outgoing"),it.optString("status"),it.optLong("created"))})
    internal suspend fun refresh(credential:String){
        val me=AccountApi.request("me",credential)
        val f=AccountApi.request("friends",credential).optJSONArray("friends").objects().map(::person)
        val c=AccountApi.request("calls?groups=1",credential)
        val now=System.currentTimeMillis()
        val i=c.optJSONArray("calls").objects().map{Ringing(it.getString("id"),it.getString("username"),it.optInt("video")==1,now+RingRules.LIFE,group=it.optBoolean("group"),alias=it.optString("displayName"))}
        if(token==credential){username=me.getString("username");alias=me.optString("displayName");userId=me.optString("id");photo=me.optString("photo");people=f;showPhotos();recents.revision=c.optLong("history",-1);recents.missed=c.optInt("missed");IncomingCalls.sync(context,i)}
    }
    private fun showPhotos(){
        photos.versions=(people.associate{it.id to it.photo}+(userId to photo)).filterValues{it.isNotEmpty()}
        photos.keep(photos.versions.values.toSet())
    }
    /** An empty [id] is your own photo, which your contacts see. */
    fun setPhoto(id:String,uri:Uri)=action{
        val jpeg=photos.reduce(context,uri)
        try{AccountApi.request("photo"+if(id.isEmpty())"" else "?id=$id",token,jpeg=jpeg)}
        catch(e:AccountError){throw if(e.status==404||e.status==413)AccountError("Photos need the newest CaraTiempo website. Update it first.",e.status) else e}
        refresh(token)
    }
    fun removePhoto(id:String)=action{AccountApi.request("photo/remove",token,JSONObject().apply{if(id.isNotEmpty())put("id",id)});refresh(token)}
    /** The latest calls with one person, or null when they could not be read. */
    suspend fun callsWith(id:String):List<RecentCall>?=try{AccountApi.request("history?limit=4&peer=$id",token).optJSONArray("calls").objects().map(::recentCall).filter{it.person.id==id}}
        catch(e:CancellationException){throw e}catch(_:Exception){null}
    /** Runs until cancelled; call only while the app is visible and not in a call. */
    suspend fun poll(){
        val credential=token
        if(credential.isEmpty())return
        while(true){
            if(!busy)try{refresh(credential)}catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
            delay(12000)
        }
    }
    fun signIn(name:String,password:String,create:Boolean,fullName:String="",onDone:()->Unit)=action{
        val response=AccountApi.login(context,name,password,create,fullName)
        val credential=response.getString("token")
        SecretStore.save(context,credential,"account_session")
        token=credential;username=response.getJSONObject("user").getString("username");onDone();refresh(credential)
    }
    fun signOut()=action{AccountApi.request("logout",token,JSONObject());clear()}
    fun search(query:String)=action{
        results=AccountApi.request("search?username="+java.net.URLEncoder.encode(query.trim(),"UTF-8"),token).optJSONArray("users").objects().map(::person)
        if(results.isEmpty())message="No matching people found."
    }
    fun clearSearch(){results=emptyList();message=""}
    fun addFriend(person:Person)=action{
        AccountApi.request("friends/request",token,JSONObject().put("id",person.id));results=emptyList();refresh(token);message="Request sent to ${person.label}."
    }
    fun respond(person:Person,accept:Boolean)=action{
        AccountApi.request("friends/respond",token,JSONObject().put("id",person.id).put("action",if(accept)"accept" else "remove"));refresh(token)
    }
    fun call(person:Person,video:Boolean,onCall:(CallLaunch)->Unit)=action{
        val call=AccountApi.request("calls/create",token,JSONObject().put("id",person.id).put("video",video))
        onCall(CallLaunch(token,video,call.getString("id"),person.label))
    }
    fun groupCall(people:List<Person>,video:Boolean,onCall:(CallLaunch)->Unit)=action{
        val call=AccountApi.request("groups/create",token,JSONObject().put("ids",org.json.JSONArray(people.map{it.id})).put("video",video))
        onCall(CallLaunch(token,video,call.getString("id"),"Group call",true))
    }
    private suspend fun fetchDevices(){
        val current=Preferences.device(context)
        devices=AccountApi.request("devices",token).optJSONArray("devices").objects().map{Device(it.optString("id"),it.optString("name"),it.optString("platform"),it.optString("id")==current)}
    }
    fun loadDevices(){if(token.isNotEmpty())action{fetchDevices()}}
    fun removeDevice(device:Device)=action{AccountApi.request("devices/revoke",token,JSONObject().put("id",device.id));fetchDevices()}
}

