package com.caratiempo.app

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal data class CallLaunch(val credential:String,val video:Boolean,val room:String="",val name:String="Private Room",val group:Boolean=false)
internal class AccountError(message:String,val status:Int):Exception(message)
internal object AccountApi {
    private val client=OkHttpClient.Builder().callTimeout(20,TimeUnit.SECONDS).followRedirects(false).build()
    /** For questions asked while a phone is about to ring: a late answer is as good as none. */
    private val quick by lazy{client.newBuilder().callTimeout(5,TimeUnit.SECONDS).build()}
    /** A photo on a slow connection needs longer than a question. */
    private val slow by lazy{client.newBuilder().callTimeout(60,TimeUnit.SECONDS).build()}
    suspend fun photo(path:String,token:String):ByteArray=withContext(Dispatchers.IO){
        slow.newCall(Request.Builder().url(BASE+"/api/"+path).header("Authorization","Bearer "+token).build()).execute().use{
            if(!it.isSuccessful)throw AccountError("Photo unavailable",it.code)
            it.body?.bytes()?:throw AccountError("Photo unavailable",502)
        }
    }
    suspend fun request(path:String,token:String="",body:JSONObject?=null,hurry:Boolean=false,jpeg:ByteArray?=null):JSONObject=withContext(Dispatchers.IO){
        val r=Request.Builder().url(BASE+"/api/"+path)
        if(token.isNotEmpty())r.header("Authorization","Bearer "+token)
        if(jpeg!=null)r.post(jpeg.toRequestBody("image/jpeg".toMediaType()))
        else if(body!=null)r.post(body.toString().toRequestBody("application/json".toMediaType()))
        (if(jpeg!=null)slow else if(hurry)quick else client).newCall(r.build()).execute().use{
            val raw=it.body?.string().orEmpty()
            val data=runCatching{JSONObject(raw)}.getOrNull()
            if(!it.isSuccessful)throw AccountError(data?.optString("error")?.takeIf{m->m.isNotBlank()}?:"Account server unavailable (HTTP ${it.code})",it.code)
            data?:throw AccountError("Invalid account server response",502)
        }
    }
    suspend fun login(c:Context,name:String,password:String,create:Boolean,fullName:String="")=request(if(create)"register" else "login",body=JSONObject()
        .put("username",name).put("password",password).put("displayName",fullName).put("deviceId",Preferences.device(c))
        .put("deviceName",Build.MANUFACTURER+" "+Build.MODEL).put("platform","android"))
}
internal fun JSONArray?.objects():List<JSONObject> = if(this==null)emptyList() else (0 until length()).mapNotNull{optJSONObject(it)}
