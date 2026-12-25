package com.caratiempo.tv

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlin.math.sqrt
import kotlin.math.log10

private const val RATE=16000
private const val SECONDS=5
private data class Clip(val samples:ShortArray,val input:String,val peak:Float)
private data class Route(val id:Int,val name:String)

/** Relative RMS meter, not a calibrated sound-pressure measurement. */
internal fun micLevel(samples:ShortArray,count:Int):Float{
    if(count<=0)return 0f
    var sum=0.0
    for(i in 0 until count){val v=samples[i]/32768.0;sum+=v*v}
    val rms=sqrt(sum/count)
    if(rms==0.0)return 0f
    return ((20*log10(rms)+60)/60).coerceIn(0.0,1.0).toFloat()
}

@Suppress("DEPRECATION")
private class TestRouting(private val audio:AudioManager){
    private val oldMode=audio.mode
    private var sco=false
    private var set=false
    private fun available()=if(Build.VERSION.SDK_INT>=31)runCatching{audio.availableCommunicationDevices}.getOrDefault(emptyList()) else emptyList()
    private fun headset(d:AudioDeviceInfo)=d.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)
    private fun legacySco()=runCatching{audio.isBluetoothScoAvailableOffCall}.getOrDefault(false)
    fun choices():List<Route> = listOf(Route(-1,"Automatic")) + if(Build.VERSION.SDK_INT>=31)available().map{Route(it.id,deviceName(it))}
        else if(legacySco())listOf(Route(-2,"Bluetooth call audio (if supported)")) else emptyList()
    suspend fun start(id:Int){
        audio.mode=AudioManager.MODE_IN_COMMUNICATION
        set=true
        if(Build.VERSION.SDK_INT>=31){
            val list=available()
            val target=if(id==-1)list.firstOrNull(::headset)
                else list.firstOrNull{it.id==id}?:error("Selected audio device disconnected")
            if(target!=null&&!runCatching{audio.setCommunicationDevice(target)}.getOrDefault(false)&&id!=-1)error("Selected audio route unavailable")
            delay(350)
        }else if(id==-2||(id==-1&&legacySco()&&audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any{it.type==AudioDeviceInfo.TYPE_BLUETOOTH_SCO})){
            if(!legacySco())error("Bluetooth call audio is not supported")
            audio.startBluetoothSco();sco=true;audio.isBluetoothScoOn=true
            delay(1000)
        }
    }
    fun stop(){
        if(!set)return
        if(Build.VERSION.SDK_INT>=31)runCatching{audio.clearCommunicationDevice()}
        else if(sco)runCatching{audio.isBluetoothScoOn=false;audio.stopBluetoothSco()}
        runCatching{audio.mode=oldMode}
    }
}
private fun deviceName(d:AudioDeviceInfo?):String{
    if(d==null)return "Not reported by Android"
    val type=when(d.type){
        AudioDeviceInfo.TYPE_BUILTIN_MIC->"Built-in microphone"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET->"Bluetooth headset"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP->"Bluetooth media audio"
        AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE->"USB audio"
        AudioDeviceInfo.TYPE_WIRED_HEADSET->"Wired headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES->"Wired headphones"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER->"Speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE->"Earpiece"
        AudioDeviceInfo.TYPE_HDMI,AudioDeviceInfo.TYPE_HDMI_ARC->"HDMI"
        else->"Audio device"
    }
    val product=d.productName.toString().trim()
    return if(product.isBlank()||product.equals(type,true))type else "$type · $product"
}

@SuppressLint("MissingPermission")
private suspend fun capture(context:Context,route:Int,onMeter:suspend (Float,String)->Unit):Clip=withContext(Dispatchers.IO){
    val routing=TestRouting(context.getSystemService(AudioManager::class.java))
    var record:AudioRecord?=null
    try{
        routing.start(route)
        val min=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        check(min>0){"Microphone recording format is unsupported"}
        val r=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,3200))
        record=r
        check(r.state==AudioRecord.STATE_INITIALIZED){"Could not open microphone"}
        r.startRecording()
        check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING){"Microphone did not start"}
        val all=ShortArray(RATE*SECONDS)
        val buf=ShortArray(RATE/20)
        var offset=0
        var peak=0f
        var input="Not reported by Android"
        val deadline=SystemClock.elapsedRealtime()+8000
        while(offset<all.size&&SystemClock.elapsedRealtime()<deadline){
            ensureActive()
            val n=r.read(buf,0,minOf(buf.size,all.size-offset),AudioRecord.READ_NON_BLOCKING)
            check(n>=0){"Microphone read failed ($n)"}
            if(n>0){
                buf.copyInto(all,offset,0,n);offset+=n
                val meter=micLevel(buf,n);peak=maxOf(peak,meter)
                input=deviceName(r.routedDevice)
                onMeter(meter,input)
            }
            delay(40)
        }
        check(offset>=RATE){"No microphone samples received"}
        Clip(all.copyOf(offset),input,peak)
    }finally{
        record?.let{runCatching{it.stop()};runCatching{it.release()}}
        routing.stop()
    }
}

