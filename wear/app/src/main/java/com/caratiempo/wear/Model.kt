package com.caratiempo.wear

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

const val BASE = "https://private-voice-room.dioniciogarcia.workers.dev"
/** [name] is what people see; [photo] is the version of the picture to show. */
data class Contact(val id:String,val name:String,val username:String="",val photo:String="")
object Preferences {
    fun device(c:Context):String {
        val p=c.getSharedPreferences("wear-device",Context.MODE_PRIVATE)
        return p.getString("id",null)?:UUID.randomUUID().toString().also{p.edit().putString("id",it).apply()}
    }
}
data class CallState(val active:Boolean=false,val status:String="Ready",val connected:Boolean=false,
    val started:Long=0,val muted:Boolean=false,val route:String="System",val routes:List<Pair<Int,String>> = emptyList(),
    val metrics:String="",val contact:Contact=Contact("","Voice call"))
object Calls {
    val state=MutableStateFlow(CallState())
    internal var engine:CallEngine?=null
    fun update(block:(CallState)->CallState){state.update(block)}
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
