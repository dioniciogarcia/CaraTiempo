package com.caratiempo.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class Person(val id:String,val username:String,val status:String,val outgoing:Boolean=false)
internal data class Ringing(val id:String,val username:String,val video:Boolean)
internal data class Device(val id:String,val name:String,val platform:String,val current:Boolean)

/** Everything the screens know about the signed-in account. Drawing code never talks to the server directly. */
internal class AccountState(private val context:Context,private val scope:CoroutineScope){
    var token by mutableStateOf(SecretStore.read(context,"account_session"));private set
    var username by mutableStateOf("");private set
    var people by mutableStateOf(emptyList<Person>());private set
    var results by mutableStateOf(emptyList<Person>());private set
    var incoming by mutableStateOf(emptyList<Ringing>());private set
    var devices by mutableStateOf(emptyList<Device>());private set
    var busy by mutableStateOf(false);private set
    var message by mutableStateOf("")
    private val answered=mutableSetOf<String>()

    fun wasAnswered(id:String)=id in answered
    private fun clear(){
        SecretStore.clear(context,"account_session");CallNotifications.clear(context);token="";username="";people=emptyList();results=emptyList();incoming=emptyList();devices=emptyList()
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
    private fun person(o:JSONObject)=Person(o.getString("id"),o.getString("username"),o.optString("status"),o.optBoolean("outgoing"))
    internal suspend fun refresh(credential:String){
        val me=AccountApi.request("me",credential)
        val f=AccountApi.request("friends",credential).optJSONArray("friends").objects().map(::person)
        val i=AccountApi.request("calls",credential).optJSONArray("calls").objects().map{Ringing(it.getString("id"),it.getString("username"),it.optInt("video")==1)}
        if(token==credential){username=me.getString("username");people=f;incoming=i.filter{it.id !in answered}}
    }
    /** Runs until cancelled; call only while the app is visible and not in a call. */
    suspend fun poll(){
        val credential=token
        if(credential.isEmpty())return
        while(true){
            if(!busy)try{refresh(credential)}catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
            delay(12000)
        }
    }
    fun signIn(name:String,password:String,create:Boolean,onDone:()->Unit)=action{
        val response=AccountApi.login(context,name,password,create)
        val credential=response.getString("token")
        SecretStore.save(context,credential,"account_session")
        token=credential;username=response.getJSONObject("user").getString("username");onDone();refresh(credential)
    }
    fun signOut()=action{AccountApi.request("logout",token,JSONObject());clear()}
    fun search(query:String)=action{
        results=AccountApi.request("search?username="+java.net.URLEncoder.encode(query.trim(),"UTF-8"),token).optJSONArray("users").objects().map(::person)
        if(results.isEmpty())message="No one has that exact username."
    }
    fun clearSearch(){results=emptyList();message=""}
    fun addFriend(person:Person)=action{
        AccountApi.request("friends/request",token,JSONObject().put("id",person.id));results=emptyList();refresh(token);message="Request sent to ${displayName(person.username)}."
    }
    fun respond(person:Person,accept:Boolean)=action{
        AccountApi.request("friends/respond",token,JSONObject().put("id",person.id).put("action",if(accept)"accept" else "remove"));refresh(token)
    }
    fun call(person:Person,video:Boolean,onCall:(CallLaunch)->Unit)=action{
        val call=AccountApi.request("calls/create",token,JSONObject().put("id",person.id).put("video",video))
        onCall(CallLaunch(token,video,call.getString("id"),person.username))
    }
    fun join(call:Ringing,onCall:(CallLaunch)->Unit){
        if(busy)return
        CallNotifications.cancel(context,call.id);answered+=call.id;incoming=incoming.filter{it.id!=call.id}
        onCall(CallLaunch(token,call.video,call.id,call.username))
    }
    fun decline(call:Ringing){
        // Hide the screen at once, and keep it hidden even if the server is slow.
        CallNotifications.cancel(context,call.id);answered+=call.id;incoming=incoming.filter{it.id!=call.id}
        val credential=token
        scope.launch{
            try{AccountApi.request("calls/end",credential,JSONObject().put("id",call.id))}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}
        }
    }
    private suspend fun fetchDevices(){
        val current=Preferences.device(context)
        devices=AccountApi.request("devices",token).optJSONArray("devices").objects().map{Device(it.optString("id"),it.optString("name"),it.optString("platform"),it.optString("id")==current)}
    }
    fun loadDevices(){if(token.isNotEmpty())action{fetchDevices()}}
    fun removeDevice(device:Device)=action{AccountApi.request("devices/revoke",token,JSONObject().put("id",device.id));fetchDevices()}
}

