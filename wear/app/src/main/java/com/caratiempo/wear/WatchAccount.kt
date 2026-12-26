package com.caratiempo.wear

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class Ringing(val id:String,val name:String,val username:String="")

/** The signed-in account as the watch screens see it. */
internal class WatchAccount(private val context:Context,private val scope:CoroutineScope){
    var token by mutableStateOf(SecretStore.read(context,"account_session"));private set
    val photos=PhotoStore(context){token}
    var username by mutableStateOf("");private set
    var contacts by mutableStateOf(QuickContacts.read(context));private set
    var incoming by mutableStateOf(emptyList<Ringing>());private set
    var continuation by mutableStateOf<Ringing?>(null);private set
    var loaded by mutableStateOf(false);private set
    var busy by mutableStateOf(false);private set
    var message by mutableStateOf("")
    private val handled=mutableSetOf<String>()

    private fun clear(){
        SecretStore.clear(context,"account_session");QuickContacts.save(context,emptyList())
        token="";photos.clear();username="";contacts=emptyList();incoming=emptyList();continuation=null;loaded=false
    }
    private fun handle(e:Exception){
        if(e is AccountError&&e.status==401&&token.isNotEmpty())clear()
        message=if(e is AccountError||e is IllegalStateException)e.message.orEmpty() else "No connection. Check Wi-Fi or your phone."
    }
    private fun action(block:suspend ()->Unit){
        if(busy)return
        busy=true;message=""
        scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}finally{busy=false}}
    }
    private suspend fun refresh(credential:String){
        val me=AccountApi.request("me",credential).getString("username")
        val people=AccountApi.request("friends",credential).optJSONArray("friends").objects().filter{it.optString("status")=="accepted"}.map{val user=it.getString("username");Contact(it.getString("id"),it.optString("displayName").ifBlank{user},user,it.optString("photo"))}
        // The watch has no camera, so it only answers voice calls.
        val calls=AccountApi.request("calls",credential).optJSONArray("calls").objects().filter{it.optInt("video")==0}.map{val user=it.getString("username");Ringing(it.getString("id"),it.optString("displayName").ifBlank{user},user)}
        val active=runCatching{AccountApi.request("calls/continuation",credential).optJSONObject("call")}.getOrNull()
        if(token==credential){
            continuation=active?.takeIf{!it.optBoolean("video")}?.let{Ringing(it.getString("id"),it.optString("displayName").ifBlank{it.optString("username")},it.optString("username"))}
            username=me;incoming=calls.filter{it.id !in handled};loaded=true
            if(people!=contacts){contacts=people;QuickContacts.save(context,people)}
            photos.keep(people.map{it.photo}.toSet())
            if(message.startsWith("No connection"))message=""
        }
    }
    /** Runs only while the app is on screen and not in a call. */
    suspend fun poll(){
        val credential=token
        if(credential.isEmpty())return
        while(true){
            if(!busy)try{refresh(credential)}catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
            delay(8000)
        }
    }
    fun signIn(name:String,password:String)=action{
        val session=AccountApi.login(context,name,password,false).getString("token")
        if(!SecretStore.save(context,session,"account_session"))throw IllegalStateException("Could not save your sign-in safely.")
        token=session;refresh(session)
    }
    fun signOut()=action{AccountApi.request("logout",token,JSONObject());clear()}
    fun take(call:Ringing){handled+=call.id;incoming=incoming.filter{it.id!=call.id}}
    fun decline(call:Ringing){
        take(call)
        val credential=token
        scope.launch{try{AccountApi.request("calls/end",credential,JSONObject().put("id",call.id))}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}}
    }
}

/** Names for the quick-call tile. The key stops other apps from starting calls through the tile's shortcut. */
internal object QuickContacts{
    private fun prefs(c:Context)=c.getSharedPreferences("quick-contacts",Context.MODE_PRIVATE)
    fun read(c:Context):List<Contact> = runCatching{JSONArray(prefs(c).getString("list","[]")).objects().map{Contact(it.getString("id"),it.getString("name"),it.optString("username"),it.optString("photo"))}}.getOrDefault(emptyList())
    fun save(c:Context,list:List<Contact>){
        prefs(c).edit().putString("list",JSONArray(list.map{JSONObject().put("id",it.id).put("name",it.name).put("username",it.username).put("photo",it.photo)}).toString()).apply()
        runCatching{androidx.wear.tiles.TileService.getUpdater(c).requestUpdate(CallTile::class.java)}
    }
    fun key(c:Context):String=prefs(c).getString("key",null)?:UUID.randomUUID().toString().also{prefs(c).edit().putString("key",it).apply()}
}
