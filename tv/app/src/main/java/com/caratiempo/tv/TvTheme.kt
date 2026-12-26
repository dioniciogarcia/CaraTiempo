package com.caratiempo.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The website's dark colors. */
internal val Blue=Color(0xFF1565E0)
internal val EndRed=Color(0xFFD12C2C)
internal val Ink=Color(0xFFF2F6FC)
internal val Muted=Color(0xFFA9B6CA)
internal val Side=Color(0xFF0E1524)
internal val Selected=Color(0xFF1B2A47)
internal val Panel=Color(0xFF141D2E)
internal val Sheet=Color(0xFF162136)
internal val Quiet=Color(0xFF1B2740)
internal val Line=Color(0xFF24314A)
internal val Sky=Color(0xFF6FB0FF)
internal val Danger=Color(0xFFFF8A80)
private val Avatar=Color(0xFF2A4372)
internal val Jakarta=FontFamily(Font(R.font.jakarta_regular,FontWeight.Normal),Font(R.font.jakarta_medium,FontWeight.Medium),Font(R.font.jakarta_semibold,FontWeight.SemiBold),Font(R.font.jakarta_bold,FontWeight.Bold),Font(R.font.jakarta_extrabold,FontWeight.ExtraBold))
/** Text never sits closer to the edge than this; some televisions cut off the border of the picture. */
internal val SafeX=44.dp
internal val SafeY=27.dp

internal fun textStyle(size:TextUnit,weight:FontWeight,color:Color)=TextStyle(fontFamily=Jakarta,fontSize=size,fontWeight=weight,color=color,lineHeight=size*1.3f,
    letterSpacing=if(size.value>=24)(-.6).sp else 0.sp,fontFeatureSettings="tnum",platformStyle=PlatformTextStyle(includeFontPadding=false))
@Composable internal fun Label(text:String,size:TextUnit,weight:FontWeight=FontWeight.Medium,color:Color=Ink,modifier:Modifier=Modifier,lines:Int=Int.MAX_VALUE,align:TextAlign=TextAlign.Start){
    Text(text,modifier=modifier,maxLines=lines,overflow=TextOverflow.Ellipsis,textAlign=align,style=textStyle(size,weight,color))
}
internal fun displayName(username:String)=username.replaceFirstChar{it.uppercaseChar()}

/** Remembers what the remote was pointing at, so closing a screen returns to the same place. */
internal class FocusMap{
    private val known=mutableMapOf<String,FocusRequester>()
    var last=""
    fun of(key:String)=known.getOrPut(key){FocusRequester()}
    /** The first key gets a few frames to appear before the others are tried. */
    suspend fun go(vararg keys:String){
        repeat(12){frame->
            withFrameNanos{}
            for(key in if(frame<4)keys.take(1) else keys.toList())if(key in known&&runCatching{of(key).requestFocus()}.isSuccess&&last==key)return
        }
    }
}
internal val LocalFocus=staticCompositionLocalOf{FocusMap()}
@Composable internal fun Modifier.remoteKey(key:String,onFocus:(Boolean)->Unit={}):Modifier{
    val map=LocalFocus.current
    return focusRequester(map.of(key)).onFocusChanged{if(it.isFocused)map.last=key;onFocus(it.isFocused)}
}
/** Anything the remote can press. A white outline shows where you are; nothing is ever disabled, because that would lose your place. */
@Composable internal fun Press(key:String,label:String,shape:Shape,modifier:Modifier=Modifier,grow:Float=1f,gap:Dp=0.dp,ring:Dp=3.dp,fill:Color=Color.Transparent,onFocus:(Boolean)->Unit={},onClick:()->Unit,content:@Composable BoxScope.(Boolean)->Unit){
    var focused by remember{mutableStateOf(false)}
    val size by animateFloatAsState(if(focused)grow else 1f,label="focus")
    Box(modifier.scale(size).border(ring,if(focused)Color.White else Color.Transparent,shape).padding(gap).clip(shape).background(fill)
        .remoteKey(key){focused=it;onFocus(it)}.semantics{contentDescription=label}
        .clickable(remember{MutableInteractionSource()},null,role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center){content(focused)}
}
@Composable internal fun Pill(key:String,text:String,modifier:Modifier=Modifier,icon:ImageVector?=null,container:Color=Blue,tint:Color=Color.White,height:Dp=48.dp,active:Boolean=true,onClick:()->Unit){
    Press(key,text,CircleShape,modifier,1.04f,5.dp,fill=container,onClick=onClick){
        Row(Modifier.heightIn(min=height).padding(horizontal=22.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
            val shown=if(active)tint else tint.copy(alpha=.55f)
            if(icon!=null){Icon(icon,null,Modifier.size(21.dp),tint=shown);Spacer(Modifier.width(9.dp))}
            Label(text,16.sp,FontWeight.SemiBold,shown,lines=1)
        }
    }
}

private val tones=listOf(0xFF3E6BB8 to 0xFF1C2F63,0xFF2E8C86 to 0xFF123F4A,0xFF8A55B5 to 0xFF3A2163,0xFFB5603F to 0xFF571F2B,0xFFB84A7A to 0xFF54204D,0xFF5B6B86 to 0xFF262F42)
/** Photo or letter of a person, filling the box it is in. Every person keeps one color on all devices. */
@Composable internal fun BoxScope.Art(person:Person,letter:Dp,edge:Int,letterColor:Color=Color(0xEBFFFFFF),bias:Float=-.4f){
    val (from,to)=tones[Tiles.tone(person.username)]
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(from),Color(to)))).clearAndSetSemantics{},contentAlignment=Alignment.Center){
        Label(person.label.take(1).uppercase(),with(androidx.compose.ui.platform.LocalDensity.current){letter.toSp()},FontWeight.Bold,letterColor)
    }
    Photo(person,edge,Modifier.matchParentSize(),bias)
}
@Composable internal fun PersonAvatar(person:Person,size:Dp,background:Color=Avatar){
    Box(Modifier.size(size).clip(CircleShape).background(background).clearAndSetSemantics{},contentAlignment=Alignment.Center){
        Label(person.label.take(1).uppercase(),with(androidx.compose.ui.platform.LocalDensity.current){(size*.42f).toSp()},FontWeight.SemiBold,Color(0xFFE3EEFF))
        Photo(person,if(size>80.dp)PhotoStore.TILE else PhotoStore.AVATAR,Modifier.matchParentSize())
    }
}
@Composable internal fun Group(modifier:Modifier=Modifier,color:Color=Panel,content:@Composable ColumnScope.()->Unit){
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(color).padding(horizontal=20.dp,vertical=8.dp),content=content)
}
