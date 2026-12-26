package com.caratiempo.tv

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Date

@Composable internal fun time(ms:Long):String=DateFormat.getTimeFormat(LocalContext.current).format(Date(ms))
private fun arrow(outgoing:Boolean,missed:Boolean)=if(missed)TvIcons.Missed else if(outgoing)TvIcons.Outgoing else TvIcons.Incoming
private val SideWidth=304.dp

/** The website's PC layout for a television: call history at the side, a large tile per contact. */
@Composable internal fun HomeScreen(account:HomeData,notice:String,now:Long,person:Person?,wall:LazyGridState,onOpen:(Person?)->Unit,onCall:(Person)->Unit,onSettings:()->Unit,
    onFilter:(Boolean)->Unit,onMore:()->Unit,onRespond:(Person,Boolean)->Unit,onContinue:()->Unit,recent:suspend (String)->List<RecentCall>?){
    val contacts=remember(account.people){Tiles.sort(account.people.filter{it.status=="accepted"})}
    var hint by remember{mutableStateOf("")}
    LaunchedEffect(hint){if(hint.isNotEmpty()){delay(6000);hint=""}}
    Row(Modifier.fillMaxSize().background(Color.Black)){
        Sidebar(account,now,onFilter,onMore,onSettings){call->
            val known=contacts.firstOrNull{it.id==call.person.id}
            if(call.group)hint="Start group calls from your phone or the website."
            else if(known==null)hint="${call.person.label} isn't in your contacts, so you can't call back."
            else onOpen(known)
        }
        Box(Modifier.weight(1f).fillMaxHeight()){
            if(person!=null)PersonView(contacts.firstOrNull{it.id==person.id}?:person,now,recent,{onCall(it)}){onOpen(null)}
            else Wall(account,contacts,hint.ifEmpty{notice},now,wall,onOpen,onRespond,onContinue)
        }
    }
}
/** What the main screen shows, apart from the account so it can be drawn in tests. */
internal data class HomeData(val me:Person,val people:List<Person>,val calls:List<RecentCall>,val onlyMissed:Boolean=false,val callsLoaded:Boolean=true,val loaded:Boolean=true,val continuation:Ringing?=null)

@Composable private fun Sidebar(account:HomeData,now:Long,onFilter:(Boolean)->Unit,onMore:()->Unit,onSettings:()->Unit,onRow:(RecentCall)->Unit){
    val days=remember(account.calls,now/3_600_000){Tiles.days(account.calls,now)}
    val list=rememberLazyListState()
    val nearEnd by remember{derivedStateOf{val i=list.layoutInfo;i.totalItemsCount>0&&(i.visibleItemsInfo.lastOrNull()?.index?:0)>=i.totalItemsCount-4}}
    LaunchedEffect(nearEnd,account.calls){if(nearEnd)onMore()}
    Column(Modifier.width(SideWidth).fillMaxHeight().background(Side).padding(start=SafeX-14.dp,end=10.dp,top=SafeY)){
        Label("CaraTiempo",25.sp,FontWeight.ExtraBold,modifier=Modifier.padding(start=14.dp).semantics{heading()})
        Label("Call history",16.sp,FontWeight.Bold,modifier=Modifier.padding(start=14.dp,top=14.dp,bottom=8.dp).semantics{heading()})
        Row(Modifier.padding(start=10.dp,end=10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(2.dp)){
            listOf(false to "All",true to "Missed").forEach{(value,text)->
                val on=account.onlyMissed==value
                Press("filter-$value",text+if(on)", selected" else "",RoundedCornerShape(12.dp),Modifier.weight(1f),ring=2.dp,onClick={onFilter(value)}){
                    Box(Modifier.fillMaxWidth().height(34.dp).background(if(on)Color(0xFF354C78) else Color.Transparent),contentAlignment=Alignment.Center){Label(text,14.sp,FontWeight.SemiBold,if(on)Color.White else Muted)}
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top=4.dp),list,contentPadding=PaddingValues(bottom=10.dp)){
            if(account.calls.isEmpty())item("empty"){
                Label(if(!account.callsLoaded)"Loading…" else if(account.onlyMissed)"No missed calls. You're all caught up." else "Calls you make and receive will show up here.",14.sp,FontWeight.Normal,Muted,Modifier.padding(14.dp))
            }
            days.forEach{(title,calls)->
                item("d$title"){Label(title,13.sp,FontWeight.Bold,Muted,Modifier.padding(start=14.dp,top=12.dp,bottom=2.dp).semantics{heading()})}
                items(calls,key={it.id}){c->HistoryRow(c,account.people){onRow(c)}}
            }
        }
        HorizontalDivider(Modifier.padding(start=14.dp,end=10.dp,bottom=6.dp),color=Line)
        Press("me","Settings",RoundedCornerShape(18.dp),Modifier.padding(bottom=SafeY-9.dp),ring=2.dp,onClick=onSettings){focused->
            Row(Modifier.fillMaxWidth().background(if(focused)Selected else Color.Transparent).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                PersonAvatar(account.me,36.dp);Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)){
                    Label(if(account.me.username.isEmpty())"Your account" else account.me.label,15.sp,FontWeight.SemiBold,lines=1)
                    Label("Settings",12.sp,FontWeight.Normal,Muted)
                }
                Icon(TvIcons.Settings,null,Modifier.size(21.dp),tint=Muted)
            }
        }
    }
}
@Composable private fun HistoryRow(c:RecentCall,people:List<Person>,onClick:()->Unit){
    val name=if(c.group)"Group call" else c.person.label;val color=if(c.missed)Danger else Ink
    Press("call-"+c.id,"$name, ${Tiles.result(c)}",RoundedCornerShape(16.dp),ring=2.dp,onClick=onClick){focused->
        Row(Modifier.fillMaxWidth().background(if(focused)Selected else Color.Transparent).padding(horizontal=12.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
            PersonAvatar(if(c.group)Person("","group",alias="Group") else people.firstOrNull{it.id==c.person.id}?:c.person,36.dp);Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)){
                Label(name,15.sp,FontWeight.SemiBold,color,lines=1)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Icon(arrow(c.outgoing,c.missed),null,Modifier.size(13.dp),tint=if(c.missed)Danger else Muted);Spacer(Modifier.width(4.dp))
                    Icon(if(c.video)TvIcons.Video else TvIcons.Call,if(c.video)"Video call" else "Voice call",Modifier.size(13.dp),tint=Muted);Spacer(Modifier.width(5.dp))
                    Label(Tiles.result(c),12.sp,FontWeight.Normal,Muted,lines=1)
                }
            }
            Spacer(Modifier.width(6.dp));Label(time(c.created),12.sp,FontWeight.Normal,Muted,lines=1)
        }
    }
}

