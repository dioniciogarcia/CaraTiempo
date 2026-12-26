package com.caratiempo.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The same colors as on the phone and the website, so a person looks the same everywhere. */
private val tones=listOf(0xFF3E6BB8 to 0xFF1C2F63,0xFF2E8C86 to 0xFF123F4A,0xFF8A55B5 to 0xFF3A2163,0xFFB5603F to 0xFF571F2B,0xFFB84A7A to 0xFF54204D,0xFF5B6B86 to 0xFF262F42)
internal fun tone(username:String)=username.codePoints().sum()%tones.size

/** The small line under the name. */
internal fun wifiText(phase:WifiPhase,calling:Boolean,joining:Boolean)=when{
    phase==WifiPhase.Unavailable->"No Wi-Fi"
    calling&&phase==WifiPhase.Ready->if(joining)"Joining…" else "Calling…"
    calling->if(joining)"Waiting for Wi-Fi to join…" else "Waiting for Wi-Fi to call…"
    phase==WifiPhase.Connecting->"Connecting to Wi-Fi…"
    phase==WifiPhase.Ready->"Wi-Fi ready"
    else->"Connects when you call"
}

/** One person, full screen. Wi-Fi gets ready while they are shown; [calling] means Call was already tapped. */
@Composable internal fun ProfileScreen(contact:Contact,phase:WifiPhase,calling:Boolean,joining:Boolean,notice:String,onCall:()->Unit,onPhone:()->Unit,onOptions:()->Unit,onCancel:()->Unit){
    val name=displayName(contact.name)
    val failed=phase==WifiPhase.Unavailable
    val (light,dark)=tones[tone(contact.username.ifBlank{contact.name})]
    Dial{u->
        // Two buttons must fit the smallest watch even with large text.
        val fitted=with(LocalDensity.current){minOf(16.sp.toPx(),(u*17).toPx()).toSp()}
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(light),Color(dark))))){
            Label(name.take(1).uppercase(),with(LocalDensity.current){(u*88).toSp()},FontWeight.Bold,Color.White.copy(alpha=.92f),Modifier.align(Alignment.TopCenter).padding(top=u*14).clearAndSetSemantics{})
        }
        // Drawn slightly taller than the screen and moved up, so the face stays above the name and buttons.
        Photo(contact,PhotoStore.FULL,Modifier.align(Alignment.BottomCenter).wrapContentHeight(Alignment.Bottom,unbounded=true).fillMaxWidth().height(u*270),bias=.25f,retry=phase==WifiPhase.Ready)
        val shade=Color(0xFF050910)
        Box(Modifier.fillMaxSize().background(shade.copy(alpha=if(failed).74f else if(calling).34f else 0f))
            .background(Brush.verticalGradient(.38f to Color.Transparent,.66f to shade.copy(alpha=.78f),1f to shade.copy(alpha=.95f))))
        if(calling&&!failed)CircularProgressIndicator(Modifier.fillMaxSize().padding(u*2).clearAndSetSemantics{},color=Sky,strokeWidth=u*4,trackColor=Color.White.copy(alpha=.19f),strokeCap=StrokeCap.Round)
        Column(Modifier.align(if(failed)Alignment.Center else Alignment.BottomCenter).padding(start=u*24,end=u*24,bottom=if(failed)0.dp else u*13),horizontalAlignment=Alignment.CenterHorizontally){
            Label(name,if(name.length<=13)23.sp else 17.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()},lines=2)
            Row(Modifier.padding(top=1.dp,bottom=if(failed)9.dp else 5.dp).semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                if(notice.isEmpty())when{
                    failed->WifiMark(Color(0xFFFFB4AB),true)
                    calling->Unit
                    phase==WifiPhase.Ready->WifiMark(Color(0xFF8FE3B0),false)
                    phase==WifiPhase.Connecting->CircularProgressIndicator(Modifier.size(11.dp).clearAndSetSemantics{},color=Sky,strokeWidth=2.dp,trackColor=Color.White.copy(alpha=.25f))
                }
                Label(notice.ifEmpty{wifiText(phase,calling,joining)},13.sp,FontWeight.SemiBold,Color(0xFFE3EBF8),lines=2)
            }
            when{
                failed->{
                    Pill(if(joining)"Join using phone" else "Call using phone",size=fitted,onClick=onPhone)
                    Spacer(Modifier.height(6.dp))
                    Pill("Wi-Fi options",RowBlue,size=fitted,onClick=onOptions)
                }
                calling->Pill("Cancel",Color(0xFF26334F),Modifier.widthIn(min=u*116),onClick=onCancel)
                else->Pill(if(joining)"Join" else "Call",modifier=Modifier.widthIn(min=u*116),icon=Icons.Rounded.Call,onClick=onCall)
            }
        }
    }
}
@Composable private fun WifiMark(color:Color,off:Boolean){
    Canvas(Modifier.size(14.dp)){
        val line=Stroke(size.width*.11f,cap=StrokeCap.Round);val low=Offset(size.width/2,size.height*.8f)
        for(part in listOf(.62f,.38f,.14f)){val r=size.width*part;drawArc(color,-135f,90f,false,Offset(low.x-r,low.y-r),Size(r*2,r*2),style=line)}
        if(off)drawLine(color,Offset(size.width*.14f,size.height*.1f),Offset(size.width*.86f,size.height*.9f),line.width,StrokeCap.Round)
    }
}
@Composable internal fun WifiOptions(notice:String,onRetry:()->Unit,onSettings:()->Unit,onBack:()->Unit){
    WatchList{
        item{Label("Wi-Fi options",17.sp,FontWeight.Bold,modifier=Modifier.semantics{heading()})}
        item{Label(notice.ifEmpty{"The watch has no internet over Wi-Fi."},13.sp,color=Quiet,lines=4,modifier=Modifier.padding(horizontal=14.dp,vertical=3.dp))}
        item{Pill("Try again",onClick=onRetry)}
        item{Pill("Wi-Fi settings",RowBlue,onClick=onSettings)}
        item{Pill("Back",RowBlue,onClick=onBack)}
    }
}
