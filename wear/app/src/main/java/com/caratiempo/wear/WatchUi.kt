package com.caratiempo.wear

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.PositionIndicator
import kotlinx.coroutines.delay

internal val Blue=Color(0xFF1565E0)
internal val Sky=Color(0xFF6FB0FF)
internal val EndRed=Color(0xFFD12C2C)
internal val RowBlue=Color(0xFF16213A)
internal val AvatarBlue=Color(0xFF2A4372)
internal val Quiet=Color(0xFFC6D2E4)
private val Dim=Color(0xFFA9B6CA)
private val DarkInk=Color(0xFF0F172A)
private val Idle=Color.White.copy(alpha=.18f)
private val Jakarta=FontFamily(Font(R.font.jakarta_regular,FontWeight.Normal),Font(R.font.jakarta_medium,FontWeight.Medium),Font(R.font.jakarta_semibold,FontWeight.SemiBold),Font(R.font.jakarta_bold,FontWeight.Bold))

private fun style(size:TextUnit,weight:FontWeight,color:Color)=TextStyle(fontFamily=Jakarta,fontSize=size,fontWeight=weight,color=color,lineHeight=size*1.25f,
    letterSpacing=if(size.value>=20)(-.5).sp else 0.sp,fontFeatureSettings="tnum",platformStyle=PlatformTextStyle(includeFontPadding=false))
@Composable internal fun Label(text:String,size:TextUnit,weight:FontWeight=FontWeight.Medium,color:Color=Color.White,modifier:Modifier=Modifier,lines:Int=1,align:TextAlign=TextAlign.Center){
    Text(text,modifier=modifier,maxLines=lines,overflow=TextOverflow.Ellipsis,textAlign=align,style=style(size,weight,color))
}
internal fun displayName(name:String)=name.replaceFirstChar{it.uppercaseChar()}
internal fun clock(seconds:Long)=if(seconds<3600)"%02d:%02d".format(seconds/60,seconds%60) else "%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
/** The engine talks about waiting and preparing; people just want to know if it is ringing. */
internal fun callText(state:CallState):String=when{
    state.status=="Preparing audio…"||state.status.startsWith("Waiting for")||state.status=="Calling…"->if(state.contact.id.isEmpty())"Connecting…" else "Calling…"
    else->state.status
}

@Composable private fun Initial(name:String,size:Dp){
    Box(Modifier.size(size).clip(CircleShape).background(AvatarBlue).clearAndSetSemantics{},contentAlignment=Alignment.Center){
        val letter=with(LocalDensity.current){(size*.42f).toSp()}
        Text(name.take(1).uppercase(),style=style(letter,FontWeight.SemiBold,Color(0xFFE3EEFF)))
    }
}
@Composable private fun Round(icon:ImageVector,label:String,size:Dp,container:Color,tint:Color=Color.White,modifier:Modifier=Modifier,enabled:Boolean=true,onClick:()->Unit){
    Surface(onClick=onClick,enabled=enabled,shape=CircleShape,color=container,modifier=modifier.size(size).semantics{contentDescription=label}){
        Box(contentAlignment=Alignment.Center){Icon(icon,null,Modifier.size(size*.45f),tint=tint)}
    }
}
@Composable private fun Pill(text:String,container:Color=Blue,modifier:Modifier=Modifier,enabled:Boolean=true,onClick:()->Unit){
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(50),color=if(enabled)container else container.copy(alpha=.45f),modifier=modifier.heightIn(min=48.dp)){
        Box(Modifier.padding(horizontal=18.dp,vertical=8.dp),contentAlignment=Alignment.Center){Label(text,16.sp,FontWeight.SemiBold,if(enabled)Color.White else Color.White.copy(alpha=.6f))}
    }
}
@Composable private fun Night(){
    Image(painterResource(R.drawable.bg_night),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0xFF040A18).copy(alpha=.5f)))
}
@Composable private fun rememberTime():String{
    val context=androidx.compose.ui.platform.LocalContext.current
    var time by remember{mutableStateOf(shortTime(context))}
    LaunchedEffect(Unit){while(true){delay(60_000-System.currentTimeMillis()%60_000);time=shortTime(context)}}
    return time
}
/** "10:42", in the watch's own 12 or 24 hour setting. */
internal fun shortTime(context:android.content.Context)=android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date()).filter{it.isDigit()||it==':'}
/** A list that follows the round edge and the watch's touch bezel. */
@Composable private fun WatchList(content:ScalingLazyListScope.()->Unit){
    val list=rememberScalingLazyListState(0)
    Box(Modifier.fillMaxSize().background(Color.Black)){
        ScalingLazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=11.dp,end=11.dp,top=8.dp,bottom=36.dp),
            autoCentering=null,verticalArrangement=Arrangement.spacedBy(5.dp)){item{Label(rememberTime(),12.sp,color=Quiet)};content()}
        PositionIndicator(list)
    }
}

