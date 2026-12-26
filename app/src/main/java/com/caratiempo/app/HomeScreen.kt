package com.caratiempo.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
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

/** Letter or photo of a contact, filling the box it is in. Every person keeps one color on all devices. */
private val tones=listOf(0xFF3E6BB8 to 0xFF1C2F63,0xFF2E8C86 to 0xFF123F4A,0xFF8A55B5 to 0xFF3A2163,0xFFB5603F to 0xFF571F2B,0xFFB84A7A to 0xFF54204D,0xFF5B6B86 to 0xFF262F42)
@Composable internal fun BoxScope.TileArt(person:Person,letter:TextUnit,edge:Int){
    val (from,to)=tones[Tiles.tone(person.username)]
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(from),Color(to)))).clearAndSetSemantics{},contentAlignment=Alignment.Center){
        // Follows the tile, not the system text size.
        val size=with(LocalDensity.current){(letter.value.dp).toSp()}
        Label(person.label.take(1).uppercase(),size,FontWeight.Bold,Color(0xEBFFFFFF))
    }
    Photo(person.id,person.photo,edge,Modifier.matchParentSize())
}
@Composable private fun Tile(u:Person,now:Long,enabled:Boolean,onOpen:()->Unit,onCall:(Boolean)->Unit){
    val c=u.last;val video=c?.video?:true;val name=u.label
    Box(Modifier.fillMaxWidth().height(252.dp).clip(RoundedCornerShape(34.dp)).clickable(onClickLabel="Contact details",onClick=onOpen)){
        TileArt(u,92.sp,PhotoStore.TILE)
        Box(Modifier.matchParentSize().background(if(u.photo.isEmpty())Brush.verticalGradient(.66f to Color.Transparent,1f to Color(0x66050810))
            else Brush.verticalGradient(0f to Color(0x80050810),.3f to Color.Transparent,.52f to Color.Transparent,1f to Color(0xB8050810))))
        Label(name,18.sp,FontWeight.Bold,Color.White,Modifier.align(Alignment.TopStart).padding(18.dp),lines=1)
        Column(Modifier.align(Alignment.BottomStart).padding(start=18.dp,end=68.dp,bottom=17.dp).heightIn(min=40.dp),verticalArrangement=Arrangement.Center){
            val color=if(c?.missed==true)Color(0xFFFFB4AB) else Color.White
            if(c==null)Label("No calls yet",14.sp,FontWeight.SemiBold,color,lines=1)
            else{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Icon(if(c.missed)CallIcons.Missed else if(c.outgoing)CallIcons.Outgoing else CallIcons.Incoming,if(c.missed)null else if(c.outgoing)"Outgoing" else "Incoming",Modifier.size(16.dp),tint=color);Spacer(Modifier.width(5.dp))
                    Label(if(c.missed)"Missed" else if(video)"Video" else "Voice",14.sp,FontWeight.SemiBold,color,lines=1)
                }
                Label(Tiles.day(c.created,now)?:time(c.created),14.sp,FontWeight.Normal,color,lines=1,tabular=true)
            }
        }
        RoundButton(if(video)Icons.Rounded.Videocam else Icons.Rounded.Call,if(video)"Video call $name" else "Call $name",Modifier.align(Alignment.BottomEnd).padding(12.dp),size=50.dp,iconSize=24.dp,
            container=Color(0x9E1C2230),tint=Color.White,enabled=enabled){onCall(video)}
    }
}
@Composable private fun RequestCard(u:Person,busy:Boolean,onRespond:(Boolean)->Unit){
    val p=LocalPalette.current;val name=u.label
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(p.surface).heightIn(min=72.dp).padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
        InitialAvatar(name,46.dp);Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)){Label(name,17.sp,FontWeight.SemiBold,lines=1);Label(if(u.outgoing)"Request sent" else "Wants to connect",14.sp,FontWeight.Normal,p.muted,lines=2)}
        Spacer(Modifier.width(8.dp))
        if(u.outgoing)TextAction("Cancel",p.muted,enabled=!busy){onRespond(false)}
        else{
            RoundButton(Icons.Rounded.Close,"Decline $name",tint=p.muted,enabled=!busy){onRespond(false)}
            Spacer(Modifier.width(8.dp))
            PillButton("Accept",height=44.dp,textSize=15.sp,enabled=!busy){onRespond(true)}
        }
    }
}

