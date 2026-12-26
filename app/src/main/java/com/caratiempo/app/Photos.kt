package com.caratiempo.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/** Contact photos. A version never changes its picture, so each one is downloaded once and kept until signing out. */
internal class PhotoStore(context:Context,private val token:()->String){
    /** Longest side for each use, so many contacts never fill the memory. */
    companion object{const val AVATAR=220;const val TILE=900;const val FULL=1280;private const val LIMIT=380*1024}
    private val folder=File(context.cacheDir,"photos")
    private val memory=object:LruCache<String,ImageBitmap>(48*1024){override fun sizeOf(key:String,value:ImageBitmap)=value.width*value.height/256+1}
    /** Who has a photo right now: person to version. */
    var versions by mutableStateOf(emptyMap<String,String>())

    fun ready(version:String,edge:Int):ImageBitmap?=memory.get("$version/$edge")
    suspend fun load(id:String,version:String,edge:Int):ImageBitmap?{
        ready(version,edge)?.let{return it}
        if(!version.matches(Regex("[a-f0-9]{8,64}")))return null
        val credential=token()
        return try{withContext(Dispatchers.IO){
            val file=File(folder,version)
            val bytes=if(file.exists())file.readBytes() else AccountApi.photo("photo?id=$id&v=$version",credential).also{
                // Signing out while it arrived must not leave a picture behind.
                if(token()==credential){folder.mkdirs();val part=File.createTempFile("new",null,folder);part.writeBytes(it);part.renameTo(file)}
            }
            if(token()!=credential)return@withContext null
            val image=runCatching{decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)),edge).asImageBitmap()}.getOrElse{file.delete();return@withContext null}
            memory.put("$version/$edge",image);image
        }}catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    fun keep(used:Set<String>){runCatching{folder.listFiles()?.filter{it.name !in used&&System.currentTimeMillis()-it.lastModified()>60_000}?.forEach{it.delete()}}}
    fun clear(){versions=emptyMap();memory.evictAll();runCatching{folder.deleteRecursively()}}

    /** Drawing the photo again also leaves out the place and date that cameras hide inside. */
    suspend fun reduce(context:Context,uri:Uri):ByteArray=withContext(Dispatchers.IO){
        try{
            val image=decode(ImageDecoder.createSource(context.contentResolver,uri),FULL)
            for(quality in listOf(84,70,55,40)){
                val out=ByteArrayOutputStream()
                if(image.compress(Bitmap.CompressFormat.JPEG,quality,out)&&out.size()<=LIMIT)return@withContext out.toByteArray()
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){}
        throw AccountError("That file couldn't be used as a photo. Try another one.",0)
    }
    private fun decode(source:ImageDecoder.Source,edge:Int):Bitmap=ImageDecoder.decodeBitmap(source){decoder,info,_->
        val longest=maxOf(info.size.width,info.size.height)
        if(longest>edge)decoder.setTargetSize((info.size.width*edge/longest).coerceAtLeast(1),(info.size.height*edge/longest).coerceAtLeast(1))
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    }
}
internal val LocalPhotos=staticCompositionLocalOf<PhotoStore?>{null}

/** The photo over whatever is underneath; nothing is drawn until it arrives. */
@Composable internal fun Photo(id:String,version:String,edge:Int,modifier:Modifier=Modifier){
    val store=LocalPhotos.current?:return
    if(version.isEmpty())return
    var image by remember(version,edge){mutableStateOf(store.ready(version,edge))}
    LaunchedEffect(version,edge){if(image==null)image=store.load(id,version,edge)}
    // A little above the middle, where faces usually are.
    image?.let{Image(it,null,modifier,alignment=BiasAlignment(0f,-.4f),contentScale=ContentScale.Crop)}
}
@Composable internal fun PersonAvatar(id:String,name:String,size:Dp){
    Box(Modifier.size(size).clip(CircleShape)){
        InitialAvatar(name,size)
        Photo(id,LocalPhotos.current?.versions?.get(id).orEmpty(),PhotoStore.AVATAR,Modifier.size(size))
    }
}