@Composable internal fun HomeScreen(contacts:List<Contact>,loaded:Boolean,busy:Boolean,notice:String,username:String,footer:String,onCall:(Contact)->Unit,onMicTest:()->Unit,onSignOut:()->Unit,continueName:String="",onContinue:()->Unit={}){
    WatchList{
        item{Label("CaraTiempo",17.sp,FontWeight.Bold,modifier=Modifier.padding(bottom=3.dp).semantics{heading()})}
        if(continueName.isNotBlank())item{Pill("Continue call",Sky,enabled=!busy,onClick=onContinue)}
        if(notice.isNotEmpty())item{Label(notice,13.sp,color=Quiet,lines=4,modifier=Modifier.padding(horizontal=14.dp,vertical=3.dp))}
        if(contacts.isEmpty())item{Label(if(loaded)"Add contacts on your phone. They appear here." else "Loading contacts…",14.sp,color=Quiet,lines=4,modifier=Modifier.padding(horizontal=14.dp,vertical=10.dp))}
        items(contacts,key={it.id}){c->
            val name=displayName(c.name)
            Surface(onClick={onCall(c)},enabled=!busy,shape=RoundedCornerShape(50),color=RowBlue,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).semantics{contentDescription="Call $name"}){
                Row(Modifier.padding(start=7.dp,end=15.dp),verticalAlignment=Alignment.CenterVertically){
                    Initial(name,38.dp);Spacer(Modifier.width(10.dp))
                    Label(name,16.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),align=TextAlign.Start);Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.Call,null,Modifier.size(19.dp),tint=Sky)
                }
            }
        }
        item{Label(if(username.isEmpty())"" else "@$username",13.sp,color=Dim,modifier=Modifier.padding(top=10.dp))}
        item{Pill("Test microphone",RowBlue,enabled=!busy,onClick=onMicTest)}
        item{Pill("Sign out",RowBlue,enabled=!busy,onClick=onSignOut)}
        item{Label(footer,12.sp,color=Dim,lines=5,modifier=Modifier.padding(horizontal=20.dp,vertical=4.dp))}
    }
}

@Composable internal fun SignInScreen(busy:Boolean,notice:String,onSubmit:(String,String)->Unit){
    var username by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    val ready=!busy&&username.length>=3&&password.length>=8
    WatchList{
        item{Label("Sign in",17.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()})}
        item{WatchField("Username",username,{username=it.trim()},false){}}
        item{WatchField("Password",password,{password=it},true){if(ready)onSubmit(username,password)}}
        if(notice.isNotEmpty())item{Label(notice,13.sp,color=Color(0xFFFFB4AB),lines=4,modifier=Modifier.padding(horizontal=14.dp))}
        item{Pill(if(busy)"One moment…" else "Sign in",enabled=ready){onSubmit(username,password)}}
        item{Label("Create your account on the phone first.",12.sp,color=Dim,lines=3,modifier=Modifier.padding(horizontal=24.dp,vertical=4.dp))}
    }
}
@Composable private fun WatchField(label:String,value:String,onValue:(String)->Unit,secret:Boolean,onDone:()->Unit){
    BasicTextField(value,onValue,Modifier.fillMaxWidth().semantics{contentDescription=label},singleLine=true,textStyle=style(15.sp,FontWeight.SemiBold,Color.White),cursorBrush=SolidColor(Sky),
        visualTransformation=if(secret)PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions=KeyboardOptions(KeyboardCapitalization.None,false,if(secret)KeyboardType.Password else KeyboardType.Text,if(secret)ImeAction.Done else ImeAction.Next),
        keyboardActions=KeyboardActions(onDone={onDone()})){field->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(RowBlue).heightIn(min=50.dp).padding(horizontal=20.dp,vertical=6.dp),verticalArrangement=Arrangement.Center){
            Label(label,12.sp,color=Color(0xFFB9C6DA));Box(Modifier.heightIn(min=19.dp)){field()}
        }
    }
}

