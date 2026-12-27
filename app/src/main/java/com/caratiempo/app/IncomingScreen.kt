package com.caratiempo.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val AnswerGreen=Color(0xFF1E9E54)
private val Soft=Color(0xFFD3DFF1)

@Composable internal fun IncomingScreen(call:Ringing,connecting:Boolean,onAccept:()->Unit,onDecline:()->Unit,onReply:(String)->Unit={}){
    var replying by remember(call.id){mutableStateOf(false)}
    val name=if(call.test)"Practice call" else call.label
    val kind=if(call.group){if(call.video)"Incoming group video call" else "Incoming group voice call"}else if(call.video)"Incoming video call" else "Incoming voice call"
    BoxWithConstraints(Modifier.fillMaxSize()){
        val compact=maxHeight<520.dp
        val face=if(compact)96.dp else (maxHeight*.21f).coerceIn(128.dp,184.dp)
        Night(.42f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66080D18),.35f to Color.Transparent,.62f to Color.Transparent,1f to Color(0xE6080D18))))
        val who:@Composable ()->Unit={
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(if(call.video)Icons.Rounded.Videocam else Icons.Rounded.Call,null,Modifier.size(20.dp),tint=Soft)
                Spacer(Modifier.width(8.dp));Label(if(connecting)"Connecting…" else kind,17.sp,color=Soft,lines=1)
            }
            Spacer(Modifier.height(if(compact)6.dp else 12.dp))
            Label(name,if(compact||name.length>12)30.sp else 42.sp,FontWeight.Bold,Color.White,lines=if(compact)1 else 2,align=TextAlign.Center,modifier=Modifier.semantics{heading()})
            Spacer(Modifier.height(4.dp))
            Label(if(call.test)"This is a test. No one is calling you." else "@"+call.username,16.sp,FontWeight.Normal,Soft,lines=2,align=TextAlign.Center)
        }
        val buttons:@Composable (Modifier)->Unit={place->
            Row(place,horizontalArrangement=Arrangement.SpaceBetween){
                CallButton(Icons.Rounded.CallEnd,"Decline",EndRed,Color.White,82.dp,37.dp,onClick=onDecline)
                if(connecting)Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.size(82.dp).clip(CircleShape).background(AnswerGreen.copy(alpha=.35f)),contentAlignment=Alignment.Center){CircularProgressIndicator(Modifier.size(34.dp),color=Color.White,strokeWidth=3.dp)}
                }else CallButton(if(call.video)Icons.Rounded.Videocam else Icons.Rounded.Call,"Accept",AnswerGreen,Color.White,82.dp,37.dp,onClick=onAccept)
            }
        }
        if(compact)Row(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=28.dp),verticalAlignment=Alignment.CenterVertically){
            Face(name,face,!connecting);Spacer(Modifier.width(26.dp))
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){who()}
            Spacer(Modifier.width(26.dp));Column(horizontalAlignment=Alignment.CenterHorizontally){buttons(Modifier.width(220.dp));if(!connecting&&!call.test&&!call.group)TextButton(onClick={replying=true}){Text("Reply & decline",color=Color.White)}}
        }else Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=40.dp,bottom=36.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Column(Modifier.padding(horizontal=24.dp),horizontalAlignment=Alignment.CenterHorizontally){who()}
            Spacer(Modifier.weight(.8f));Face(name,face,!connecting);Spacer(Modifier.weight(1.25f))
            buttons(Modifier.widthIn(max=360.dp).fillMaxWidth().padding(horizontal=42.dp))
            if(!connecting&&!call.test&&!call.group)TextButton(onClick={replying=true}){Text("Reply & decline",color=Color.White)}
        }
    }
    if(replying)AlertDialog(onDismissRequest={replying=false},title={Text("Reply and decline")},text={Column{QuickReplies.messages.forEach{(code,message)->TextButton(onClick={replying=false;onReply(code)},modifier=Modifier.fillMaxWidth()){Text(message,fontSize=18.sp)}}}},confirmButton={TextButton(onClick={replying=false}){Text("Cancel")}})
}
/** One slow ring leaves the picture. Only the drawing repeats, nothing is laid out again; it stops when animations are off. */
@Composable private fun Face(name:String,size:Dp,ringing:Boolean){
    val base=Modifier.size(size)
    val moving=if(!ringing)base else{
        val wave by rememberInfiniteTransition(label="ring").animateFloat(0f,1f,infiniteRepeatable(tween(2600,easing=LinearEasing),RepeatMode.Restart),label="ring")
        base.drawBehind{
            for(start in listOf(0f,.5f)){
                val t=(wave+start)%1f
                drawCircle(Color.White.copy(alpha=.15f*(1f-t)),radius=this.size.minDimension/2*(1f+.42f*t))
            }
        }
    }
    Box(moving,contentAlignment=Alignment.Center){InitialAvatar(name,size,Color(0xFF38517F),Color.White)}
}

