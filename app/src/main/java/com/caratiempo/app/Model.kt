package com.caratiempo.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.webrtc.VideoTrack

const val BASE = "https://private-voice-room.dioniciogarcia.workers.dev"
enum class Quality(val label: String, val width: Int, val height: Int, val fps: Int, val videoRate: Int, val audioRate: Int) {
    MAX("1080p · 60 FPS · Maximum",1920,1080,60,25_000_000,256_000),
    HD("1080p · 30 FPS",1920,1080,30,12_000_000,192_000),
    BALANCED("720p · 30 FPS",1280,720,30,3_000_000,128_000),
    SAVER("480p · 24 FPS",640,480,24,800_000,64_000)
}
data class Contact(val id: String, val name: String)
object Preferences {
    private fun prefs(c: Context)=c.getSharedPreferences("voice-room",Context.MODE_PRIVATE)
    fun device(c: Context): String = prefs(c).getString("device",null) ?: UUID.randomUUID().toString().also { prefs(c).edit().putString("device",it).apply() }
    fun quality(c: Context, wifi: Boolean): Quality = runCatching { Quality.valueOf(prefs(c).getString(if(wifi)"wifi" else "mobile",if(wifi) "MAX" else "BALANCED")!!) }.getOrDefault(if(wifi)Quality.MAX else Quality.BALANCED)
    fun setQuality(c: Context,wifi:Boolean,q:Quality) { prefs(c).edit().putString(if(wifi)"wifi" else "mobile",q.name).apply() }
    // Default to WebRTC software AEC. Device processing remains an opt-in fallback.
    fun systemEcho(c:Context)=prefs(c).getBoolean("system_echo",false)
    fun setSystemEcho(c:Context,value:Boolean){prefs(c).edit().putBoolean("system_echo",value).apply()}
    /** Lowers video before the phone gets hot. On unless someone turns it off. */
    fun adaptiveHeat(c:Context)=prefs(c).getBoolean("adaptive_heat",true)
    fun setAdaptiveHeat(c:Context,value:Boolean){prefs(c).edit().putBoolean("adaptive_heat",value).apply()}
    internal fun heatSensitivity(c:Context)=runCatching{HeatSensitivity.valueOf(prefs(c).getString("heat_sensitivity","")!!)}.getOrDefault(HeatSensitivity.BALANCED)
    internal fun setHeatSensitivity(c:Context,value:HeatSensitivity){prefs(c).edit().putString("heat_sensitivity",value.name).apply()}
    /** Where your own picture was left, as a part of the free room on the screen. */
    internal fun previewSpot(c:Context)=PreviewSpot.read(prefs(c).getString("preview_spot",null))
    internal fun setPreviewSpot(c:Context,spot:Spot){prefs(c).edit().putString("preview_spot",PreviewSpot.save(spot)).apply()}
    fun wifi(c: Context):Boolean {
        val n=c.getSystemService(ConnectivityManager::class.java)
        val caps=n.getNetworkCapabilities(n.activeNetwork)
        return caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
/** [upgrade] means that people can be added; [notice] is a short problem that does not end the call. */
data class CallState(val active:Boolean=false,val status:String="Ready to call",val connected:Boolean=false,
    val started:Long=0,val muted:Boolean=false,val camera:Boolean=false,val remoteCamera:Boolean=false,val cameraFront:Boolean=true,val switchingCamera:Boolean=false,
    val route:String="Speaker",val routes:List<Pair<Int,String>> = emptyList(),val local:VideoTrack?=null,
    val remote:VideoTrack?=null,val invite:String?=null,val shareId:Long=0,val metrics:String="",
    val avSync:String="",val audioDiagnostics:String="",val quality:String="",val contact:Contact=Contact("private","Private Room"),val canInvite:Boolean=false,
    val routeKind:RouteKind=RouteKind.SPEAKER,val upgrade:Boolean=false,val peer:String="",val notice:String="",val cooling:Boolean=false)
object Calls {
    val state=MutableStateFlow(CallState())
    internal var engine:CallEngine?=null
    fun update(block:(CallState)->CallState) { state.update(block) }
}

/** The password stays on the owning device; no credentials in invitation links or source. */
object SecretStore {
    private const val ALIAS="voice_room_owner"
    private fun key():javax.crypto.SecretKey {
        val store=java.security.KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(ALIAS,null) as? javax.crypto.SecretKey)?.let{return it}
        val generator=javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(android.security.keystore.KeyGenParameterSpec.Builder(ALIAS,android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
    fun save(c:Context,pass:String,slot:String="owner_secret") = runCatching{
        val cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply{init(javax.crypto.Cipher.ENCRYPT_MODE,key())}
        val bytes=cipher.iv+cipher.doFinal(pass.toByteArray(Charsets.UTF_8))
        c.getSharedPreferences(slot,Context.MODE_PRIVATE).edit().putString("secret",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)).apply()
    }.isSuccess
    fun read(c:Context,slot:String="owner_secret"):String = runCatching{
        val str=c.getSharedPreferences(slot,Context.MODE_PRIVATE).getString("secret",null)?:return ""
        val bytes=android.util.Base64.decode(str,android.util.Base64.NO_WRAP)
        val cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply{init(javax.crypto.Cipher.DECRYPT_MODE,key(),javax.crypto.spec.GCMParameterSpec(128,bytes.copyOfRange(0,12)))}
        String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8)
    }.getOrDefault("")
    fun clear(c:Context,slot:String="owner_secret"){c.getSharedPreferences(slot,Context.MODE_PRIVATE).edit().clear().apply()}
}
