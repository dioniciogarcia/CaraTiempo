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
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal class GroupActions(val mute:()->Unit,val route:(Int)->Unit,val camera:()->Unit,val flip:()->Unit,val add:(()->Unit)?,val minimize:(()->Unit)?,val end:()->Unit)

/** Draws every group call. The video pictures are passed in so the layout can be tested without a camera. */
@Composable internal fun GroupScreen(state:NativeGroupState,actions:GroupActions,video:@Composable (GroupTile)->Unit){
    Box(Modifier.fillMaxSize().background(Color(0xFF080D18))){
        Night(.62f)
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()){
            val wide=maxWidth>maxHeight
            val tiles:@Composable (Modifier)->Unit={place->
                // Two people sit one above the other on an upright phone, and side by side when it lies down.
                val rows=when{state.tiles.size<=1->listOf(state.tiles);state.tiles.size==2&&!wide->state.tiles.chunked(1);else->state.tiles.chunked(2)}
                Column(place,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    rows.forEach{row->Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        row.forEach{tile->key(tile.id){Tile(tile,state,actions,video,Modifier.weight(1f).fillMaxHeight())}}
                    }}
                }
            }
            val head:@Composable (Modifier)->Unit={place->
                Row(place.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Label(if(state.video)"Group video call" else "Group call",22.sp,FontWeight.Bold,Color.White,Modifier.semantics{heading()},lines=1)
                        Row{
                            if(state.started>0){Elapsed(state.started,15.sp);Label(" · ",15.sp,color=Quiet)}
                            Label(state.notice.ifEmpty{state.status},15.sp,color=Quiet,lines=1,modifier=Modifier.weight(1f,fill=false))
                        }
                    }
                    actions.minimize?.let{RoundButton(Icons.Rounded.KeyboardArrowDown,"Minimize",container=Idle,tint=Color.White,onClick=it)}
                }
            }
            val controls:@Composable (Modifier)->Unit={place->
                Column(place,horizontalAlignment=Alignment.CenterHorizontally){
                    if(state.cooling)HeatNote(Modifier.padding(bottom=8.dp))
                    Surface(color=Glass,shape=RoundedCornerShape(38.dp),modifier=Modifier.fillMaxWidth()){
                        Row(Modifier.padding(horizontal=6.dp,vertical=14.dp),horizontalArrangement=Arrangement.SpaceAround){
                            RouteButton(state.route,state.routeKind,state.routes,actions.route,54.dp,62.dp)
                            CameraButton(state.camera,actions.camera,54.dp,62.dp)
                            MuteButton(state.muted,actions.mute,54.dp,62.dp)
                            actions.add?.let{CallButton(CallIcons.PersonAdd,"Add",Idle,Color.White,54.dp,24.dp,state.free>0,62.dp,it)}
                            CallButton(Icons.Rounded.CallEnd,"Leave",EndRed,Color.White,54.dp,26.dp,width=62.dp,onClick=actions.end)
                        }
                    }
                }
            }
            if(wide)Row(Modifier.fillMaxSize().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                tiles(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(336.dp).fillMaxHeight(),verticalArrangement=Arrangement.SpaceBetween){head(Modifier);controls(Modifier)}
            }else Column(Modifier.fillMaxSize().padding(horizontal=14.dp)){
                head(Modifier.padding(start=6.dp,top=10.dp,bottom=12.dp));tiles(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.align(Alignment.CenterHorizontally).widthIn(max=460.dp).padding(vertical=12.dp))
            }
        }
    }
}
@Composable private fun Tile(tile:GroupTile,state:NativeGroupState,actions:GroupActions,video:@Composable (GroupTile)->Unit,place:Modifier){
    val shape=RoundedCornerShape(26.dp);val talking=state.speaker==tile.id
    Box(place.clip(shape).background(Color.White.copy(alpha=.1f)).then(if(talking)Modifier.border(3.dp,Color(0xFF8DEBC1),shape) else Modifier),contentAlignment=Alignment.Center){
        if(tile.camera)Box(Modifier.fillMaxSize().then(if(tile.state.isEmpty())Modifier else Modifier.alpha(.45f))){video(tile)}
        else BoxWithConstraints(contentAlignment=Alignment.Center){PersonAvatar(tile.id,tile.name,minOf(maxWidth,maxHeight,300.dp)*.42f)}
        if(tile.state.isNotEmpty())Surface(color=Glass,shape=RoundedCornerShape(50),modifier=Modifier.align(Alignment.TopCenter).padding(top=10.dp)){Label(tile.state,13.sp,color=Color.White,lines=1,modifier=Modifier.padding(horizontal=12.dp,vertical=6.dp))}
        Surface(color=Glass,shape=RoundedCornerShape(50),modifier=Modifier.align(Alignment.BottomStart).padding(10.dp)){
            Label(tile.name+if(talking)" · Speaking" else "",13.sp,FontWeight.SemiBold,Color.White,Modifier.padding(horizontal=12.dp,vertical=6.dp),lines=1)
        }
        if(tile.local&&tile.camera)RoundButton(Icons.Rounded.Cameraswitch,"Flip camera",Modifier.align(Alignment.TopEnd).padding(8.dp),container=Glass,tint=Color.White,iconSize=20.dp,enabled=!state.switching,onClick=actions.flip)
    }
}

