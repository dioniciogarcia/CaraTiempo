package com.caratiempo.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal class UpdateActions(val close:()->Unit,val check:()->Unit,val update:(UpdateRelease)->Unit,val cancel:()->Unit,val install:()->Unit,val allow:()->Unit)

@Composable internal fun UpdateScreen(step:UpdateStep,version:String,mobileData:Boolean,actions:UpdateActions){
    val p=LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.background).safeDrawingPadding().padding(start=20.dp,end=20.dp,top=10.dp,bottom=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){RoundButton(Icons.Rounded.Close,"Close updates",tint=p.muted,onClick=actions.close)}
        Column(Modifier.widthIn(max=460.dp).weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
            Spacer(Modifier.height(36.dp))
            Box(contentAlignment=Alignment.BottomEnd){
                Box(Modifier.padding(6.dp).size(96.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF0B2E6F)),contentAlignment=Alignment.Center){Icon(Icons.Rounded.Videocam,null,Modifier.size(50.dp),tint=Color.White)}
                if(step is UpdateStep.Current)Box(Modifier.size(36.dp).clip(CircleShape).background(p.background).padding(3.dp).clip(CircleShape).background(Blue),contentAlignment=Alignment.Center){Icon(Icons.Rounded.Check,null,Modifier.size(20.dp),tint=Color.White)}
            }
            Spacer(Modifier.height(22.dp))
            val (title,detail)=words(step,version)
            Label(title,28.sp,FontWeight.ExtraBold,align=TextAlign.Center,modifier=Modifier.semantics{heading();liveRegion=LiveRegionMode.Polite})
            if(detail.isNotEmpty())Label(detail,16.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,start=12.dp,end=12.dp),align=TextAlign.Center)
            Progress(step)
            val notes=when(step){is UpdateStep.Available->step.release.notes;is UpdateStep.Downloading->step.release.notes;is UpdateStep.Ready->if(step.needsPermission)emptyList() else step.release.notes;else->emptyList()}
            if(notes.isNotEmpty())Surface(color=p.surface,contentColor=p.ink,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().padding(top=28.dp)){
                Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Label("What's new",17.sp,FontWeight.Bold)
                    notes.forEach{note->Row{
                        Box(Modifier.padding(top=8.dp).size(6.dp).clip(CircleShape).background(p.accent));Spacer(Modifier.width(12.dp));Label(note,15.sp,FontWeight.Normal)
                    }}
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Column(Modifier.widthIn(max=460.dp).fillMaxWidth().padding(top=12.dp),horizontalAlignment=Alignment.CenterHorizontally){
            val wide=Modifier.fillMaxWidth()
            when(step){
                is UpdateStep.Idle,is UpdateStep.Current->PillButton("Check again",wide,container=p.button,content=p.ink,onClick=actions.check)
                is UpdateStep.Checking,is UpdateStep.Verifying->Unit
                is UpdateStep.Available->{
                    if(mobileData)Label("You're on mobile data. This uses ${UpdateRules.megabytes(step.release.size)}.",14.sp,FontWeight.Normal,p.muted,Modifier.padding(bottom=12.dp),align=TextAlign.Center)
                    PillButton("Update now",wide,onClick={actions.update(step.release)});TextAction("Later",p.muted,wide.padding(top=4.dp),onClick=actions.close)
                }
                is UpdateStep.Downloading->PillButton("Cancel",wide,container=p.button,content=p.ink,onClick=actions.cancel)
                is UpdateStep.Ready->if(step.needsPermission)PillButton("Open Android settings",wide,onClick=actions.allow) else PillButton("Install",wide,onClick=actions.install)
                is UpdateStep.Installing->TextAction("Nothing happening? Try again",p.muted,wide,onClick=actions.install)
                is UpdateStep.Failed->{
                    PillButton("Try again",wide,onClick={step.release?.let(actions.update)?:actions.check()});TextAction("Later",p.muted,wide.padding(top=4.dp),onClick=actions.close)
                }
            }
        }
    }
}
private fun words(step:UpdateStep,version:String):Pair<String,String> = when(step){
    is UpdateStep.Idle->"CaraTiempo $version" to ""
    is UpdateStep.Checking->"Checking for updates…" to "You have version $version"
    is UpdateStep.Current->"You're up to date" to "CaraTiempo $version is the newest version."
    is UpdateStep.Available->"CaraTiempo ${step.release.version} is available" to "You have $version. The download is ${UpdateRules.megabytes(step.release.size)}."
    is UpdateStep.Downloading->"Downloading ${step.release.version}" to "You can keep using the app."
    is UpdateStep.Verifying->"Checking the download…" to "Making sure it's safe to install."
    is UpdateStep.Ready->if(step.needsPermission)"One permission needed" to "Android asks before an app can update itself. Turn on \"Allow from this source\" for CaraTiempo, then come back." else "Ready to install" to "CaraTiempo will close for a few seconds while it updates."
    is UpdateStep.Installing->"Installing ${step.release.version}…" to "CaraTiempo will close by itself. If Android asks, tap Update. Then open the app again."
    is UpdateStep.Failed->(if(step.release==null)"Couldn't check for updates" else "The update didn't finish") to step.message
}
@Composable private fun Progress(step:UpdateStep){
    val p=LocalPalette.current
    val bar=Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
    when(step){
        is UpdateStep.Checking,is UpdateStep.Verifying,is UpdateStep.Installing->LinearProgressIndicator(Modifier.padding(top=32.dp).then(bar),color=p.accent,trackColor=p.surface,strokeCap=StrokeCap.Round,gapSize=0.dp)
        is UpdateStep.Downloading->{
            val part=(step.done.toFloat()/step.release.size).coerceIn(0f,1f)
            val shown by animateFloatAsState(part,tween(180,easing=LinearEasing),label="download")
            Column(Modifier.fillMaxWidth().padding(top=28.dp)){
                Label("${(part*100).toInt()}%",44.sp,FontWeight.Bold,modifier=Modifier.fillMaxWidth(),align=TextAlign.Center,tabular=true)
                LinearProgressIndicator({shown},Modifier.padding(top=14.dp,bottom=10.dp).then(bar),color=p.accent,trackColor=p.surface,strokeCap=StrokeCap.Round,gapSize=0.dp,drawStopIndicator={})
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Label("${step.done/1_000_000} of ${UpdateRules.megabytes(step.release.size)}",14.sp,color=p.muted,tabular=true)
                    Label(UpdateRules.timeLeft(step.release.size-step.done,step.perSecond),14.sp,color=p.muted)
                }
            }
        }
        else->Unit
    }
}