@Composable private fun Wall(account:HomeData,contacts:List<Person>,notice:String,now:Long,grid:LazyGridState,onOpen:(Person)->Unit,onRespond:(Person,Boolean)->Unit,onContinue:()->Unit){
    val requests=account.people.filter{it.status=="pending"&&!it.outgoing}
    Column(Modifier.fillMaxSize().padding(top=SafeY)){
        Row(Modifier.fillMaxWidth().padding(start=28.dp,end=SafeX),verticalAlignment=Alignment.CenterVertically){
            Label("Contacts",30.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()});Label(time(now),18.sp,FontWeight.Medium,Muted)
        }
        val card=Modifier.padding(start=28.dp,end=SafeX,top=12.dp)
        account.continuation?.let{c->
            Card(card,c.person,c.person.label,"In a call on your other device"){Pill("continue","Continue here",icon=TvIcons.Call,height=42.dp,onClick=onContinue)}
        }
        requests.firstOrNull()?.let{r->
            Card(card,r,r.label,if(requests.size>1)"Wants to connect, and ${requests.size-1} more" else "Wants to connect"){
                Pill("refuse","Decline",container=Quiet,height=42.dp){onRespond(r,false)};Pill("accept","Accept",height=42.dp){onRespond(r,true)}
            }
        }
        if(notice.isNotEmpty())Label(notice,15.sp,modifier=card.clip(RoundedCornerShape(16.dp)).background(Panel).padding(horizontal=18.dp,vertical=11.dp))
        if(contacts.isEmpty())Column(Modifier.weight(1f).fillMaxWidth().padding(end=20.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
            if(!account.loaded)CircularProgressIndicator(Modifier.size(34.dp),color=Sky,strokeWidth=3.dp)
            else{
                Box(Modifier.size(92.dp).clip(CircleShape).background(Panel),contentAlignment=Alignment.Center){Icon(TvIcons.People,null,Modifier.size(42.dp),tint=Sky)}
                Label("No contacts yet",23.sp,FontWeight.Bold,modifier=Modifier.padding(top=18.dp,bottom=4.dp))
                Label("Add people on your phone or the website.\nThey appear here by themselves.",16.sp,FontWeight.Normal,Muted,align=TextAlign.Center)
            }
        }else LazyVerticalGrid(GridCells.Fixed(4),Modifier.weight(1f).fillMaxWidth(),grid,contentPadding=PaddingValues(start=28.dp,end=SafeX,top=16.dp,bottom=36.dp),
            horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            items(contacts,key={it.id}){Tile(it,now){onOpen(it)}}
        }
    }
}
@Composable private fun Card(modifier:Modifier,person:Person,title:String,detail:String,actions:@Composable RowScope.()->Unit){
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Panel).padding(start=14.dp,end=8.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically){
        PersonAvatar(person,42.dp);Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)){Label(title,17.sp,FontWeight.SemiBold,lines=1);Label(detail,13.sp,FontWeight.Normal,Muted,lines=1)}
        actions()
    }
}
@Composable private fun Tile(u:Person,now:Long,onOpen:()->Unit){
    val c=u.last;val shape=RoundedCornerShape(26.dp)
    Press("tile-"+u.id,u.label,shape,Modifier.fillMaxWidth().height(204.dp),1.05f,onClick=onOpen){focused->
        Art(u,72.dp,PhotoStore.TILE)
        Box(Modifier.matchParentSize().background(if(u.photo.isEmpty())Brush.verticalGradient(.66f to Color.Transparent,1f to Color(0x66050810))
            else Brush.verticalGradient(0f to Color(0x80050810),.3f to Color.Transparent,.52f to Color.Transparent,1f to Color(0xB8050810))))
        Label(u.label,17.sp,FontWeight.Bold,Color.White,Modifier.align(Alignment.TopStart).padding(15.dp),lines=1)
        // There is only room for these words at their normal size; the name above still grows with the TV's text setting.
        val density=LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density,density.fontScale.coerceAtMost(1f))){Column(Modifier.align(Alignment.BottomStart).padding(start=15.dp,end=56.dp,bottom=14.dp).heightIn(min=36.dp),verticalArrangement=Arrangement.Center){
            val color=if(c?.missed==true)Color(0xFFFFB4AB) else Color.White
            if(c==null)Label("No calls yet",13.sp,FontWeight.SemiBold,color,lines=2)
            else{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Icon(arrow(c.outgoing,c.missed),if(c.missed)null else if(c.outgoing)"Outgoing" else "Incoming",Modifier.size(14.dp),tint=color);Spacer(Modifier.width(4.dp))
                    Label(if(c.missed)"Missed" else if(c.video)"Video" else "Voice",13.sp,FontWeight.SemiBold,color,lines=1)
                }
                Label(Tiles.day(c.created,now)?:time(c.created),13.sp,FontWeight.Normal,color,lines=1)
            }
        }}
        Box(Modifier.align(Alignment.BottomEnd).padding(11.dp).size(42.dp).clip(CircleShape).background(if(focused)Blue else Color(0x9E1C2230)),contentAlignment=Alignment.Center){Icon(TvIcons.Call,null,Modifier.size(21.dp),tint=Color.White)}
    }
}