/** The running group call, for any screen that shows it. [canAdd] is off over the lock screen, which must not show contacts. */
@Composable internal fun ActiveGroup(state:NativeGroupState,canAdd:Boolean,camera:()->Unit,minimize:(()->Unit)?){
    val engine=NativeGroups.engine
    val context=LocalContext.current
    var adding by remember{mutableStateOf(false)}
    LifecycleStartEffect(Unit){NativeGroups.visible=true;onStopOrDispose{NativeGroups.visible=false}}
    GroupScreen(state,GroupActions(mute={engine?.mute()},route={engine?.route(it)},camera=camera,flip={engine?.flip()},add=if(canAdd)({adding=true}) else null,minimize=minimize,end={engine?.finish()})){
        it.track?.let{track->SmallVideo(track,it.local&&state.front)}
    }
    if(adding)AddPeopleSheet(state.free,state.present,{adding=false}){ids->
        AccountApi.request("groups/invite",SecretStore.read(context,"account_session"),JSONObject().put("id",state.room).put("ids",JSONArray(ids)))
    }
}
/** In the small window there is only room for one picture: whoever is talking, or else the first other person. */
@Composable internal fun GroupPip(state:NativeGroupState){
    val others=state.tiles.filterNot{it.local}
    val tile=others.firstOrNull{it.id==state.speaker&&it.camera}?:others.firstOrNull{it.camera}?:others.firstOrNull{it.id==state.speaker}?:others.firstOrNull()?:state.tiles.firstOrNull()?:return
    Box(Modifier.fillMaxSize().background(Color(0xFF101A2C)),contentAlignment=Alignment.Center){
        val track=tile.track
        if(tile.camera&&track!=null)key(tile.id){SmallVideo(track,tile.local&&state.front)}
        else Column(horizontalAlignment=Alignment.CenterHorizontally){PersonAvatar(tile.id,tile.name,64.dp);Label(tile.name,14.sp,color=Color.White,lines=1,modifier=Modifier.padding(top=8.dp))}
    }
}

/** Loads the contacts and sends the invitations. [send] throws when the server says no. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AddPeopleSheet(max:Int,exclude:Set<String>,onClose:()->Unit,send:suspend (List<String>)->Unit){
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var people by remember{mutableStateOf<List<Person>?>(null)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    LaunchedEffect(Unit){
        try{people=AccountApi.request("friends",SecretStore.read(context,"account_session")).optJSONArray("friends").objects().filter{it.optString("status")=="accepted"}
            .map{Person(it.getString("id"),it.getString("username"),"accepted",alias=it.optString("displayName"),photo=it.optString("photo"))}}
        catch(e:CancellationException){throw e}catch(e:Exception){people=emptyList();message=if(e is AccountError)e.message.orEmpty() else "Could not load your contacts. Check your connection."}
    }
    CompositionLocalProvider(LocalPalette provides DarkPalette){
        ModalBottomSheet(onDismissRequest=onClose,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),dragHandle=null,
            shape=RoundedCornerShape(topStart=36.dp,topEnd=36.dp),containerColor=Color(0xFF162136),contentColor=DarkPalette.ink){
            AddPeople(people?.filter{it.id !in exclude},max,busy,message,onClose){ids->
                busy=true;message=""
                scope.launch{
                    try{send(ids);onClose()}catch(e:CancellationException){throw e}
                    catch(e:Exception){message=if(e is AccountError)e.message.orEmpty() else "Could not add people. Try again."}finally{busy=false}
                }
            }
        }
    }
}
@Composable internal fun AddPeople(people:List<Person>?,max:Int,busy:Boolean,message:String,onClose:()->Unit,onAdd:(List<String>)->Unit){
    val p=LocalPalette.current
    var selected by remember{mutableStateOf(setOf<String>())}
    val contacts=remember(people){Tiles.find(people.orEmpty(),"")}
    val chosen=contacts.filter{it.id in selected}
    Column(Modifier.fillMaxWidth().padding(start=22.dp,end=22.dp,top=22.dp,bottom=24.dp)){
        SheetTitle("Add people",onClose)
        Label(if(max==1)"You can add one more person." else "You can add up to $max people. The call goes on while they join.",17.sp,FontWeight.Normal,p.muted,Modifier.padding(top=8.dp,bottom=8.dp))
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
            if(people==null)Label("Loading your contacts…",16.sp,color=p.muted,modifier=Modifier.padding(vertical=22.dp))
            else if(contacts.isEmpty()&&message.isEmpty())Label("All your contacts are already here.",16.sp,color=p.muted,modifier=Modifier.padding(vertical=22.dp))
            contacts.forEach{u->
                val on=u.id in selected;val free=!busy&&(on||chosen.size<max)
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
        if(message.isNotEmpty())Label(message,15.sp,color=p.danger,modifier=Modifier.padding(top=8.dp),align=TextAlign.Start)
        Spacer(Modifier.height(14.dp))
        PillButton(if(busy)"Adding…" else "Add to call",Modifier.fillMaxWidth(),CallIcons.PersonAdd,enabled=!busy&&chosen.isNotEmpty()){onAdd(chosen.map{it.id})}
    }
}