package com.caratiempo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colors shared with the TirsoVuelos family. */
internal data class Palette(
    val dark:Boolean,val background:Color,val surface:Color,val ink:Color,val muted:Color,val line:Color,
    val button:Color,val accent:Color,val avatar:Color,val onAvatar:Color,val selected:Color,val onSelected:Color,val track:Color,val danger:Color
)
internal val Blue=Color(0xFF1565E0)
internal val EndRed=Color(0xFFD12C2C)
internal val CallInk=Color(0xFF0F172A)
internal val DarkPalette=Palette(true,background=Color(0xFF080D18),surface=Color(0xFF141D2E),ink=Color(0xFFF2F6FC),muted=Color(0xFFA9B6CA),line=Color(0xFF24314A),
    button=Color(0xFF1B2740),accent=Color(0xFF6FB0FF),avatar=Color(0xFF2A4372),onAvatar=Color(0xFFE3EEFF),selected=Color(0xFF3A4C6F),onSelected=Color.White,track=Color(0xFF0B1220),danger=Color(0xFFFF8A80))
internal val LightPalette=Palette(false,background=Color.White,surface=Color(0xFFF1F4F9),ink=CallInk,muted=Color(0xFF5B6779),line=Color(0xFFE1E6EF),
    button=Color(0xFFEAF1FD),accent=Blue,avatar=Color(0xFFD5E4FB),onAvatar=Color(0xFF0B2E6F),selected=Color.White,onSelected=Blue,track=Color(0xFFE1E7F1),danger=EndRed)
internal val LocalPalette=staticCompositionLocalOf{DarkPalette}

internal val Jakarta=FontFamily(
    Font(R.font.jakarta_regular,FontWeight.Normal),Font(R.font.jakarta_medium,FontWeight.Medium),
    Font(R.font.jakarta_semibold,FontWeight.SemiBold),Font(R.font.jakarta_bold,FontWeight.Bold),
    Font(R.font.jakarta_extrabold,FontWeight.ExtraBold)
)

@Composable internal fun CaraTheme(dark:Boolean=isSystemInDarkTheme(),content:@Composable ()->Unit){
    val p=if(dark)DarkPalette else LightPalette
    val base=if(dark)darkColorScheme() else lightColorScheme()
    val scheme=base.copy(primary=if(dark)p.accent else Blue,onPrimary=if(dark)Color(0xFF002D62) else Color.White,
        background=p.background,onBackground=p.ink,surface=p.surface,onSurface=p.ink,onSurfaceVariant=p.muted,
        surfaceContainer=p.surface,surfaceContainerHigh=p.surface,surfaceContainerLow=p.surface,error=p.danger)
    val type=Typography().run{copy(bodyLarge=bodyLarge.copy(fontFamily=Jakarta),bodyMedium=bodyMedium.copy(fontFamily=Jakarta),
        titleMedium=titleMedium.copy(fontFamily=Jakarta),headlineSmall=headlineSmall.copy(fontFamily=Jakarta),labelLarge=labelLarge.copy(fontFamily=Jakarta))}
    MaterialTheme(colorScheme=scheme,typography=type){
        CompositionLocalProvider(LocalPalette provides p,LocalContentColor provides p.ink){content()}
    }
}

@Composable internal fun Label(text:String,size:TextUnit,weight:FontWeight=FontWeight.Medium,color:Color=LocalContentColor.current,
    modifier:Modifier=Modifier,lines:Int=Int.MAX_VALUE,align:androidx.compose.ui.text.style.TextAlign?=null,tabular:Boolean=false){
    Text(text,modifier=modifier,color=color,maxLines=lines,overflow=TextOverflow.Ellipsis,textAlign=align,
        style=TextStyle(fontFamily=Jakarta,fontSize=size,fontWeight=weight,lineHeight=size*1.32f,
            letterSpacing=if(size.value>=26)(-.026f*size.value).sp else if(size.value>=18)(-.2).sp else 0.sp,
            fontFeatureSettings=if(tabular)"tnum" else null,platformStyle=PlatformTextStyle(includeFontPadding=false)))
}