/** The main screen: a large tile per contact, whoever you talked to last first. */
@Composable internal fun HomeScreen(username:String,userId:String,people:List<Person>,missed:Int,notice:String,busy:Boolean,
    onDismissNotice:()->Unit,onSettings:()->Unit,onNewCall:()->Unit,onAdd:()->Unit,onHistory:()->Unit,
    onCall:(Person,Boolean)->Unit,update:@Composable ()->Unit={},onRespond:(Person,Boolean)->Unit,onOpen:(Person)->Unit,now:Long=System.currentTimeMillis()){
    val p=LocalPalette.current
    var onlyMissed by rememberSaveable{mutableStateOf(false)}
    val contacts=remember(people){Tiles.sort(people.filter{it.status=="accepted"})}
    val requests=people.filter{it.status=="pending"}.sortedBy{it.outgoing}
    val shown=if(onlyMissed)contacts.filter{it.last?.missed==true} else contacts
    val whole:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
    Box(Modifier.fillMaxSize().background(p.background)){
        LazyVerticalGrid(GridCells.Adaptive(136.dp),Modifier.fillMaxSize(),
            contentPadding=WindowInsets.safeDrawing.add(WindowInsets(16.dp,10.dp,16.dp,112.dp)).asPaddingValues(),
            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            item(key="top",span=whole){
                Column{
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Surface(onClick=onSettings,shape=CircleShape,color=Color.Transparent,modifier=Modifier.size(44.dp).semantics{contentDescription="Settings and your account"}){
                            Box(contentAlignment=Alignment.Center){
                                if(username.isEmpty())Icon(Icons.Outlined.Settings,null,tint=p.muted) else PersonAvatar(userId,username,44.dp)
                            }
                        }
                        Label("CaraTiempo",19.sp,FontWeight.Bold,modifier=Modifier.weight(1f).semantics{heading()},lines=1,align=TextAlign.Center)
                        FilterButton(onlyMissed,missed,{onlyMissed=it},onHistory)
                    }
                    update()
                    if(notice.isNotEmpty()){Spacer(Modifier.height(14.dp));Notice(notice,onDismiss=onDismissNotice)}
                }
            }
            items(requests,key={"r"+it.id},span={GridItemSpan(maxLineSpan)}){u->RequestCard(u,busy){onRespond(u,it)}}
            items(shown,key={"c"+it.id}){u->Tile(u,now,!busy,{onOpen(u)}){onCall(u,it)}}
            if(shown.isEmpty()&&username.isNotEmpty())item(key="empty",span=whole){
                val none=onlyMissed&&contacts.isNotEmpty()
                Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=64.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.size(92.dp).clip(CircleShape).background(p.surface),contentAlignment=Alignment.Center){Icon(if(none)CallIcons.Missed else CallIcons.People,null,Modifier.size(40.dp),tint=p.accent)}
                    Spacer(Modifier.height(20.dp))
                    Label(if(none)"No missed calls" else "Add a contact to start calling",21.sp,FontWeight.Bold,align=TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Label(if(none)"You're all caught up." else "Add a friend by name or username. You can call each other once they accept.",16.sp,FontWeight.Normal,p.muted,align=TextAlign.Center)
                    if(!none){Spacer(Modifier.height(20.dp));PillButton("Add contact",icon=Icons.Outlined.PersonAdd,onClick=onAdd)}
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to p.background.copy(alpha=0f),.78f to p.background))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom+WindowInsetsSides.Horizontal)).padding(top=34.dp,bottom=16.dp),contentAlignment=Alignment.Center){
            PillButton("New call",icon=Icons.Rounded.Videocam,height=54.dp,textSize=17.sp,onClick=onNewCall)
        }
    }
}
@Composable private fun FilterButton(onlyMissed:Boolean,missed:Int,onFilter:(Boolean)->Unit,onHistory:()->Unit){
    val p=LocalPalette.current
    var open by remember{mutableStateOf(false)}
    Box{
        RoundButton(CallIcons.Filter,if(missed>0)"Filter calls, $missed missed" else "Filter calls",container=if(onlyMissed)Blue else p.button,tint=if(onlyMissed)Color.White else p.ink){open=true}
        if(missed>0)Box(Modifier.align(Alignment.TopEnd).offset(x=3.dp,y=(-3).dp).defaultMinSize(19.dp,19.dp).clip(CircleShape).background(EndRed).padding(horizontal=5.dp).clearAndSetSemantics{},contentAlignment=Alignment.Center){
            Label(if(missed>9)"9+" else "$missed",11.sp,FontWeight.Bold,Color.White)
        }
        DropdownMenu(open,{open=false},Modifier.widthIn(min=232.dp),shape=RoundedCornerShape(22.dp),containerColor=if(p.dark)Color(0xFF162136) else Color.White){
            listOf(false to "Everyone",true to "Missed calls").forEach{(value,text)->
                val on=onlyMissed==value
                DropdownMenuItem({Label(text,16.sp,FontWeight.SemiBold)},{open=false;onFilter(value)},Modifier.semantics{selected=on},
                    leadingIcon={if(on)Icon(Icons.Rounded.Check,null,tint=p.accent)})
            }
            HorizontalDivider(Modifier.padding(vertical=4.dp),color=p.line)
            DropdownMenuItem({Label("Call history",16.sp,FontWeight.SemiBold)},{open=false;onHistory()},leadingIcon={Icon(CallIcons.Recents,null,tint=p.muted)})
        }
    }
}

