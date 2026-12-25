package com.caratiempo.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal data class UpdateRelease(val tag:String,val url:String,val size:Long,val digest:String,val notes:List<String> = emptyList()){
    val version get()=tag.removePrefix("v")
}
/** A problem the person can read and act on. */
internal class UpdateProblem(message:String):IOException(message)

internal object AppUpdater {
    private const val REPO="dioniciogarcia/CaraTiempo"
    private val client=OkHttpClient.Builder().followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).build()
    @Volatile private var transfer:Call?=null
    private fun request(url:String)=Request.Builder().url(url).header("User-Agent","CaraTiempo/"+BuildConfig.VERSION_NAME)

    suspend fun check(installed:String=BuildConfig.VERSION_NAME):UpdateRelease?=withContext(Dispatchers.IO){
        val release=client.newCall(request("https://api.github.com/repos/$REPO/releases/latest").build()).execute().use{response->
            when(response.code){
                404->return@withContext null
                403,429->throw UpdateProblem("GitHub is busy right now. Try again in a few minutes.")
            }
            if(!response.isSuccessful)throw UpdateProblem("GitHub is not answering (error ${response.code}). Try again later.")
            parse(JSONObject(response.body?.string()?:throw UpdateProblem("GitHub sent an empty answer. Try again.")),installed)
        }?:return@withContext null
        // Notes are a nice extra; an update never fails because of them.
        val notes=runCatching{client.newCall(request("https://raw.githubusercontent.com/$REPO/${release.tag}/RELEASE_NOTES.md").build()).execute().use{
            if(it.isSuccessful)UpdateRules.notes(it.body?.source()?.let{s->s.request(20_000);s.buffer.snapshot().utf8()}.orEmpty(),release.tag) else emptyList()
        }}.getOrDefault(emptyList())
        release.copy(notes=notes)
    }
    fun parse(json:JSONObject,installed:String):UpdateRelease?{
        val tag=json.getString("tag_name")
        if(!UpdateRules.newer(tag,installed))return null
        val expected=UpdateRules.expectedUrl(tag)
        val assets=json.getJSONArray("assets")
        for(i in 0 until assets.length()){
            val asset=assets.getJSONObject(i)
            if(asset.getString("name")!="CaraTiempo-$tag.apk")continue
            val url=asset.getString("browser_download_url")
            val digest=asset.optString("digest").removePrefix("sha256:")
            val size=asset.getLong("size")
            if(url!=expected||!UpdateRules.validDigest(digest)||size !in 1L..200_000_000L)throw UpdateProblem("This update can't be checked for safety, so it was not downloaded.")
            return UpdateRelease(tag,url,size,digest)
        }
        throw UpdateProblem("The new version is still being prepared. Try again in a few minutes.")
    }
    private fun hash(bytes:ByteArray)=hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it)}
    @Suppress("DEPRECATION")
    fun verify(context:Context,file:File,release:UpdateRelease){
        val pm=context.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(context.packageName,flags)
        val archive=pm.getPackageArchiveInfo(file.absolutePath,flags)?:throw UpdateProblem("The downloaded file is damaged. Try again.")
        val current=installed.signingInfo?.apkContentsSigners?.map{hash(it.toByteArray())}?.toSet().orEmpty()
        val incoming=archive.signingInfo?.apkContentsSigners?.map{hash(it.toByteArray())}?.toSet().orEmpty()
        if(!UpdateRules.allowArchive(installed.packageName,archive.packageName,installed.longVersionCode,archive.longVersionCode,current,incoming)||
            archive.versionName!=release.version)
            throw UpdateProblem("This update was not signed by the same developer as your app, so it can't be installed over it.")
    }
    private fun folder(context:Context)=File(context.cacheDir,"updates").apply{mkdirs()}
    /** A finished download from earlier, if it is still there. */
    fun finished(context:Context,release:UpdateRelease)=File(folder(context),"CaraTiempo-${release.tag}.apk").takeIf{it.length()==release.size}
    fun clean(context:Context,keep:UpdateRelease?){folder(context).listFiles()?.forEach{if(keep==null||!it.name.startsWith("CaraTiempo-${keep.tag}."))it.delete()}}
    fun stopTransfer(){transfer?.cancel()}

    /** Continues a partial download when there is one. [progress] is called on the IO thread. */
    suspend fun download(context:Context,release:UpdateRelease,progress:(Long)->Unit):File=withContext(Dispatchers.IO){
        clean(context,release)
        val folder=folder(context)
        val part=File(folder,"CaraTiempo-${release.tag}.part")
        if(part.length()>release.size)part.delete()
        if(folder.usableSpace<(release.size-part.length())+release.size+50_000_000)throw UpdateProblem("Your phone is almost full. Free up about ${UpdateRules.megabytes(release.size*2+50_000_000)} and try again.")
        val digest=MessageDigest.getInstance("SHA-256")
        var total=part.length()
        if(total<release.size){
            val call=client.newCall(request(release.url).apply{if(total>0)header("Range","bytes=$total-")}.build())
            transfer=call
            call.execute().use{response->
                if(!response.isSuccessful||!response.request.url.isHttps)throw UpdateProblem("The download was refused (error ${response.code}). Try again later.")
                val resumed=response.code==206&&response.header("Content-Range")?.startsWith("bytes $total-")==true
                if(!resumed)total=0
                if(resumed)readInto(digest,part)
                val body=response.body?:throw UpdateProblem("The download was empty. Try again.")
                progress(total)
                FileOutputStream(part,resumed).use{output->body.byteStream().use{input->
                    val buffer=ByteArray(65536)
                    while(true){
                        coroutineContext.ensureActive()
                        val n=input.read(buffer)
                        if(n<0)break
                        total+=n
                        if(total>release.size){part.delete();throw UpdateProblem("The download was not what we expected. Try again.")}
                        output.write(buffer,0,n);digest.update(buffer,0,n)
                        progress(total)
                    }
                }}
            }
            if(total<release.size)throw IOException("Connection closed early")
        }else readInto(digest,part)
        if(hex(digest.digest())!=release.digest){part.delete();throw UpdateProblem("The downloaded file is damaged. Try again.")}
        val result=File(folder,"CaraTiempo-${release.tag}.apk")
        result.delete()
        if(!part.renameTo(result))throw UpdateProblem("Could not save the update. Try again.")
        result
    }
    private fun readInto(digest:MessageDigest,file:File)=file.inputStream().use{input->
        val buffer=ByteArray(65536)
        while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}
    }

    /** Hands the file to Android. The answer arrives in [UpdateReceiver]. */
    fun install(context:Context,file:File){
        val installer=context.packageManager.packageInstaller
        installer.mySessions.forEach{runCatching{installer.abandonSession(it.sessionId)}}
        val params=PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply{
            setAppPackageName(context.packageName);setSize(file.length())
            // Android may skip its question when an app updates itself; otherwise it asks as usual.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id=installer.createSession(params)
        try{
            installer.openSession(id).use{session->
                session.openWrite("CaraTiempo.apk",0,file.length()).use{output->file.inputStream().use{it.copyTo(output,65536)};session.fsync(output)}
                val answer=PendingIntent.getBroadcast(context,id,Intent(context,UpdateReceiver::class.java).setAction(UpdateReceiver.INSTALL),PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                session.commit(answer.intentSender)
            }
        }catch(e:Exception){runCatching{installer.abandonSession(id)};throw e}
    }
}
