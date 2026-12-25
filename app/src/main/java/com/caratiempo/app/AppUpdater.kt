package com.caratiempo.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

private data class UpdateRelease(val tag:String,val url:String,val size:Long,val digest:String)

private object AppUpdater {
    private val client=OkHttpClient.Builder().followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).build()
    private fun request(url:String)=Request.Builder().url(url).header("User-Agent","CaraTiempo/"+BuildConfig.VERSION_NAME).build()
    suspend fun check():UpdateRelease?=withContext(Dispatchers.IO){
        client.newCall(request("https://api.github.com/repos/dioniciogarcia/CaraTiempo/releases/latest")).execute().use { response ->
            if(response.code==404)return@withContext null
            if(!response.isSuccessful)throw IOException("GitHub returned HTTP "+response.code)
            val json=JSONObject(response.body?.string()?:throw IOException("Empty release"))
            val tag=json.getString("tag_name")
            if(!UpdateRules.newer(tag,BuildConfig.VERSION_NAME))return@withContext null
            val expected=UpdateRules.expectedUrl(tag)?:throw IOException("Invalid release tag")
            val assets=json.getJSONArray("assets")
            for(i in 0 until assets.length()){
                val asset=assets.getJSONObject(i)
                if(asset.getString("name")!="CaraTiempo-$tag.apk")continue
                val url=asset.getString("browser_download_url")
                val digest=asset.optString("digest").removePrefix("sha256:")
                val size=asset.getLong("size")
                if(url!=expected||!UpdateRules.validDigest(digest)||size !in 1L..200_000_000L)
                    throw IOException("Release verification data is invalid")
                return@withContext UpdateRelease(tag,url,size,digest)
            }
            throw IOException("No Android APK in this release")
        }
    }
    private fun hash(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    @Suppress("DEPRECATION")
    fun verify(context:Context,file:File,release:UpdateRelease){
        val pm=context.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(context.packageName,flags)
        val archive=pm.getPackageArchiveInfo(file.absolutePath,flags)?:throw IOException("Invalid Android APK")
        val current=installed.signingInfo?.apkContentsSigners?.map{hash(it.toByteArray())}?.toSet().orEmpty()
        val incoming=archive.signingInfo?.apkContentsSigners?.map{hash(it.toByteArray())}?.toSet().orEmpty()
        if(!UpdateRules.allowArchive(installed.packageName,archive.packageName,installed.longVersionCode,archive.longVersionCode,current,incoming)||
            archive.versionName!=release.tag.removePrefix("v"))
            throw IOException("APK does not match this app's signing key or version. Only compatible updates can be installed.")
    }
    suspend fun download(context:Context,release:UpdateRelease,progress:suspend (Int)->Unit):File=withContext(Dispatchers.IO){
        val folder=File(context.cacheDir,"updates").apply{mkdirs()}
        val temp=File.createTempFile("caratiempo-",".apk",folder)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            client.newCall(request(release.url)).execute().use { response ->
                if(!response.isSuccessful||!response.request.url.isHttps)throw IOException("Download failed: HTTP "+response.code)
                val body=response.body?:throw IOException("Empty APK")
                var total=0L
                var last=-1
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer=ByteArray(65536)
                        while(true){
                            coroutineContext.ensureActive()
                            val n=input.read(buffer)
                            if(n<0)break
                            total+=n
                            if(total>release.size)throw IOException("APK exceeds expected size")
                            output.write(buffer,0,n);digest.update(buffer,0,n)
                            val percent=(total*100/release.size).toInt()
                            if(percent!=last){last=percent;withContext(Dispatchers.Main){progress(percent)}}
                        }
                    }
                }
                if(total!=release.size||digest.digest().joinToString(""){"%02x".format(it)}!=release.digest)
                    throw IOException("APK integrity check failed")
            }
            verify(context,temp,release)
            val result=File(folder,"CaraTiempo-${release.tag}.apk")
            if(result.exists()&&!result.delete())throw IOException("Cannot replace cached APK")
            if(!temp.renameTo(result))throw IOException("Cannot save APK")
            result
        } finally {temp.delete()}
    }
    fun install(context:Context,file:File):Boolean {
        if(!context.packageManager.canRequestPackageInstalls()){
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName)))
            return false
        }
        val uri=FileProvider.getUriForFile(context,context.packageName+".updates",file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }
}

@Composable internal fun UpdatePanel(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var release by remember{mutableStateOf<UpdateRelease?>(null)}
    var file by remember{mutableStateOf<File?>(null)}
    var busy by remember{mutableStateOf(false)}
    var percent by remember{mutableIntStateOf(-1)}
    var message by remember{mutableStateOf("")}
    fun run(failed:String,block:suspend ()->Unit){
        busy=true
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.localizedMessage?:failed}
            finally{busy=false;percent=-1}
        }
    }
    val update=release
    val apk=file
    UpdateRow(BuildConfig.VERSION_NAME,message,percent,busy,when{
        update==null->"Check now"
        apk==null->"Download (${(update.size+999_999)/1_000_000} MB)"
        else->"Install"
    }){
        when{
            update==null->{message="Checking for updates…";run("Could not check for updates"){
                release=AppUpdater.check();message=release?.let{"Version ${it.tag.removePrefix("v")} is available"}?:"You're up to date"
            }}
            apk==null->{percent=0;message="Downloading…";run("Download failed"){
                file=AppUpdater.download(context,update){percent=it};message="Checked and ready to install"
            }}
            else->run("Could not open installer"){
                withContext(Dispatchers.IO){AppUpdater.verify(context,apk,update)}
                message=if(AppUpdater.install(context,apk))"Confirm the update in Android" else "Allow installs from CaraTiempo, come back and tap Install again"
            }
        }
    }
}
@Composable internal fun UpdateRow(version:String,message:String,percent:Int,busy:Boolean,action:String,onAction:()->Unit){
    SettingRow(Icons.Outlined.FileDownload,"Version $version",if(percent>=0)"$message $percent%" else message.ifBlank{"App updates"},false){
        TextAction(action,enabled=!busy,onClick=onAction)
    }
    if(percent>=0)LinearProgressIndicator(progress={percent/100f},modifier=Modifier.fillMaxWidth().padding(bottom=14.dp),color=LocalPalette.current.accent,trackColor=LocalPalette.current.track)
}