@Composable internal fun Night(scrim:Float){
    Image(painterResource(R.drawable.bg_night),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0xFF080E1E).copy(alpha=scrim)))
}

@Composable internal fun SignInScreen(busy:Boolean,message:String,onSubmit:(String,String,Boolean,String)->Unit,onModeChange:()->Unit,onLink:()->Unit,onSettings:()->Unit,onRecover:()->Unit){
    var username by rememberSaveable{mutableStateOf("")}
    var fullName by rememberSaveable{mutableStateOf("")}
    // Deliberately not saved with the screen state.
    var password by remember{mutableStateOf("")}
    var create by rememberSaveable{mutableStateOf(false)}
    var visible by remember{mutableStateOf(false)}
    val ready=!busy&&username.length>=3&&password.length>=8&&(!create||fullName.isNotBlank())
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
                    if(create){Field("Full name",fullName,{fullName=it.take(48)});Spacer(Modifier.height(10.dp))}
                    Field("Username",username,{username=it.trim()},keyboard=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Next))
                    Spacer(Modifier.height(10.dp))
                    Field(if(create)"New password (8+ characters)" else "Password",password,{password=it},
                        transformation=if(visible)VisualTransformation.None else PasswordVisualTransformation(),
                        keyboard=KeyboardOptions(keyboardType=KeyboardType.Password,imeAction=ImeAction.Done),
                        actions=KeyboardActions(onDone={if(ready)onSubmit(username,password,create,fullName)}),
                        trailing={IconButton(onClick={visible=!visible}){Icon(if(visible)Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,if(visible)"Hide password" else "Show password",tint=Color(0xFFC6D2E4))}})
                    Spacer(Modifier.height(8.dp))
                    if(message.isNotEmpty())Label(message,15.sp,FontWeight.SemiBold,Color(0xFFFFB4AB))
                    else Label("Save a recovery code in Settings after signing in.",14.sp,FontWeight.Normal,Color(0xFFC6D2E4))
                    Spacer(Modifier.height(18.dp))
                    PillButton(if(busy)"One moment…" else if(create)"Create account" else "Sign in",Modifier.fillMaxWidth(),height=58.dp,textSize=17.sp,enabled=ready){onSubmit(username,password,create,fullName)}
                    Spacer(Modifier.height(6.dp))
                    TextAction(if(create)"I already have an account" else "Create an account",Color.White,Modifier.fillMaxWidth()){create=!create;onModeChange()}
                    if(!create)TextAction("Forgot password?",Color.White,Modifier.fillMaxWidth(),onClick=onRecover)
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
        Label("Type their name or CaraTiempo username.",17.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,bottom=10.dp))
        Field("Name or username",query,{query=it},keyboard=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Search),
            actions=KeyboardActions(onSearch={if(ready)onSearch(query)}),
            trailing={IconButton(enabled=ready,onClick={onSearch(query)}){Icon(Icons.Rounded.Search,"Search")}})
        results.forEach{u->
            Row(Modifier.fillMaxWidth().padding(top=10.dp).heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically){
                InitialAvatar(u.label,48.dp);Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)){Label(u.label,17.sp,FontWeight.SemiBold,lines=1);Label("@"+u.username,13.sp,color=p.muted,lines=1)}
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