/** Usernames are stored in lower case; show them as a name. */
internal fun displayName(username:String)=username.replaceFirstChar{it.uppercaseChar()}

@Composable internal fun InitialAvatar(name:String,size:Dp,background:Color=LocalPalette.current.avatar,color:Color=LocalPalette.current.onAvatar){
    Box(Modifier.size(size).clip(CircleShape).background(background).clearAndSetSemantics{},contentAlignment=Alignment.Center){
        // The initial follows the circle, not the system text size.
        val letter=with(LocalDensity.current){(size*.4f).toSp()}
        Text(name.take(1).uppercase(),color=color,style=TextStyle(fontFamily=Jakarta,fontSize=letter,fontWeight=FontWeight.SemiBold,platformStyle=PlatformTextStyle(includeFontPadding=false)))
    }
}

@Composable internal fun RoundButton(icon:ImageVector,label:String,modifier:Modifier=Modifier,size:Dp=44.dp,iconSize:Dp=22.dp,
    container:Color=LocalPalette.current.button,tint:Color=LocalPalette.current.accent,enabled:Boolean=true,onClick:()->Unit){
    Surface(onClick=onClick,enabled=enabled,shape=CircleShape,color=container,contentColor=tint,modifier=modifier.size(size)){
        Box(contentAlignment=Alignment.Center){Icon(icon,label,Modifier.size(iconSize),tint=if(enabled)tint else tint.copy(alpha=.45f))}
    }
}

@Composable internal fun PillButton(text:String,modifier:Modifier=Modifier,icon:ImageVector?=null,container:Color=Blue,content:Color=Color.White,
    height:Dp=56.dp,textSize:TextUnit=16.sp,enabled:Boolean=true,onClick:()->Unit){
    Button(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(50),modifier=modifier.heightIn(min=height),
        contentPadding=PaddingValues(horizontal=18.dp,vertical=8.dp),
        colors=ButtonDefaults.buttonColors(containerColor=container,contentColor=content,disabledContainerColor=container.copy(alpha=.4f),disabledContentColor=content.copy(alpha=.6f))){
        if(icon!=null){Icon(icon,null,Modifier.size(21.dp));Spacer(Modifier.width(9.dp))}
        Label(text,textSize,FontWeight.SemiBold,lines=1)
    }
}

@Composable internal fun TextAction(text:String,color:Color=LocalPalette.current.accent,modifier:Modifier=Modifier,enabled:Boolean=true,onClick:()->Unit){
    TextButton(onClick=onClick,enabled=enabled,modifier=modifier.heightIn(min=44.dp),contentPadding=PaddingValues(horizontal=8.dp)){
        Label(text,15.sp,FontWeight.SemiBold,if(enabled)color else color.copy(alpha=.45f),lines=1)
    }
}

@Composable internal fun Field(label:String,value:String,onValue:(String)->Unit,modifier:Modifier=Modifier,
    transformation:VisualTransformation=VisualTransformation.None,keyboard:KeyboardOptions=KeyboardOptions.Default,actions:KeyboardActions=KeyboardActions.Default,
    trailing:(@Composable ()->Unit)?=null){
    val p=LocalPalette.current
    OutlinedTextField(value,onValue,modifier.fillMaxWidth(),label={Text(label,fontFamily=Jakarta)},singleLine=true,shape=RoundedCornerShape(18.dp),
        textStyle=TextStyle(fontFamily=Jakarta,fontSize=17.sp,fontWeight=FontWeight.Medium,color=p.ink),
        visualTransformation=transformation,keyboardOptions=keyboard,keyboardActions=actions,trailingIcon=trailing,
        colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=p.accent,unfocusedBorderColor=p.muted.copy(alpha=.5f),
            focusedLabelColor=p.accent,unfocusedLabelColor=p.muted,cursorColor=p.accent,focusedTextColor=p.ink,unfocusedTextColor=p.ink,
            focusedContainerColor=p.background.copy(alpha=.5f),unfocusedContainerColor=p.background.copy(alpha=.5f)))
}