/** Places round controls by the same proportions on the 40 mm and 44 mm watch. */
@Composable private fun Dial(content:@Composable BoxScope.(unit:Dp)->Unit){
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)){content(minOf(maxWidth,maxHeight)/225f)}
}
@Composable internal fun IncomingScreen(name:String,onJoin:()->Unit,onDecline:()->Unit){
    val view=LocalView.current
    LaunchedEffect(Unit){while(true){view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);delay(180);view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);delay(1400)}}
    Dial{u->
        Night()
        Column(Modifier.align(Alignment.TopCenter).padding(top=u*36,start=u*34,end=u*34),horizontalAlignment=Alignment.CenterHorizontally){
            Label(displayName(name),23.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()});Label("Voice call",14.sp,color=Quiet)
        }
        Round(Icons.Rounded.CallEnd,"Decline",u*68,EndRed,modifier=Modifier.offset(u*33,u*113),onClick=onDecline)
        Round(Icons.Rounded.Call,"Join",u*68,Blue,modifier=Modifier.offset(u*124,u*113),onClick=onJoin)
    }
}
@Composable internal fun WifiPrompt(phase:WifiPhase,onRetry:()->Unit,onSettings:()->Unit,onPhone:()->Unit,onContinue:()->Unit,onCancel:()->Unit){
    WatchList{
        item{Label("Watch Wi-Fi",17.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()})}
        when(phase){
            WifiPhase.Connecting->{
                item{Label("Connecting to Wi-Fi…",15.sp,color=Sky,lines=3)}
            }
            WifiPhase.Ready->{
                item{Label("Wi-Fi is ready.",14.sp,color=Sky,lines=2)}
                item{Label("Tap Continue to start the call.",13.sp,color=Quiet,lines=3)}
                item{Pill("Continue",onClick=onContinue)}
            }
            WifiPhase.Unavailable->{
                item{Label("No internet on watch Wi-Fi. Connect in settings or use your phone.",13.sp,color=Quiet,lines=5,modifier=Modifier.padding(horizontal=12.dp))}
                item{Pill("Wi-Fi settings",onClick=onSettings)}
                item{Pill("Retry Wi-Fi",RowBlue,onClick=onRetry)}
            }
        }
        item{Pill("Use phone",RowBlue,onClick=onPhone)}
        item{Pill("Cancel",RowBlue,onClick=onCancel)}
    }
}
@Composable internal fun CallScreen(state:CallState,now:Long,ready:Boolean,onMute:()->Unit,onSound:()->Unit,onEnd:()->Unit){
    val network by CallNetwork.status.collectAsState()
    val seconds=if(state.started==0L)0 else ((now-state.started)/1000).coerceAtLeast(0)
    Dial{u->
        Night()
        if(state.connected){
            val target=(seconds%60)/60f
            val part by animateFloatAsState(target,label="minute")
            Canvas(Modifier.fillMaxSize().padding(u*3.5f)){
                val line=Stroke(u.toPx()*3.5f,cap=StrokeCap.Round)
                drawCircle(Color.White.copy(alpha=.14f),style=line)
                drawArc(Sky,-90f,360f*(if(target==0f)0f else part),false,Offset.Zero,Size(size.width,size.height),style=line)
            }
        }
        Column(Modifier.align(Alignment.TopCenter).padding(top=u*26,start=u*42,end=u*42),horizontalAlignment=Alignment.CenterHorizontally){
            Label(displayName(state.contact.name),22.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()})
            Label(if(!state.connected)callText(state) else if(state.muted)"Muted, ${clock(seconds)}" else clock(seconds),14.sp)
            Label(network,10.sp,color=Quiet)
        }
        Round(if(state.muted)Icons.Rounded.MicOff else Icons.Rounded.Mic,if(state.muted)"Unmute" else "Mute",u*58,if(state.muted)Color.White else Idle,if(state.muted)DarkInk else Color.White,Modifier.offset(u*28,u*86),ready,onMute)
        Round(soundIcon(state.route),"Sound: ${state.route}",u*58,Idle,Color.White,Modifier.offset(u*139,u*86),ready,onSound)
        Round(Icons.Rounded.CallEnd,"End call",u*66,EndRed,modifier=Modifier.offset(u*79.5f,u*143),onClick=onEnd)
    }
}
private fun soundIcon(route:String)=when(route){"Speaker","System"->Icons.AutoMirrored.Rounded.VolumeUp;"Earpiece"->Icons.Rounded.PhoneInTalk;else->Icons.Rounded.Headphones}
@Composable internal fun SoundScreen(state:CallState,onPick:(Int)->Unit){
    WatchList{
        item{Label("Sound",17.sp,FontWeight.Bold,modifier=Modifier.padding(bottom=3.dp).semantics{heading()})}
        if(state.routes.isEmpty())item{Label("No sound output found.",14.sp,color=Quiet,lines=3)}
        items(state.routes){(id,name)->
            val on=name==state.route
            Surface(onClick={onPick(id)},shape=RoundedCornerShape(50),color=if(on)Blue else RowBlue,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
                Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
                    Icon(if(name=="Speaker")Icons.Outlined.Watch else soundIcon(name),null,Modifier.size(20.dp),tint=Color.White);Spacer(Modifier.width(10.dp))
                    Label(if(name=="Speaker")"Watch speaker" else name,15.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),align=TextAlign.Start)
                    if(on)Icon(Icons.Rounded.Check,"Selected",Modifier.size(18.dp),tint=Color.White)
                }
            }
        }
        item{Label("Pair headphones with the watch in its Bluetooth settings.",12.sp,color=Dim,lines=4,modifier=Modifier.padding(horizontal=20.dp,vertical=6.dp))}
    }
}
/** Look of the microphone test; recording and playback live in MicTest.kt. */
@Composable internal fun MicTestView(status:String,level:Float,details:String,routes:List<Pair<Int,String>>,selected:Int,recording:Boolean,playing:Boolean,hasClip:Boolean,askBluetooth:Boolean,
    onRecord:()->Unit,onPlay:()->Unit,onStop:()->Unit,onRoute:(Int)->Unit,onBluetooth:()->Unit){
    val busy=recording||playing
    WatchList{
        item{Label("Microphone test",17.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()})}
        item{Label(status,14.sp,color=Quiet,lines=5,modifier=Modifier.padding(horizontal=14.dp,vertical=2.dp))}
        item{
            val shown by animateFloatAsState(level,label="level")
            Box(Modifier.padding(vertical=5.dp).width(124.dp).height(8.dp).clip(CircleShape).background(RowBlue).semantics{contentDescription="Microphone level ${(level*100).toInt()} percent"}){
                Box(Modifier.fillMaxHeight().fillMaxWidth(shown.coerceIn(0f,1f)).clip(CircleShape).background(Sky))
            }
        }
        if(busy)item{Pill("Stop",EndRed,onClick=onStop)} else{
            if(hasClip)item{Pill("Play recording",onClick=onPlay)}
            item{Pill(if(hasClip)"Record again" else "Record 5 sec",if(hasClip)RowBlue else Blue,onClick=onRecord)}
        }
        if(details.isNotEmpty())item{Label(details,12.sp,color=Dim,lines=6,modifier=Modifier.padding(horizontal=16.dp,vertical=4.dp))}
        if(routes.size>1&&!busy){
            item{Label("Test with",14.sp,FontWeight.SemiBold,modifier=Modifier.padding(top=8.dp))}
            items(routes){(id,name)->
                val on=id==selected
                Surface(onClick={onRoute(id)},shape=RoundedCornerShape(26.dp),color=if(on)Blue else RowBlue,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
                    Row(Modifier.padding(horizontal=18.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                        Label(name,14.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),align=TextAlign.Start,lines=2)
                        if(on)Icon(Icons.Rounded.Check,"Selected",Modifier.size(18.dp),tint=Color.White)
                    }
                }
            }
        }
        if(askBluetooth&&!busy)item{Pill("Allow Bluetooth",RowBlue,onClick=onBluetooth)}
        item{Label("The recording stays on this watch and is erased when you leave.",12.sp,color=Dim,lines=4,modifier=Modifier.padding(horizontal=22.dp,vertical=6.dp))}
    }
}
/** Wrist down: black, few lit pixels, updated once a minute. */
@Composable internal fun RestingScreen(state:CallState,time:String){
    Dial{u->
        Column(Modifier.align(Alignment.Center).padding(horizontal=u*30),horizontalAlignment=Alignment.CenterHorizontally){
            if(state.active){Label(displayName(state.contact.name),22.sp,FontWeight.Medium,Quiet);Label("On a call",14.sp,FontWeight.Normal,Dim)}
            Label(time,48.sp,FontWeight.Normal,Quiet)
            if(state.active)Icon(if(state.muted)Icons.Rounded.MicOff else Icons.Rounded.Mic,if(state.muted)"Muted" else null,Modifier.size(22.dp),tint=Dim)
        }
    }
}
