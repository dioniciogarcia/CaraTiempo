package com.caratiempo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Contents of the "Group call" sheet: two or three contacts, so four people with you. */
@Composable internal fun GroupPicker(people:List<Person>,busy:Boolean,message:String,onClose:()->Unit,onStart:(List<Person>,Boolean)->Unit){
    val p=LocalPalette.current
    var selected by remember{mutableStateOf(setOf<String>())}
    val contacts=remember(people){Tiles.find(people.filter{it.status=="accepted"},"")}
    val chosen=contacts.filter{it.id in selected}
    val ready=!busy&&chosen.size in 2..3
    Column(Modifier.fillMaxWidth().padding(start=22.dp,end=22.dp,top=22.dp,bottom=24.dp)){
        SheetTitle("Group call",onClose)
        Label("Select two or three contacts.",17.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,bottom=8.dp))
        // The buttons below stay in view however long the list is.
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
            contacts.forEach{u->
                val on=u.id in selected
                val free=!busy&&(on||chosen.size<3)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(on,enabled=free,role=Role.Checkbox){selected=if(it)selected+u.id else selected-u.id}
                    .alpha(if(free)1f else .5f).heightIn(min=70.dp),verticalAlignment=Alignment.CenterVertically){
                    PersonAvatar(u.id,u.label,52.dp);Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)){Label(u.label,18.sp,FontWeight.SemiBold,lines=1);Label("@"+u.username,14.sp,FontWeight.Normal,p.muted,lines=1)}
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(28.dp).clip(CircleShape).then(if(on)Modifier.background(Blue) else Modifier.border(2.dp,p.muted,CircleShape)),contentAlignment=Alignment.Center){
                        if(on)Icon(Icons.Rounded.Check,null,Modifier.size(19.dp),tint=Color.White)
                    }
                }
            }
        }
        if(message.isNotEmpty())Label(message,15.sp,color=p.danger,modifier=Modifier.padding(top=8.dp))
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PillButton("Video",Modifier.weight(1f),Icons.Rounded.Videocam,enabled=ready){onStart(chosen,true)}
            PillButton("Voice",Modifier.weight(1f),Icons.Rounded.Call,p.button,p.ink,enabled=ready){onStart(chosen,false)}
        }
    }
}
