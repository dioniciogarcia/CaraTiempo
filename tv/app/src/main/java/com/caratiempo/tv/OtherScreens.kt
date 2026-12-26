package com.caratiempo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Picture on one side, form on the other, as on a PC. */
@Composable internal fun SignInScreen(busy:Boolean,message:String,onSubmit:(String,String)->Unit){
    val focus=LocalFocus.current
    var username by rememberSaveable{mutableStateOf("")}
    // Deliberately not saved with the screen state.
    var password by remember{mutableStateOf("")}
    val ready=!busy&&username.length>=3&&password.length>=8
    LaunchedEffect(Unit){focus.go("username")}
    Row(Modifier.fillMaxSize().background(Color(0xFF080D18))){
        Image(painterResource(R.drawable.bg_wide),null,Modifier.weight(.54f).fillMaxHeight(),contentScale=ContentScale.Crop)
        Column(Modifier.weight(.46f).fillMaxHeight().padding(start=40.dp,end=SafeX+8.dp),verticalArrangement=Arrangement.Center){
            Label("CaraTiempo",40.sp,FontWeight.ExtraBold,modifier=Modifier.semantics{heading()})
            Label("Sign in with your CaraTiempo account.",16.sp,FontWeight.Normal,Muted,Modifier.padding(top=2.dp,bottom=18.dp))
            Field("username","Username",username,{username=it.trim()},KeyboardOptions(KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Next))
            Spacer(Modifier.height(12.dp))
            Field("password","Password",password,{password=it},KeyboardOptions(keyboardType=KeyboardType.Password,imeAction=ImeAction.Done),KeyboardActions(onDone={if(ready)onSubmit(username,password)}),PasswordVisualTransformation())
            Label(message.ifEmpty{"New here? Create your account on your phone or the website first."},14.sp,if(message.isEmpty())FontWeight.Normal else FontWeight.SemiBold,if(message.isEmpty())Muted else Color(0xFFFFB4AB),
                Modifier.padding(top=12.dp,bottom=12.dp).semantics{liveRegion=LiveRegionMode.Polite})
            Pill("signin",if(busy)"One moment…" else "Sign in",Modifier.fillMaxWidth(),height=52.dp,active=ready){if(ready)onSubmit(username,password)}
        }
    }
}
@Composable private fun Field(key:String,label:String,value:String,onValue:(String)->Unit,keyboard:KeyboardOptions,actions:KeyboardActions=KeyboardActions.Default,transformation:VisualTransformation=VisualTransformation.None){
    val manager=LocalFocusManager.current
    // Not every remote is recognized by the text field itself, which would trap it here.
    val leave=Modifier.onPreviewKeyEvent{
        val direction=when(it.key){Key.DirectionDown->FocusDirection.Down;Key.DirectionUp->FocusDirection.Up;else->null}
        if(direction==null)false else{if(it.type==KeyEventType.KeyDown)manager.moveFocus(direction);true}
    }
    OutlinedTextField(value,onValue,Modifier.fillMaxWidth().remoteKey(key).then(leave),textStyle=textStyle(17.sp,FontWeight.SemiBold,Ink),label={Label(label,13.sp,color=Muted)},singleLine=true,
        visualTransformation=transformation,keyboardOptions=keyboard,keyboardActions=actions,shape=RoundedCornerShape(16.dp),
        colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Color.White,unfocusedBorderColor=Color(0xFF5A6780),focusedContainerColor=Side,unfocusedContainerColor=Side,cursorColor=Sky))
}

