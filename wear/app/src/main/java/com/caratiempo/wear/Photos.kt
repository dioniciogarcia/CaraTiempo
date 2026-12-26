package com.caratiempo.wear

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/** Contact photos. A version never changes its picture, so each one is downloaded once and kept until signing out. */
internal class PhotoStore(context:Context,private val token:()->String){
    /** Shortest side for each use; the largest watch screen is about 480 pixels across. */
    companion object{const val AVATAR=96;const val FULL=480}
    private val folder=File(context.cacheDir,"photos")
    private val memory=object:LruCache<String,ImageBitmap>(8*1024){override fun sizeOf(key:String,value:ImageBitmap)=value.width*value.height/256+1}
    /** The list and the profile may want the same photo at once; it is still downloaded only once. */
    private val locks=ConcurrentHashMap<String,Mutex>()

    fun ready(version:String,edge:Int):ImageBitmap?=memory.get("$version/$edge")
    suspend fun load(id:String,version:String,edge:Int):ImageBitmap?{
        ready(version,edge)?.let{return it}
        if(!version.matches(Regex("[a-f0-9]{8,64}")))return null
        val credential=token()
        return try{withContext(Dispatchers.IO){locks.getOrPut(version){Mutex()}.withLock{
            val file=File(folder,version)
            val bytes=if(file.exists())file.readBytes() else AccountApi.photo("photo?id=$id&v=$version",credential).also{
                // Signing out while it arrived must not leave a picture behind.
                if(token()==credential){folder.mkdirs();val part=File.createTempFile("new",null,folder);part.writeBytes(it);part.renameTo(file)}
            }
            if(token()!=credential)return@withLock null
            val image=runCatching{decode(bytes,edge)}.getOrElse{file.delete();return@withLock null}
            memory.put("$version/$edge",image);image
        }}}catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    fun keep(used:Set<String>){runCatching{folder.listFiles()?.filter{it.name !in used&&System.currentTimeMillis()-it.lastModified()>60_000}?.forEach{it.delete()}}}
    fun clear(){memory.evictAll();runCatching{folder.deleteRecursively()}}

    private fun decode(bytes:ByteArray,edge:Int)=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))){decoder,info,_->
        val shortest=minOf(info.size.width,info.size.height)
        if(shortest>edge)decoder.setTargetSize(info.size.width*edge/shortest,info.size.height*edge/shortest)
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    }.asImageBitmap()
}
internal val LocalPhotos=staticCompositionLocalOf<PhotoStore?>{null}

/** The photo over whatever is underneath; nothing is drawn until it arrives. A change of [retry] tries again. */
@Composable internal fun Photo(contact:Contact,edge:Int,modifier:Modifier=Modifier,bias:Float=-.4f,retry:Any?=null){
    val store=LocalPhotos.current?:return
    if(contact.photo.isEmpty())return
    var image by remember(contact.photo,edge){mutableStateOf(store.ready(contact.photo,edge))}
    LaunchedEffect(contact.photo,edge,retry){
        for(wait in listOf(0L,4_000L,15_000L)){if(image!=null)break;delay(wait);image=store.load(contact.id,contact.photo,edge)}
    }
    // Small ones show a little above the middle, where faces usually are.
    image?.let{Image(it,null,modifier,alignment=BiasAlignment(0f,bias),contentScale=ContentScale.Crop)}
}
