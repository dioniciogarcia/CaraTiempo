package com.caratiempo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun shortName(q:Quality)=when(q){Quality.SAVER->"Saver";Quality.BALANCED->"Medium";Quality.HD->"High";Quality.MAX->"Max"}

@Composable internal fun SettingsScreen(username:String,alias:String,devices:List<Device>,wifi:Quality,mobile:Quality,roomSaved:Boolean,busy:Boolean,notice:String,
    onDismissNotice:()->Unit,onClose:()->Unit,onSignOut:()->Unit,onRemoveDevice:(Device)->Unit,onQuality:(Boolean,Quality)->Unit,onForgetRoom:()->Unit,onMicTest:()->Unit,systemEcho:Boolean,onSystemEcho:(Boolean)->Unit,notifications:@Composable ()->Unit,userId:String="",hasPhoto:Boolean=false,onPhoto:()->Unit={},onRemovePhoto:()->Unit={},heat:@Composable ()->Unit={},updates:@Composable ()->Unit){
    val p=LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.background).verticalScroll(rememberScrollState()).safeDrawingPadding().padding(start=20.dp,end=20.dp,top=10.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Label("Settings",34.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()},lines=1)
            RoundButton(Icons.Rounded.Close,"Close settings",tint=p.muted,onClick=onClose)
        }
        if(notice.isNotEmpty())Notice(notice,onDismiss=onDismissNotice)
        if(username.isNotEmpty())Group{
            Row(Modifier.heightIn(min=84.dp),verticalAlignment=Alignment.CenterVertically){
                PersonAvatar(userId,username,52.dp);Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)){Label(alias.ifBlank{displayName(username)},19.sp,FontWeight.Bold,lines=1);Label("@$username",14.sp,color=p.muted,lines=1)}
                TextAction("Sign out",p.danger,enabled=!busy,onClick=onSignOut)
            }
            HorizontalDivider(color=p.line)
            Label("Your contacts see your photo.",14.sp,FontWeight.Normal,p.muted,Modifier.padding(top=12.dp))
            Row(Modifier.offset(x=(-8).dp).padding(bottom=4.dp)){
                TextAction(if(hasPhoto)"Change photo" else "Add photo",enabled=!busy,onClick=onPhoto)
                if(hasPhoto)TextAction("Remove photo",p.muted,enabled=!busy,onClick=onRemovePhoto)
            }
        }
        Group{
            Column(Modifier.padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                QualityPicker("Quality on Wi-Fi",wifi){onQuality(true,it)}
                QualityPicker("Quality on mobile data",mobile){onQuality(false,it)}
                Label("This is the best quality a call may use. It adapts to the network by itself.",14.sp,FontWeight.Normal,p.muted)
            }
            HorizontalDivider(color=p.line)
            heat()
        }
        if(username.isNotEmpty())Group{notifications()}
        Group{
            SettingRow(Icons.Rounded.Mic,"Echo cancellation",if(systemEcho)"Device · next call" else "WebRTC · next call",true){
                TextAction(if(systemEcho)"Use WebRTC" else "Use device",onClick={onSystemEcho(!systemEcho)})
            }
            SettingRow(Icons.Rounded.Mic,"Microphone test","Record and play back locally",false){TextAction("Test",onClick=onMicTest)}
        }
        if(devices.isNotEmpty())Group{
            devices.forEachIndexed{i,d->
                SettingRow(deviceIcon(d.platform),d.name.ifBlank{"Unknown device"},if(d.current)"This phone" else "Signed in",i<devices.lastIndex){
                    if(!d.current)TextAction("Remove",enabled=!busy){onRemoveDevice(d)}
                }
            }
        }
        Group{
            updates()
            if(roomSaved){
                HorizontalDivider(Modifier.padding(start=37.dp),color=p.line)
                SettingRow(Icons.Outlined.Lock,"Room password","Saved on this phone",false){TextAction("Forget",onClick=onForgetRoom)}
            }
        }
    }
}
private fun deviceIcon(platform:String)=when(platform){"android"->Icons.Outlined.PhoneAndroid;"wear"->Icons.Outlined.Watch;"tv"->Icons.Outlined.Tv;"windows"->Icons.Outlined.Computer;else->Icons.Outlined.Language}
@Composable private fun Group(content:@Composable ColumnScope.()->Unit){
    val p=LocalPalette.current
    Surface(color=p.surface,contentColor=p.ink,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(horizontal=18.dp),content=content)}
}
@Composable internal fun SettingRow(icon:ImageVector,title:String,detail:String,divider:Boolean,action:@Composable ()->Unit){
    val p=LocalPalette.current
    Row(verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null,Modifier.size(23.dp),tint=p.accent);Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)){
            Row(Modifier.heightIn(min=64.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Label(title,16.sp,FontWeight.SemiBold);Label(detail,14.sp,FontWeight.Normal,p.muted)}
                action()
            }
            if(divider)HorizontalDivider(color=p.line)
        }
    }
}
@Composable private fun QualityPicker(label:String,selected:Quality,onPick:(Quality)->Unit)=
    Picker(label,"${selected.height}p, ${selected.fps} fps",listOf(Quality.SAVER,Quality.BALANCED,Quality.HD,Quality.MAX),selected,::shortName,onPick)
@Composable private fun <T> Picker(label:String,detail:String,options:List<T>,selected:T,name:(T)->String,onPick:(T)->Unit){
    val p=LocalPalette.current
    Column{
        Row(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalAlignment=Alignment.CenterVertically){
            Label(label,16.sp,FontWeight.SemiBold,modifier=Modifier.weight(1f))
            Label(detail,14.sp,FontWeight.Normal,p.muted)
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.track).padding(3.dp).selectableGroup()){
            options.forEach{q->
                val on=q==selected
                Box(Modifier.weight(1f).heightIn(min=44.dp).clip(RoundedCornerShape(13.dp)).background(if(on)p.selected else Color.Transparent)
                    .selectable(on,role=Role.RadioButton){onPick(q)},contentAlignment=Alignment.Center){
                    Label(name(q),14.sp,FontWeight.SemiBold,if(on)p.onSelected else p.muted,lines=1,align=TextAlign.Center)
                }
            }
        }
    }
}
/** Whether calls lower the video before the phone gets hot, and how early. */
@Composable internal fun HeatSetting(on:Boolean,sensitivity:HeatSensitivity,onToggle:(Boolean)->Unit,onSensitivity:(HeatSensitivity)->Unit){
    val p=LocalPalette.current
    Row(Modifier.fillMaxWidth().toggleable(on,role=Role.Switch,onValueChange=onToggle).heightIn(min=72.dp).padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Label("Adaptive thermal management",16.sp,FontWeight.SemiBold)
            Label(if(on)"Lowers video step by step when the phone gets warm, and raises it again once it cools" else "Off. Android still protects the phone when it gets very hot",14.sp,FontWeight.Normal,p.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(on,null,colors=SwitchDefaults.colors(checkedTrackColor=Blue,checkedThumbColor=Color.White,checkedBorderColor=Blue,uncheckedTrackColor=p.track,uncheckedThumbColor=p.muted,uncheckedBorderColor=p.muted))
    }
    if(on)Box(Modifier.padding(bottom=16.dp)){Picker("When to start",sensitivity.detail,HeatSensitivity.entries,sensitivity,{it.label},onSensitivity)}
}