/** One person covers the wall; the call history stays beside it. */
@Composable private fun PersonView(u:Person,now:Long,recent:suspend (String)->List<RecentCall>?,onCall:(Person)->Unit,onBack:()->Unit){
    val focus=LocalFocus.current
    var calls by remember(u.id){mutableStateOf<List<RecentCall>?>(null)}
    LaunchedEffect(u.id){focus.go("person-call")}
    LaunchedEffect(u.id,u.last?.created){calls=recent(u.id)}
    BackHandler(onBack=onBack)
    Box(Modifier.fillMaxSize()){
        Art(u,240.dp,PhotoStore.FULL,Color(0x80FFFFFF),.3f)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x66050810),.22f to Color.Transparent,.4f to Color.Transparent,1f to Color(0xE6050810))))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start=28.dp,end=SafeX,bottom=SafeY),verticalAlignment=Alignment.Bottom){
            Column(Modifier.weight(1f)){
                Label(u.label,if(u.label.length<=12)52.sp else 34.sp,FontWeight.ExtraBold,Color.White,Modifier.semantics{heading()},lines=2)
                Label("@"+u.username,16.sp,FontWeight.Medium,Color(0xFFD3DCEA),lines=1)
                Row(Modifier.padding(top=14.dp).offset(x=(-5).dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Pill("person-call","Call",icon=TvIcons.Call){onCall(u)}
                    Pill("person-back","Back",container=Color(0xB80C1426),onClick=onBack)
                }
            }
            calls?.take(3)?.takeIf{it.isNotEmpty()}?.let{list->
                Spacer(Modifier.width(22.dp))
                Group(Modifier.width(248.dp),Color(0xD10C1426)){
                    list.forEachIndexed{i,c->
                        Row(Modifier.heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically){
                            Icon(arrow(c.outgoing,c.missed),null,Modifier.size(17.dp),tint=if(c.missed)Color(0xFFFFB4AB) else Color(0xFF8FC1FF));Spacer(Modifier.width(11.dp))
                            Column{
                                Label(Tiles.result(c),14.sp,FontWeight.SemiBold,if(c.missed)Color(0xFFFFB4AB) else Ink,lines=1)
                                Label((Tiles.day(c.created,now)?:"Today")+", "+time(c.created),12.sp,FontWeight.Normal,Color(0xFFD3DCEA),lines=1)
                            }
                        }
                        if(i<list.lastIndex)HorizontalDivider(color=Color.White.copy(alpha=.12f))
                    }
                }
            }
        }
    }
}
