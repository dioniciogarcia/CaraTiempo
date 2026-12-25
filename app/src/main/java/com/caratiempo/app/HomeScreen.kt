package com.caratiempo.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun Notice(text:String,modifier:Modifier=Modifier,onDismiss:()->Unit){
    val p=LocalPalette.current
    Surface(color=p.surface,contentColor=p.ink,shape=RoundedCornerShape(20.dp),modifier=modifier.fillMaxWidth()){
        Row(Modifier.padding(start=18.dp,end=6.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically){
            Label(text,15.sp,modifier=Modifier.weight(1f).padding(vertical=6.dp))
            RoundButton(Icons.Rounded.Close,"Dismiss message",container=Color.Transparent,tint=p.muted,iconSize=20.dp,onClick=onDismiss)
        }
    }
}

@Composable internal fun HomeScreen(username:String,people:List<Person>,notice:String,busy:Boolean,
    onDismissNotice:()->Unit,onSettings:()->Unit,onLink:()->Unit,onAdd:()->Unit,
    onCall:(Person,Boolean)->Unit,update:@Composable ()->Unit={},onRespond:(Person,Boolean)->Unit,onOpen:(Person)->Unit){
    val p=LocalPalette.current
    val contacts=people.filter{it.status=="accepted"}
    val requests=people.filter{it.status=="pending"}.sortedBy{it.outgoing}
    LazyColumn(Modifier.fillMaxSize().background(p.background),
        contentPadding=WindowInsets.safeDrawing.add(WindowInsets(20.dp,10.dp,20.dp,24.dp)).asPaddingValues()){
        item(key="top"){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Label("CaraTiempo",34.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()},lines=1)
                Surface(onClick=onSettings,shape=CircleShape,color=Color.Transparent,modifier=Modifier.size(48.dp).semantics{contentDescription="Settings and your account"}){
                    Box(contentAlignment=Alignment.Center){
                        if(username.isEmpty())Icon(Icons.Outlined.Settings,null,tint=p.muted) else InitialAvatar(username,44.dp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                BigAction("Create link",Icons.Rounded.Link,Modifier.weight(1f),onLink)
                BigAction("Add contact",Icons.Outlined.PersonAdd,Modifier.weight(1f),onAdd)
            }
            update()
            if(notice.isNotEmpty()){Spacer(Modifier.height(14.dp));Notice(notice,onDismiss=onDismissNotice)}
        }
        if(requests.isNotEmpty()){
            item(key="requests"){SectionTitle("Requests")}
            items(requests,key={"r"+it.id}){u->
                val name=displayName(u.username)
                Row(Modifier.fillMaxWidth().heightIn(min=76.dp),verticalAlignment=Alignment.CenterVertically){
                    InitialAvatar(name,52.dp);Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)){
                        Label(name,18.sp,FontWeight.SemiBold,lines=1)
                        if(u.outgoing)Label("Request sent",14.sp,color=p.muted,lines=1)
                    }
                    Spacer(Modifier.width(10.dp))
                    if(u.outgoing)TextAction("Cancel",p.muted,enabled=!busy){onRespond(u,false)}
                    else{
                        RoundButton(Icons.Rounded.Close,"Decline $name",tint=p.muted,enabled=!busy){onRespond(u,false)}
                        Spacer(Modifier.width(10.dp))
                        PillButton("Accept",height=44.dp,textSize=15.sp,enabled=!busy){onRespond(u,true)}
                    }
                }
            }
        }
        item(key="contacts"){SectionTitle("Contacts")}
        if(contacts.isEmpty())item(key="empty"){
            Label("Tap Add contact and type a friend's username. You can call each other once they accept.",16.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,end=24.dp))
        }
        items(contacts,key={"c"+it.id}){u->
            val name=displayName(u.username)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(enabled=!busy,onClickLabel="Contact options"){onOpen(u)}
                .heightIn(min=76.dp),verticalAlignment=Alignment.CenterVertically){
                InitialAvatar(name,52.dp);Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)){
                    Row(Modifier.heightIn(min=75.dp),verticalAlignment=Alignment.CenterVertically){
                        Label(name,18.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),lines=1)
                        Spacer(Modifier.width(10.dp))
                        RoundButton(Icons.Rounded.Call,"Call $name",enabled=!busy,iconSize=21.dp){onCall(u,false)}
                        Spacer(Modifier.width(10.dp))
                        RoundButton(Icons.Rounded.Videocam,"Video call $name",enabled=!busy,iconSize=23.dp){onCall(u,true)}
                    }
                    if(u!=contacts.last())HorizontalDivider(color=p.line)
                }
            }
        }
    }
}
@Composable private fun SectionTitle(text:String){Label(text,20.sp,FontWeight.Bold,modifier=Modifier.padding(top=28.dp,bottom=2.dp).semantics{heading()})}
@Composable private fun BigAction(text:String,icon:ImageVector,modifier:Modifier,onClick:()->Unit){
    val p=LocalPalette.current
    Surface(onClick=onClick,shape=RoundedCornerShape(22.dp),color=p.surface,contentColor=p.ink,modifier=modifier.heightIn(min=84.dp)){
        Column(Modifier.padding(horizontal=16.dp,vertical=14.dp)){
            Icon(icon,null,Modifier.size(24.dp));Spacer(Modifier.height(10.dp));Label(text,16.sp,FontWeight.SemiBold)
        }
    }
}

