package com.caratiempo.app

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date

/** Contacts and Recents, one tap apart. */
@Composable internal fun HomeTabs(recents:Boolean,missed:Int,onTab:(Boolean)->Unit,content:@Composable ()->Unit){
    val p=LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.background)){
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)){content()}
        HorizontalDivider(color=p.line)
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)).height(64.dp).selectableGroup(),horizontalArrangement=Arrangement.Center){
            Tab("Contacts",CallIcons.People,!recents,0){onTab(false)}
            Tab("Recents",CallIcons.Recents,recents,missed){onTab(true)}
        }
    }
}
@Composable private fun RowScope.Tab(text:String,icon:ImageVector,selected:Boolean,badge:Int,onClick:()->Unit){
    val p=LocalPalette.current
    val color=if(selected)p.accent else p.muted
    Column(Modifier.weight(1f).widthIn(max=220.dp).fillMaxHeight().selectable(selected,role=Role.Tab,onClick=onClick)
        .then(if(badge>0)Modifier.semantics{contentDescription="$text, $badge missed"} else Modifier),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Box{
            Icon(icon,null,Modifier.padding(horizontal=12.dp).size(25.dp),tint=color)
            if(badge>0)Box(Modifier.align(Alignment.TopEnd).offset(x=2.dp,y=(-4).dp).defaultMinSize(18.dp,18.dp).clip(CircleShape).background(EndRed).padding(horizontal=5.dp),contentAlignment=Alignment.Center){
                Label(if(badge>9)"9+" else "$badge",11.sp,FontWeight.Bold,Color.White)
            }
        }
        Spacer(Modifier.height(3.dp));Label(text,12.sp,if(selected)FontWeight.Bold else FontWeight.SemiBold,color,lines=1)
    }
}

@Composable internal fun RecentsScreen(state:RecentsState,username:String,notice:String,onDismissNotice:()->Unit,contacts:Set<String>,enabled:Boolean,
    onSettings:()->Unit,onOpen:(CallGroup)->Unit,onClear:()->Unit,onCall:(CallGroup,Boolean)->Unit){
    RecentsList(state.calls,state.onlyMissed,state.loading,state.loaded,state.more,state.unsupported,username,notice,onDismissNotice,contacts,enabled,{state.filter(it)},{state.loadMore()},onSettings,onOpen,onClear,onCall)
}
/** Drawing only, so it can be tested without an account. */
@Composable internal fun RecentsList(calls:List<RecentCall>,onlyMissed:Boolean,loading:Boolean,loaded:Boolean,more:Boolean,unsupported:Boolean,username:String,notice:String,onDismissNotice:()->Unit,
    contacts:Set<String>,enabled:Boolean,onFilter:(Boolean)->Unit,onMore:()->Unit,onSettings:()->Unit,onOpen:(CallGroup)->Unit,onClear:()->Unit,onCall:(CallGroup,Boolean)->Unit,now:Long=System.currentTimeMillis()){
    val p=LocalPalette.current
    val days=remember(calls,now/3_600_000){RecentsText.days(calls,now)}
    val list=rememberLazyListState()
    val nearEnd by remember{derivedStateOf{val i=list.layoutInfo;(i.visibleItemsInfo.lastOrNull()?.index?:0)>=i.totalItemsCount-6}}
    LaunchedEffect(nearEnd,more,loading){if(nearEnd&&more&&!loading)onMore()}
    LazyColumn(Modifier.fillMaxSize().background(p.background),list,contentPadding=WindowInsets.safeDrawing.add(WindowInsets(20.dp,10.dp,20.dp,24.dp)).asPaddingValues()){
        item(key="top"){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Label("Recents",34.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()},lines=1)
                if(calls.isNotEmpty())TextAction("Clear",p.muted,onClick=onClear)
                Surface(onClick=onSettings,shape=CircleShape,color=Color.Transparent,modifier=Modifier.size(48.dp).semantics{contentDescription="Settings and your account"}){
                    Box(contentAlignment=Alignment.Center){InitialAvatar(username,44.dp)}
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if(p.dark)p.surface else p.track).padding(3.dp).selectableGroup()){
                listOf(false to "All",true to "Missed").forEach{(value,text)->
                    val on=onlyMissed==value
                    Box(Modifier.weight(1f).heightIn(min=42.dp).clip(RoundedCornerShape(13.dp)).background(if(on)p.selected else Color.Transparent).selectable(on,role=Role.RadioButton){onFilter(value)},contentAlignment=Alignment.Center){
                        Label(text,15.sp,FontWeight.SemiBold,if(on)p.onSelected else p.muted)
                    }
                }
            }
            if(notice.isNotEmpty()){Spacer(Modifier.height(14.dp));Notice(notice,onDismiss=onDismissNotice)}
        }
        if(calls.isEmpty())item(key="empty"){
            Column(Modifier.fillMaxWidth().padding(top=88.dp,start=20.dp,end=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                if(!loaded&&!unsupported){if(loading)CircularProgressIndicator(Modifier.size(34.dp),color=p.accent,strokeWidth=3.dp)}
                else{
                    Box(Modifier.size(92.dp).clip(CircleShape).background(p.surface),contentAlignment=Alignment.Center){Icon(if(onlyMissed)CallIcons.Missed else CallIcons.Recents,null,Modifier.size(40.dp),tint=p.accent)}
                    Spacer(Modifier.height(20.dp))
                    Label(if(unsupported)"Recents isn't ready yet" else if(onlyMissed)"No missed calls" else "No calls yet",21.sp,FontWeight.Bold,align=TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Label(if(unsupported)"Update the CaraTiempo website to version 0.6.0 to start keeping call history." else if(onlyMissed)"You're all caught up." else "Calls you make and receive will show up here, on every device you're signed in to.",16.sp,FontWeight.Normal,p.muted,align=TextAlign.Center)
                }
            }
        }
        days.forEach{day->
            item(key="d"+day.title){Label(day.title,15.sp,FontWeight.Bold,p.muted,Modifier.padding(top=24.dp,bottom=4.dp).semantics{heading()})}
            items(day.groups,key={it.key}){group->RecentRow(group,group!=day.groups.last(),!group.first.group&&group.person.id in contacts,enabled,{onOpen(group)}){onCall(group,group.first.video)}}
        }
        if(more)item(key="more"){Box(Modifier.fillMaxWidth().padding(20.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(Modifier.size(26.dp),color=p.accent,strokeWidth=3.dp)}}
    }
}
@Composable private fun arrow(c:RecentCall)=if(c.missed)CallIcons.Missed else if(c.outgoing)CallIcons.Outgoing else CallIcons.Incoming
@Composable private fun time(ms:Long)=DateFormat.getTimeFormat(LocalContext.current).format(Date(ms))

@Composable private fun RecentRow(group:CallGroup,divider:Boolean,contact:Boolean,enabled:Boolean,onOpen:()->Unit,onCall:()->Unit){
    val p=LocalPalette.current
    val c=group.first;val name=if(c.group)"Group call" else c.person.label
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClickLabel="Call details",onClick=onOpen),verticalAlignment=Alignment.CenterVertically){
        InitialAvatar(name,46.dp);Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)){
            Row(Modifier.heightIn(min=67.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Label(name+if(group.calls.size>1)" (${group.calls.size})" else "",17.sp,FontWeight.SemiBold,if(c.missed)p.danger else p.ink,lines=1)
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Icon(arrow(c),null,Modifier.size(15.dp),tint=if(c.missed)p.danger else p.muted);Spacer(Modifier.width(5.dp))
                        Icon(if(c.video)Icons.Rounded.Videocam else Icons.Rounded.Call,if(c.video)"Video call" else "Voice call",Modifier.size(15.dp),tint=p.muted);Spacer(Modifier.width(6.dp))
                        Label(RecentsText.status(c)+if(c.duration>0&&group.calls.size==1)", "+RecentsText.short(c.duration) else "",14.sp,FontWeight.Normal,p.muted,lines=1)
                    }
                }
                Spacer(Modifier.width(8.dp));Label(time(c.created),14.sp,FontWeight.Normal,p.muted,lines=1,tabular=true)
                if(contact){Spacer(Modifier.width(10.dp));RoundButton(if(c.video)Icons.Rounded.Videocam else Icons.Rounded.Call,if(c.video)"Video call $name" else "Call $name",enabled=enabled,iconSize=21.dp,onClick=onCall)}
            }
            if(divider)HorizontalDivider(color=p.line)
        }
    }
}