/** The line in Settings that opens the update screen. */
@Composable internal fun UpdateRow(step:UpdateStep,version:String,onOpen:()->Unit){
    val detail=when(step){
        is UpdateStep.Available->"Version ${step.release.version} is available"
        is UpdateStep.Downloading->"Downloading, ${step.done*100/step.release.size}%"
        is UpdateStep.Ready->"Version ${step.release.version} is ready to install"
        is UpdateStep.Current->"Up to date"
        is UpdateStep.Failed->"The last try didn't finish"
        else->"App updates"
    }
    SettingRow(Icons.Outlined.FileDownload,"Version $version",detail,false){
        when(step){
            is UpdateStep.Available->PillButton("Update",height=44.dp,textSize=15.sp,onClick=onOpen)
            is UpdateStep.Ready->PillButton("Install",height=44.dp,textSize=15.sp,onClick=onOpen)
            is UpdateStep.Downloading->TextAction("View",onClick=onOpen)
            else->TextAction("Check for updates",onClick=onOpen)
        }
    }
}
/** Shown above the contacts only when there is something to do. */
@Composable internal fun UpdateBanner(step:UpdateStep,onOpen:()->Unit){
    val p=LocalPalette.current
    val (title,button)=when(step){
        is UpdateStep.Available->"CaraTiempo ${step.release.version} is available" to "Update"
        is UpdateStep.Ready->"CaraTiempo ${step.release.version} is ready" to "Install"
        is UpdateStep.Downloading->"Downloading update" to "View"
        else->return
    }
    Surface(color=p.surface,contentColor=p.ink,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth().padding(top=14.dp).animateContentSize()){
        Column(Modifier.padding(start=16.dp,end=12.dp,top=10.dp,bottom=10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Outlined.FileDownload,null,Modifier.size(24.dp),tint=p.accent);Spacer(Modifier.width(12.dp))
                Label(title,15.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f));Spacer(Modifier.width(8.dp))
                if(step is UpdateStep.Downloading)TextAction("${step.done*100/step.release.size}%",onClick=onOpen) else PillButton(button,height=44.dp,textSize=15.sp,onClick=onOpen)
            }
            if(step is UpdateStep.Downloading)LinearProgressIndicator({(step.done.toFloat()/step.release.size).coerceIn(0f,1f)},Modifier.fillMaxWidth().padding(end=4.dp,top=4.dp,bottom=6.dp).height(5.dp),color=p.accent,trackColor=p.track,strokeCap=StrokeCap.Round,gapSize=0.dp,drawStopIndicator={})
        }
    }
}