/** Someone is calling: a card in the corner. The remote can only reach its two buttons. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun IncomingCard(call:Ringing,modifier:Modifier=Modifier,onAnswer:()->Unit,onDecline:()->Unit){
    val focus=LocalFocus.current
    LaunchedEffect(call.id){focus.go("answer")}
    BackHandler(onBack=onDecline)
    Column(modifier.width(372.dp).clip(RoundedCornerShape(28.dp)).background(Sheet).border(1.dp,Line,RoundedCornerShape(28.dp)).focusProperties{exit={FocusRequester.Cancel}}.focusGroup().padding(18.dp).semantics{liveRegion=LiveRegionMode.Assertive}){
        Row(verticalAlignment=Alignment.CenterVertically){
            PersonAvatar(call.person,64.dp);Spacer(Modifier.width(16.dp))
            Column{Label(call.person.label,23.sp,FontWeight.Bold,lines=1,modifier=Modifier.semantics{heading()});Label("Voice call",15.sp,FontWeight.Normal,Color(0xFFC6D2E4))}
        }
        Row(Modifier.padding(top=14.dp)){
            Pill("decline","Decline",Modifier.weight(1f),TvIcons.CallEnd,EndRed,onClick=onDecline)
            Pill("answer","Answer",Modifier.weight(1f),TvIcons.Call,onClick=onAnswer)
        }
    }
}

@Composable internal fun CallScreen(state:CallState,person:Person,answering:Boolean,onMute:()->Unit,onRoute:(Int)->Unit,onEnd:()->Unit){
    val focus=LocalFocus.current
    var sound by remember{mutableStateOf(false)}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(Unit){focus.go("mute")}
    LaunchedEffect(state.connected,state.started){while(state.connected){now=System.currentTimeMillis();delay(1000)}}
    val seconds=if(state.started==0L)0 else ((now-state.started)/1000).coerceAtLeast(0)
    Box(Modifier.fillMaxSize()){
        Image(painterResource(R.drawable.bg_night),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color(0x75080E1E)))
        if(state.metrics.isNotEmpty())Label(state.metrics,13.sp,color=Color(0xFFC6D2E4),modifier=Modifier.align(Alignment.TopEnd).padding(end=SafeX,top=SafeY))
        Column(Modifier.align(Alignment.Center).padding(bottom=88.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Orb(person,!state.connected)
            Label(person.label,40.sp,FontWeight.ExtraBold,Color.White,Modifier.padding(top=24.dp).semantics{heading()},lines=1)
            Label(if(!state.connected||state.status=="Connection restored")Tiles.callText(state.status,answering) else if(state.muted)"Muted, ${Tiles.clock(seconds)}" else Tiles.clock(seconds),20.sp,FontWeight.Medium,Color(0xFFDCE6F5))
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom=SafeY),horizontalAlignment=Alignment.CenterHorizontally){
            if(state.audioInfo.isNotBlank()&&!sound)Label(state.audioInfo,13.sp,color=Color(0xFFC6D2E4),align=TextAlign.Center,lines=1,modifier=Modifier.padding(bottom=10.dp,start=SafeX,end=SafeX))
            Row(Modifier.clip(CircleShape).background(Color(0xCC0C1426)).padding(5.dp)){
                Pill("mute",if(state.muted)"Unmute" else "Mute",icon=if(state.muted)TvIcons.MicOff else TvIcons.Mic,container=if(state.muted)Color.White else Color(0x2BFFFFFF),tint=if(state.muted)Color(0xFF0F172A) else Color.White,onClick=onMute)
                Pill("sound",state.route,icon=TvIcons.Sound,container=Color(0x2BFFFFFF)){sound=true}
                Pill("end","End call",icon=TvIcons.CallEnd,container=EndRed,onClick=onEnd)
            }
        }
        if(sound)SoundPanel(state,Modifier.align(Alignment.BottomCenter).padding(bottom=SafeY+80.dp)){id->if(id!=null)onRoute(id);sound=false}
    }
    var opened by remember{mutableStateOf(false)}
    LaunchedEffect(sound){if(sound)opened=true else if(opened)focus.go("sound")}
}
@Composable private fun Orb(person:Person,waiting:Boolean){
    val pulse=if(waiting)rememberInfiniteTransition(label="waiting").animateFloat(0f,1f,infiniteRepeatable(tween(1800)),label="pulse").value else 0f
    Box(Modifier.drawBehind{if(waiting)drawCircle(Color.White.copy(alpha=.22f*(1-pulse)),size.minDimension/2*(1+.2f*pulse))}){PersonAvatar(person,164.dp,Color(0xFF34466B))}
}
@OptIn(ExperimentalComposeUiApi::class)
@Composable private fun SoundPanel(state:CallState,modifier:Modifier,onPick:(Int?)->Unit){
    val focus=LocalFocus.current
    LaunchedEffect(Unit){focus.go("route-"+(state.routes.firstOrNull{it.second==state.route}?:state.routes.firstOrNull())?.first)}
    BackHandler{onPick(null)}
    Column(modifier.width(400.dp).clip(RoundedCornerShape(26.dp)).background(Sheet).focusProperties{exit={FocusRequester.Cancel}}.focusGroup().padding(14.dp)){
        Label("Sound",18.sp,FontWeight.Bold,modifier=Modifier.padding(start=12.dp,bottom=6.dp).semantics{heading()})
        state.routes.forEach{(id,name)->Choice("route-$id",name,name==state.route){onPick(id)}}
    }
}
@Composable internal fun Choice(key:String,name:String,on:Boolean,modifier:Modifier=Modifier,onClick:()->Unit){
    Press(key,name+if(on)", selected" else "",RoundedCornerShape(16.dp),modifier,ring=2.dp,onClick=onClick){focused->
        Row(Modifier.fillMaxWidth().heightIn(min=46.dp).background(if(focused)Selected else Color.Transparent).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
            Label(name,16.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),lines=1);if(on)Icon(TvIcons.Check,null,Modifier.size(20.dp),tint=Sky)
        }
    }
}

/** Sections at the side open as soon as the remote points at them. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun SettingsScreen(me:Person,busy:Boolean,notice:String,lastProblem:String,onClose:()->Unit,onSignOut:()->Unit,microphone:@Composable ()->Unit={MicTestPanel()}){
    val focus=LocalFocus.current
    var section by rememberSaveable{mutableStateOf("account")}
    LaunchedEffect(Unit){focus.go("nav-$section")}
    BackHandler(onBack=onClose)
    Row(Modifier.fillMaxSize().background(Color.Black)){
        Column(Modifier.width(SideNav).fillMaxHeight().background(Side).padding(start=SafeX-14.dp,end=10.dp,top=SafeY,bottom=SafeY-9.dp)){
            Label("Settings",25.sp,FontWeight.ExtraBold,modifier=Modifier.padding(start=14.dp,bottom=16.dp).semantics{heading()})
            Nav("account","Account",TvIcons.People,section){section="account"}
            Nav("microphone","Microphone test",TvIcons.Mic,section){section="microphone"}
            Spacer(Modifier.weight(1f))
            Nav("signout","Sign out",TvIcons.Logout,section,Danger){section="signout"}
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start=40.dp,end=SafeX,top=SafeY+4.dp).focusProperties{exit={if(it==FocusDirection.Left)focus.of("nav-$section") else FocusRequester.Default}}.focusGroup()){
            Label(when(section){"account"->"Account";"microphone"->"Microphone test";else->"Sign out"},30.sp,FontWeight.ExtraBold,modifier=Modifier.padding(bottom=14.dp).semantics{heading()})
            when(section){
                "account"->{
                    Row(Modifier.padding(bottom=16.dp),verticalAlignment=Alignment.CenterVertically){
                        PersonAvatar(me,72.dp);Spacer(Modifier.width(18.dp))
                        Column{Label(me.label,23.sp,FontWeight.Bold,lines=1);Label("@"+me.username,15.sp,FontWeight.Normal,Muted,lines=1)}
                    }
                    Group(Modifier.fillMaxWidth()){
                        Fact("This TV",android.os.Build.MODEL.orEmpty().ifBlank{"Android TV"},true)
                        Fact("App version",BuildConfig.VERSION_NAME,lastProblem.isNotEmpty())
                        if(lastProblem.isNotEmpty())Fact("Last call",lastProblem,false)
                    }
                    Label("Change your name, photo or contacts on your phone or the website. This TV makes voice calls, and shows incoming ones while CaraTiempo is open.",15.sp,FontWeight.Normal,Muted,Modifier.padding(top=16.dp))
                }
                "microphone"->microphone()
                else->{
                    Label("You'll need your username and password to sign in again on this TV. Your contacts and call history stay in your account.",17.sp,FontWeight.Normal,Muted,Modifier.padding(bottom=16.dp))
                    Pill("signout-now",if(busy)"One moment…" else "Sign out of this TV",Modifier.offset(x=(-5).dp),TvIcons.Logout,EndRed,onClick=onSignOut)
                    if(notice.isNotEmpty())Label(notice,15.sp,FontWeight.SemiBold,Color(0xFFFFB4AB),Modifier.padding(top=12.dp))
                }
            }
        }
    }
}
private val SideNav=304.dp
@Composable private fun Nav(id:String,text:String,icon:ImageVector,section:String,color:Color=Ink,onSelect:()->Unit){
    val on=section==id
    Press("nav-$id",text,RoundedCornerShape(16.dp),Modifier.padding(bottom=4.dp),ring=2.dp,onFocus={if(it)onSelect()},onClick=onSelect){
        Row(Modifier.fillMaxWidth().height(48.dp).background(if(on)Selected else Color.Transparent).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(icon,null,Modifier.size(21.dp),tint=if(color==Danger)Danger else if(on)Sky else Muted);Spacer(Modifier.width(13.dp));Label(text,16.sp,FontWeight.SemiBold,color,lines=1)
        }
    }
}
@Composable private fun Fact(name:String,value:String,line:Boolean){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
        Label(name,16.sp,FontWeight.SemiBold);Label(value,15.sp,FontWeight.Normal,Muted,Modifier.weight(1f).padding(start=20.dp),lines=2,align=TextAlign.End)
    }
    if(line)HorizontalDivider(color=Line)
}
