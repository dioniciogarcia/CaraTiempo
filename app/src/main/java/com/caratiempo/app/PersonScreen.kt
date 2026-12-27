package com.caratiempo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PhotoGlass=Color(0x9E0C1426)

/** One contact: the photo fills the top and melts into the page. [calls] is null until it arrives. */
@Composable internal fun PersonScreen(person:Person,calls:List<RecentCall>?,notice:String,busy:Boolean,onDismissNotice:()->Unit,onBack:()->Unit,
    onCall:(Boolean)->Unit,onPin:(Boolean)->Unit,onPhoto:()->Unit,onRemovePhoto:()->Unit,onRemove:()->Unit){
    val p=LocalPalette.current
    val side=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    BoxWithConstraints(Modifier.fillMaxSize().background(p.background)){
        val top=(maxHeight*.56f).coerceIn(260.dp,560.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
            Box(Modifier.fillMaxWidth().height(top)){
                TileArt(person,190.sp,PhotoStore.FULL)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x59050810),.24f to Color.Transparent,.55f to Color.Transparent,1f to p.background)))
                Column(Modifier.align(Alignment.BottomStart).windowInsetsPadding(side).padding(horizontal=20.dp)){
                    Label(person.label,38.sp,FontWeight.ExtraBold,p.ink,Modifier.semantics{heading()},lines=2)
                    Label("@"+person.username,16.sp,color=p.muted,lines=1)
                }
            }
            Column(Modifier.widthIn(max=600.dp).windowInsetsPadding(side).padding(horizontal=20.dp).padding(top=18.dp)){
                if(notice.isNotEmpty()){Notice(notice,onDismiss=onDismissNotice);Spacer(Modifier.height(14.dp))}
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    PillButton("Video",Modifier.weight(1f),Icons.Rounded.Videocam,enabled=!busy){onCall(true)}
                    PillButton("Voice",Modifier.weight(1f),Icons.Rounded.Call,p.button,p.ink,enabled=!busy){onCall(false)}
                }
                var pinChoice by remember{mutableStateOf(false)}
                TextAction("Add to home screen",modifier=Modifier.fillMaxWidth().padding(top=8.dp),enabled=!busy,onClick={pinChoice=true})
                if(pinChoice)androidx.compose.material3.AlertDialog(onDismissRequest={pinChoice=false},title={androidx.compose.material3.Text("Quick call shortcut")},text={Column{
                    TextAction("Voice call",onClick={pinChoice=false;onPin(false)})
                    TextAction("Video call",onClick={pinChoice=false;onPin(true)})
                }},confirmButton={TextAction("Cancel",onClick={pinChoice=false})})
                if(calls!=null){
                    Column(Modifier.fillMaxWidth().padding(top=20.dp).clip(RoundedCornerShape(24.dp)).background(p.surface).padding(horizontal=18.dp,vertical=6.dp)){
                        Label("Recent calls",15.sp,FontWeight.Bold,modifier=Modifier.padding(top=10.dp,bottom=4.dp).semantics{heading()})
                        if(calls.isEmpty())Label("No calls yet",15.sp,FontWeight.Normal,p.muted,Modifier.padding(vertical=12.dp))
                        calls.forEachIndexed{i,c->CallRecord(c);if(i<calls.lastIndex)HorizontalDivider(color=p.line)}
                    }
                }
                Spacer(Modifier.height(14.dp))
                if(person.photoMine){
                    Label("Only you see this photo.",14.sp,FontWeight.Normal,p.muted,Modifier.fillMaxWidth(),align=TextAlign.Center)
                    TextAction("Remove photo",modifier=Modifier.fillMaxWidth(),enabled=!busy,onClick=onRemovePhoto)
                }
                TextAction("Remove contact",p.danger,Modifier.fillMaxWidth(),enabled=!busy,onClick=onRemove)
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing));Spacer(Modifier.height(20.dp))
            }
        }
        // Stays in place while the page scrolls.
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal)).padding(horizontal=16.dp,vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween){
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack,"Back",container=PhotoGlass,tint=Color.White,onClick=onBack)
            PillButton(if(person.photo.isEmpty())"Add photo" else "Change photo",container=PhotoGlass,height=44.dp,textSize=15.sp,enabled=!busy,onClick=onPhoto)
        }
    }
}

/** Contents of the "New call" sheet: everyone by name, plus the two ways to reach someone new. */
@Composable internal fun NewCallSheet(people:List<Person>,busy:Boolean,onClose:()->Unit,onLink:()->Unit,onAdd:()->Unit,onGroup:()->Unit,onCall:(Person,Boolean)->Unit){
    val p=LocalPalette.current
    var query by remember{mutableStateOf("")}
    val found=remember(people,query){Tiles.find(people,query)}
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start=22.dp,end=22.dp,top=22.dp,bottom=24.dp)){
        SheetTitle("New call",onClose)
        Spacer(Modifier.height(10.dp))
        Field("Name or username",query,{query=it},keyboard=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false,imeAction=ImeAction.Search),
            trailing={Icon(Icons.Rounded.Search,null,tint=p.muted)})
        Spacer(Modifier.height(6.dp))
        if(people.size>=2)SheetRow(CallIcons.People,"Group call",onGroup)
        SheetRow(Icons.Rounded.Link,"Call with a link",onLink)
        SheetRow(Icons.Outlined.PersonAdd,"Add contact",onAdd)
        HorizontalDivider(Modifier.padding(top=6.dp),color=p.line)
        found.forEach{u->
            val name=u.label
            Row(Modifier.fillMaxWidth().heightIn(min=76.dp),verticalAlignment=Alignment.CenterVertically){
                PersonAvatar(u.id,name,52.dp);Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)){Label(name,18.sp,FontWeight.SemiBold,lines=1);Label("@"+u.username,14.sp,FontWeight.Normal,p.muted,lines=1)}
                Spacer(Modifier.width(10.dp))
                RoundButton(Icons.Rounded.Call,"Call $name",enabled=!busy,iconSize=21.dp){onCall(u,false)}
                Spacer(Modifier.width(10.dp))
                RoundButton(Icons.Rounded.Videocam,"Video call $name",enabled=!busy,iconSize=23.dp){onCall(u,true)}
            }
        }
        if(found.isEmpty()&&query.isNotBlank())Label("No contact has that name.",16.sp,FontWeight.Normal,p.muted,Modifier.padding(top=16.dp))
    }
}
@Composable internal fun SheetTitle(text:String,onClose:()->Unit){
    Row(verticalAlignment=Alignment.CenterVertically){
        Label(text,26.sp,FontWeight.ExtraBold,modifier=Modifier.weight(1f).semantics{heading()})
        RoundButton(Icons.Rounded.Close,"Close",tint=LocalPalette.current.muted,onClick=onClose)
    }
}
@Composable private fun SheetRow(icon:ImageVector,text:String,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role=Role.Button,onClick=onClick).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null,Modifier.size(24.dp),tint=LocalPalette.current.accent);Spacer(Modifier.width(14.dp));Label(text,16.sp,FontWeight.SemiBold)
    }
}