@Composable internal fun Night(scrim:Float){
    Image(painterResource(R.drawable.bg_night),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0xFF080E1E).copy(alpha=scrim)))
}

@Composable internal fun IncomingScreen(call:Ringing,onJoin:()->Unit,onDecline:()->Unit){
    val name=displayName(call.username)
    BoxWithConstraints(Modifier.fillMaxSize()){
        val compact=maxHeight<480.dp
        Night(.3f)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=if(compact)10.dp else 34.dp,bottom=if(compact)10.dp else 34.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Label(name,40.sp,FontWeight.Bold,Color.White,lines=1,modifier=Modifier.padding(horizontal=24.dp).semantics{heading()})
            Label(if(call.video)"CaraTiempo video call" else "CaraTiempo voice call",18.sp,color=Color(0xFFE6EEFA))
            Spacer(Modifier.weight(.8f))
            if(!compact)InitialAvatar(name,168.dp,Color.White.copy(alpha=.18f),Color.White)
            Spacer(Modifier.weight(1.4f))
            Row(Modifier.widthIn(max=360.dp).fillMaxWidth().padding(horizontal=44.dp),horizontalArrangement=Arrangement.SpaceBetween){
                CallButton(Icons.Rounded.CallEnd,"Decline",EndRed,Color.White,80.dp,36.dp,onClick=onDecline)
                CallButton(if(call.video)Icons.Rounded.Videocam else Icons.Rounded.Call,"Join",Blue,Color.White,80.dp,36.dp,onClick=onJoin)
            }
        }
    }
}

@Composable internal fun SignInScreen(busy:Boolean,message:String,onSubmit:(String,String,Boolean)->Unit,onModeChange:()->Unit,onLink:()->Unit,onSettings:()->Unit){
    var username by rememberSaveable{mutableStateOf("")}
    // Deliberately not saved with the screen state.
    var password by remember{mutableStateOf("")}
    var create by rememberSaveable{mutableStateOf(false)}
    var visible by remember{mutableStateOf(false)}
    val ready=!busy&&username.length>=3&&password.length>=8
    CompositionLocalProvider(LocalPalette provides DarkPalette,LocalContentColor provides Color.White){
        Box(Modifier.fillMaxSize()){
            Image(painterResource(R.drawable.bg_dusk),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33081022),.22f to Color(0x0D081022),.58f to Color(0xF2080E1E),1f to Color(0xFF080E1E))))
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter){
                val full=maxHeight
                Column(Modifier.widthIn(max=508.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=full).padding(horizontal=24.dp)){
                    Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.End){
                        RoundButton(Icons.Outlined.Settings,"Settings",container=Color(0x99101A2C),tint=Color.White,onClick=onSettings)
                    }
                    Spacer(Modifier.weight(1f).heightIn(min=20.dp))
                    Label("CaraTiempo",42.sp,FontWeight.ExtraBold,modifier=Modifier.semantics{heading()})
                    Spacer(Modifier.height(14.dp))
                    Field("Username",username,{username=it.trim()},keyboard=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Next))
                    Spacer(Modifier.height(10.dp))
                    Field(if(create)"New password (8+ characters)" else "Password",password,{password=it},
                        transformation=if(visible)VisualTransformation.None else PasswordVisualTransformation(),
                        keyboard=KeyboardOptions(keyboardType=KeyboardType.Password,imeAction=ImeAction.Done),
                        actions=KeyboardActions(onDone={if(ready)onSubmit(username,password,create)}),
                        trailing={IconButton(onClick={visible=!visible}){Icon(if(visible)Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,if(visible)"Hide password" else "Show password",tint=Color(0xFFC6D2E4))}})
                    Spacer(Modifier.height(8.dp))
                    if(message.isNotEmpty())Label(message,15.sp,FontWeight.SemiBold,Color(0xFFFFB4AB))
                    else Label("A lost password can't be recovered yet.",14.sp,FontWeight.Normal,Color(0xFFC6D2E4))
                    Spacer(Modifier.height(18.dp))
                    PillButton(if(busy)"One moment…" else if(create)"Create account" else "Sign in",Modifier.fillMaxWidth(),height=58.dp,textSize=17.sp,enabled=ready){onSubmit(username,password,create)}
                    Spacer(Modifier.height(6.dp))
                    TextAction(if(create)"I already have an account" else "Create an account",Color.White,Modifier.fillMaxWidth()){create=!create;onModeChange()}
                    TextAction("Call with a link",Color(0xFFC6D2E4),Modifier.fillMaxWidth(),onClick=onLink)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