private suspend fun playback(context:Context,route:Int,clip:Clip,onOutput:suspend (String)->Unit)=withContext(Dispatchers.IO){
    val routing=TestRouting(context.getSystemService(AudioManager::class.java))
    var track:AudioTrack?=null
    try{
        routing.start(route)
        val t=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(clip.samples.size*2).build()
        track=t
        check(t.state!=AudioTrack.STATE_UNINITIALIZED){"Could not open audio output"}
        check(t.write(clip.samples,0,clip.samples.size)==clip.samples.size){"Could not load test sample"}
        t.play()
        delay(200)
        onOutput(deviceName(t.routedDevice))
        val deadline=SystemClock.elapsedRealtime()+clip.samples.size*1000L/RATE+2000
        while(t.playbackHeadPosition<clip.samples.size&&SystemClock.elapsedRealtime()<deadline){delay(50)}
    }finally{
        track?.let{runCatching{it.stop()};runCatching{it.release()}}
        routing.stop()
    }
}

@Composable private fun Modifier.tvFocus():Modifier{
    var focused by remember{mutableStateOf(false)}
    return onFocusChanged{focused=it.hasFocus}.border(2.dp,if(focused)Color.White else Color.Transparent,RoundedCornerShape(50))
}

@Composable internal fun MicTestScreen(onClose:()->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    val audio=remember{context.getSystemService(AudioManager::class.java)}
    var routes by remember{mutableStateOf(TestRouting(audio).choices())}
    var selected by remember{mutableIntStateOf(-1)}
    var expanded by remember{mutableStateOf(false)}
    var phase by remember{mutableStateOf("Ready")}
    var status by remember{mutableStateOf("Press Record and speak normally.")}
    var input by remember{mutableStateOf("Not tested")}
    var output by remember{mutableStateOf("Not tested")}
    var level by remember{mutableFloatStateOf(0f)}
    var clip by remember{mutableStateOf<Clip?>(null)}
    var job by remember{mutableStateOf<Job?>(null)}
    var closing by remember{mutableStateOf(false)}
    val busy=phase=="Recording"||phase=="Playing"
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){_->
        routes=TestRouting(audio).choices()
        status=if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            "Permission granted. Press Record to test." else "Microphone permission is required."
    }
    fun close(){
        if(closing)return
        closing=true
        scope.launch{job?.cancelAndJoin();clip=null;onClose()}
    }
    BackHandler{close()}
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_STOP){
                job?.cancel();clip=null;level=0f;status="Test stopped when the app was hidden."
            }
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);job?.cancel();clip=null}
    }
    fun record(){
        if(busy||closing||Calls.state.value.active)return
        val needed=mutableListOf(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=31)needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        val missing=needed.filter{context.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
        if(missing.isNotEmpty()&&context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){permission.launch(missing.toTypedArray());return}
        // Bluetooth permission may be denied; the built-in mic must still be testable.
        clip=null;level=0f;input="Detecting…";output="Not tested";phase="Recording";status="Speak now — recording up to 5 seconds."
        job=scope.launch{
            try{
                val sample=capture(context,selected){v,route->withContext(Dispatchers.Main){level=v;input=route}}
                clip=sample;input=sample.input;level=sample.peak
                status=if(sample.peak>=0.25f)"Signal detected. Play back to confirm clarity." else "Very low or no signal. Check the microphone and route."
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status=e.message?:"Microphone test failed";input="Unavailable"}
            finally{phase="Ready"}
        }
    }
    fun play(){
        val sample=clip?:return
        if(busy||closing||Calls.state.value.active)return
        phase="Playing";status="Playing your local sample."
        job=scope.launch{
            try{
                playback(context,selected,sample){name->withContext(Dispatchers.Main){output=name}}
                status="Playback finished. Did you hear your voice clearly?"
            }catch(e:CancellationException){throw e}catch(e:Exception){status=e.message?:"Playback failed"}
            finally{phase="Ready"}
        }
    }
    val first=remember{FocusRequester()}
    LaunchedEffect(Unit){runCatching{first.requestFocus()}}
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(42.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("Microphone test",style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
        Text(status,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
        LinearProgressIndicator(progress={level},modifier=Modifier.fillMaxWidth().height(8.dp))
        Text("Microphone: $input",style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
        if(output!="Not tested")Text("Output: $output",style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
        Box{
            OutlinedButton(modifier=Modifier.tvFocus(),enabled=!busy&&!closing,onClick={routes=TestRouting(audio).choices();expanded=true}){
                Text(routes.firstOrNull{it.id==selected}?.name?:"Automatic")
            }
            DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                routes.forEach{route->DropdownMenuItem(text={Text(route.name)},onClick={selected=route.id;expanded=false;clip=null;level=0f;input="Not tested";output="Not tested";status="Press Record and speak normally."})}
            }
        }
        if(Build.VERSION.SDK_INT>=31&&context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            TextButton(modifier=Modifier.tvFocus(),enabled=!busy,onClick={permission.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))}){Text("Allow Bluetooth routes")}
        }
        Button(onClick=::record,enabled=!busy&&!closing,modifier=Modifier.fillMaxWidth().focusRequester(first).tvFocus()){Text("Record 5 sec")}
        OutlinedButton(onClick=::play,enabled=clip!=null&&!busy&&!closing,modifier=Modifier.fillMaxWidth().tvFocus()){Text("Play recording")}
        if(busy)TextButton(modifier=Modifier.tvFocus(),onClick={job?.cancel();status="Test cancelled.";clip=null;level=0f}){Text("Stop")}
        TextButton(onClick=::close,enabled=!closing,modifier=Modifier.fillMaxWidth().tvFocus()){Text("Back")}
        Text("Private · temporary audio only",style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
    }
}