@Composable internal fun RecentSheet(group:CallGroup,contact:Boolean,onClose:()->Unit,onCall:(Boolean)->Unit,onDelete:(List<RecentCall>)->Unit){
    val p=LocalPalette.current
    val name=if(group.first.group)"Group call" else group.person.label
    val context=LocalContext.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,top=22.dp,bottom=16.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            InitialAvatar(name,64.dp);Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)){Label(name,24.sp,FontWeight.ExtraBold,lines=1,modifier=Modifier.semantics{heading()});Label(if(group.first.group)group.first.participants.joinToString(", ") else "@"+group.person.username,15.sp,color=p.muted,lines=1)}
            RoundButton(Icons.Rounded.Close,"Close",tint=p.muted,onClick=onClose)
        }
        Spacer(Modifier.height(20.dp))
        if(contact&&!group.first.group)Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PillButton("Voice",Modifier.weight(1f),Icons.Rounded.Call,p.button,p.ink){onCall(false)}
            PillButton("Video",Modifier.weight(1f),Icons.Rounded.Videocam){onCall(true)}
        }else Label(if(group.first.group)"Start another group call from Contacts." else "$name is not in your contacts, so you can't call back.",15.sp,FontWeight.Normal,p.muted)
        Spacer(Modifier.height(16.dp))
        group.calls.forEachIndexed{i,c->
            Row(Modifier.heightIn(min=66.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(arrow(c),null,Modifier.size(20.dp),tint=if(c.missed)p.danger else p.accent);Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)){
                    Label(RecentsText.full(c),16.sp,FontWeight.SemiBold,if(c.missed)p.danger else p.ink)
                    Label(DateFormat.getMediumDateFormat(context).format(Date(c.created))+", "+DateFormat.getTimeFormat(context).format(Date(c.created))+if(c.duration>0)"\nTalked for "+RecentsText.duration(c.duration) else "",14.sp,FontWeight.Normal,p.muted,tabular=true)
                }
                if(group.calls.size>1)RoundButton(CallIcons.Delete,"Delete this call",container=Color.Transparent,tint=p.muted,iconSize=21.dp){onDelete(listOf(c))}
            }
            if(i<group.calls.lastIndex)HorizontalDivider(Modifier.padding(start=34.dp),color=p.line)
        }
        Spacer(Modifier.height(6.dp))
        TextAction(if(group.calls.size>1)"Delete all ${group.calls.size} calls" else "Delete from Recents",p.danger,Modifier.fillMaxWidth()){onDelete(group.calls)}
    }
}