/** Contents of the "Create link" sheet. A saved room password skips the typing. */
@Composable internal fun LinkSheet(saved:String,onClose:()->Unit,onStart:(String,Boolean,Boolean)->Unit){
    val p=LocalPalette.current
    var editing by remember{mutableStateOf(saved.isEmpty())}
    var password by remember{mutableStateOf(saved)}
    var keep by remember{mutableStateOf(saved.isNotEmpty())}
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,top=22.dp,bottom=24.dp)){
        SheetTitle("Create link",onClose)
        Label("Call someone who doesn't have the app. Start the call, then send them the link.",17.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,bottom=12.dp))
        Fact(Icons.Outlined.Language,"Opens in their browser, no password")
        Fact(Icons.Outlined.Lock,"Works for one person only")
        Fact(Icons.Outlined.Schedule,"Expires in 30 minutes if not opened")
        Spacer(Modifier.height(10.dp))
        if(editing){
            Field("Your room password",password,{password=it},transformation=PasswordVisualTransformation(),keyboard=KeyboardOptions(keyboardType=KeyboardType.Password,imeAction=ImeAction.Done))
            Row(Modifier.fillMaxWidth().padding(top=6.dp),verticalAlignment=Alignment.CenterVertically){
                Label("Remember on this phone",16.sp,modifier=Modifier.weight(1f))
                Switch(keep,{keep=it},Modifier.semantics{contentDescription="Remember room password on this phone"})
            }
        }else Row(verticalAlignment=Alignment.CenterVertically){
            Label("Using your saved room password",15.sp,color=p.muted,modifier=Modifier.weight(1f))
            TextAction("Change"){editing=true;password=""}
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PillButton("Voice",Modifier.weight(1f),Icons.Rounded.Call,p.button,p.ink,enabled=password.isNotBlank()){onStart(password,false,keep)}
            PillButton("Video",Modifier.weight(1f),Icons.Rounded.Videocam,enabled=password.isNotBlank()){onStart(password,true,keep)}
        }
    }
}
@Composable private fun SheetTitle(text:String,onClose:()->Unit){
    Row(verticalAlignment=Alignment.CenterVertically){
        Label(text,26.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()})
        RoundButton(Icons.Rounded.Close,"Close",tint=LocalPalette.current.muted,onClick=onClose)
    }
}
@Composable private fun Fact(icon:ImageVector,text:String){
    Row(Modifier.heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null,Modifier.size(24.dp),tint=LocalPalette.current.accent);Spacer(Modifier.width(14.dp));Label(text,16.sp)
    }
}

@Composable internal fun AddSheet(results:List<Person>,message:String,busy:Boolean,onClose:()->Unit,onSearch:(String)->Unit,onAdd:(Person)->Unit){
    val p=LocalPalette.current
    var query by remember{mutableStateOf("")}
    val ready=!busy&&query.trim().length>=3
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,top=22.dp,bottom=24.dp)){
        SheetTitle("Add contact",onClose)
        Label("Type their exact CaraTiempo username.",17.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,bottom=10.dp))
        Field("Username",query,{query=it},keyboard=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Search),
            actions=KeyboardActions(onSearch={if(ready)onSearch(query)}),
            trailing={IconButton(enabled=ready,onClick={onSearch(query)}){Icon(Icons.Rounded.Search,"Search")}})
        results.forEach{u->
            Row(Modifier.fillMaxWidth().padding(top=10.dp).heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically){
                InitialAvatar(u.username,48.dp);Spacer(Modifier.width(14.dp))
                Label("@"+u.username,17.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f),lines=1)
                Spacer(Modifier.width(10.dp))
                when(u.status){
                    "none"->PillButton("Add",height=44.dp,textSize=15.sp,enabled=!busy){onAdd(u)}
                    "accepted"->Label("In your contacts",15.sp,color=p.muted)
                    else->Label("Request pending",15.sp,color=p.muted)
                }
            }
        }
        if(message.isNotEmpty())Label(message,15.sp,color=p.muted,modifier=Modifier.padding(top=12.dp))
    }
}

@Composable internal fun ContactSheet(person:Person,onClose:()->Unit,onCall:(Boolean)->Unit,onRemove:()->Unit){
    val p=LocalPalette.current
    val name=displayName(person.username)
    Column(Modifier.fillMaxWidth().padding(start=22.dp,end=22.dp,top=22.dp,bottom=16.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            InitialAvatar(name,64.dp);Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)){Label(name,24.sp,FontWeight.ExtraBold,lines=1,modifier=Modifier.semantics{heading()});Label("@"+person.username,15.sp,color=p.muted,lines=1)}
            RoundButton(Icons.Rounded.Close,"Close",tint=p.muted,onClick=onClose)
        }
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PillButton("Voice",Modifier.weight(1f),Icons.Rounded.Call,p.button,p.ink){onCall(false)}
            PillButton("Video",Modifier.weight(1f),Icons.Rounded.Videocam){onCall(true)}
        }
        Spacer(Modifier.height(8.dp))
        TextAction("Remove contact",p.danger,Modifier.fillMaxWidth(),onClick=onRemove)
    }
}
