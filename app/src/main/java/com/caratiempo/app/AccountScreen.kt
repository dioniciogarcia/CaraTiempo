package com.caratiempo.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun AccountsPanel(onCall:(CallLaunch)->Unit,onLegacy:()->Unit){
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val scope=rememberCoroutineScope()
    var token by remember{mutableStateOf(SecretStore.read(context,"account_session"))}
    var username by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var create by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    var friends by remember{mutableStateOf(emptyList<JSONObject>())}
    var results by remember{mutableStateOf(emptyList<JSONObject>())}
    var incoming by remember{mutableStateOf(emptyList<JSONObject>())}
    var devices by remember{mutableStateOf(emptyList<JSONObject>())}
    var showDevices by remember{mutableStateOf(false)}
    fun clear(){
        SecretStore.clear(context,"account_session");token="";username="";password="";friends=emptyList();results=emptyList();incoming=emptyList();devices=emptyList();showDevices=false
    }
    fun handle(e:Exception){
        if(e is AccountError&&e.status==401&&token.isNotEmpty())clear()
        message=if(e is AccountError)e.message.orEmpty() else "Could not reach the account server. Try again."
    }
    suspend fun refresh(credential:String){
        val me=AccountApi.request("me",credential)
        val f=AccountApi.request("friends",credential).optJSONArray("friends").objects()
        val i=AccountApi.request("calls",credential).optJSONArray("calls").objects()
        if(token==credential){username=me.getString("username");friends=f;incoming=i}
    }
    fun action(block:suspend ()->Unit){
        if(busy)return
        busy=true;message=""
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(e:Exception){handle(e)}finally{busy=false}
        }
    }
    LaunchedEffect(token,owner){
        val credential=token
        if(credential.isNotEmpty())owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            while(true){
                if(!busy)try{refresh(credential)}catch(e:CancellationException){throw e}catch(e:Exception){if(token==credential)handle(e)}
                delay(12000)
            }
        }
    }
    Column(Modifier.fillMaxWidth().weightlessScroll(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Spacer(Modifier.height(10.dp))
        if(token.isEmpty()){
            Text(if(create)"Create your account" else "Welcome back",style=MaterialTheme.typography.headlineSmall)
            OutlinedTextField(username,{username=it.trim()},label={Text("Username")},singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(password,{password=it},label={Text("Password (12+ characters)")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
            Button(enabled=!busy&&username.length>=3&&password.length>=12,modifier=Modifier.fillMaxWidth(),onClick={
                action{
                    val response=AccountApi.login(context,username,password,create)
                    val credential=response.getString("token")
                    SecretStore.save(context,credential,"account_session")
                    password="";token=credential;username=response.getJSONObject("user").getString("username");refresh(credential)
                }
            }){Text(if(create)"Create account" else "Sign in")}
            TextButton(onClick={create=!create;message=""}){Text(if(create)"Already have an account? Sign in" else "New here? Create account")}
            Text("Account recovery is not available in this preview. Keep your password safe.",style=MaterialTheme.typography.bodySmall)
        }else{
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("Your contacts",style=MaterialTheme.typography.headlineSmall);Text("@"+username,style=MaterialTheme.typography.bodySmall)}
                IconButton(onClick={action{refresh(token)}},enabled=!busy){Icon(Icons.Rounded.Refresh,"Refresh contacts")}
                TextButton(onClick={action{devices=AccountApi.request("devices",token).optJSONArray("devices").objects();showDevices=!showDevices}}){Text("Devices")}
            }
            if(showDevices){
                Text("Signed-in devices",style=MaterialTheme.typography.titleMedium)
                devices.forEach{d->
                    val current=d.optString("id")==Preferences.device(context)
                    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()){
                        Column(Modifier.weight(1f)){Text(d.optString("name"));Text(d.optString("platform")+(if(current)" · This device" else ""),style=MaterialTheme.typography.bodySmall)}
                        if(!current)TextButton(enabled=!busy,onClick={action{AccountApi.request("devices/revoke",token,JSONObject().put("id",d.getString("id")));devices=AccountApi.request("devices",token).optJSONArray("devices").objects()}}){Text("Remove")}
                    }
                }
            }
            if(incoming.isNotEmpty())Text("Incoming calls",style=MaterialTheme.typography.titleMedium)
            incoming.forEach{c->
                val video=c.optInt("video")==1
                Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(14.dp)){
                        Text("@"+c.getString("username"),style=MaterialTheme.typography.titleMedium)
                        Text(if(video)"Video call" else "Voice call")
                        Row{
                            Button(enabled=!busy,onClick={onCall(CallLaunch(token,video,c.getString("id"),c.getString("username")))}){Text("Join")}
                            TextButton(enabled=!busy,onClick={action{AccountApi.request("calls/end",token,JSONObject().put("id",c.getString("id")));refresh(token)}}){Text("Decline")}
                        }
                    }
                }
            }
            OutlinedTextField(query,{query=it},label={Text("Find exact username")},singleLine=true,modifier=Modifier.fillMaxWidth(),trailingIcon={
                IconButton(enabled=!busy&&query.trim().length>=3,onClick={action{
                    results=AccountApi.request("search?username="+java.net.URLEncoder.encode(query.trim(),"UTF-8"),token).optJSONArray("users").objects()
                    if(results.isEmpty())message="No matching user."
                }}){Icon(Icons.Rounded.Search,"Search")}
            })
            results.forEach{u->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text("@"+u.getString("username"),modifier=Modifier.weight(1f))
                    if(u.optString("status")=="none")TextButton(enabled=!busy,onClick={action{AccountApi.request("friends/request",token,JSONObject().put("id",u.getString("id")));results=emptyList();refresh(token)}}){Text("Add friend")}
                    else Text(if(u.optString("status")=="accepted")"Contact" else "Pending")
                }
            }
            val accepted=friends.filter{it.optString("status")=="accepted"}
            if(accepted.isEmpty())Text("Find a friend by username to start calling.",style=MaterialTheme.typography.bodyMedium)
            accepted.forEach{u->
                Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
                    Row(Modifier.padding(12.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Surface(shape=RoundedCornerShape(50),color=MaterialTheme.colorScheme.primaryContainer){Box(Modifier.size(42.dp),contentAlignment=Alignment.Center){Text(u.getString("username").take(1).uppercase())}}
                        Spacer(Modifier.width(12.dp))
                        Text("@"+u.getString("username"),modifier=Modifier.weight(1f))
                        for(video in listOf(false,true))IconButton(enabled=!busy,onClick={action{
                            val call=AccountApi.request("calls/create",token,JSONObject().put("id",u.getString("id")).put("video",video))
                            onCall(CallLaunch(token,video,call.getString("id"),u.getString("username")))
                        }}){Icon(if(video)Icons.Rounded.Videocam else Icons.Rounded.Call,if(video)"Video call" else "Voice call")}
                        var menu by remember(u.getString("id")){mutableStateOf(false)}
                        Box{IconButton(onClick={menu=true}){Icon(Icons.Rounded.MoreVert,"Contact options")}
                            DropdownMenu(expanded=menu,onDismissRequest={menu=false}){DropdownMenuItem(text={Text("Remove contact")},onClick={menu=false;action{AccountApi.request("friends/respond",token,JSONObject().put("id",u.getString("id")).put("action","remove"));refresh(token)}})}
                        }
                    }
                }
            }
            val requests=friends.filter{it.optString("status")=="pending"}
            if(requests.isNotEmpty())Text("Friend requests",style=MaterialTheme.typography.titleMedium)
            requests.forEach{u->
                val outgoing=u.optBoolean("outgoing")
                Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text("@"+u.getString("username"));Text(if(outgoing)"Request sent" else "Wants to connect",style=MaterialTheme.typography.bodySmall)
                        Row{
                            if(!outgoing)Button(enabled=!busy,onClick={action{AccountApi.request("friends/respond",token,JSONObject().put("id",u.getString("id")).put("action","accept"));refresh(token)}}){Text("Accept")}
                            TextButton(enabled=!busy,onClick={action{AccountApi.request("friends/respond",token,JSONObject().put("id",u.getString("id")).put("action","remove"));refresh(token)}}){Text(if(outgoing)"Cancel" else "Decline")}
                        }
                    }
                }
            }
            TextButton(enabled=!busy,onClick={action{AccountApi.request("logout",token,JSONObject());clear()}}){Text("Sign out")}
            Text("Incoming calls appear while this screen is open. Push alerts are not enabled yet.",style=MaterialTheme.typography.bodySmall)
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotEmpty())Text(message,color=MaterialTheme.colorScheme.error)
        OutlinedButton(onClick=onLegacy,modifier=Modifier.fillMaxWidth()){Text("Private room / share link")}
        Spacer(Modifier.height(12.dp))
    }
}
@Composable private fun Modifier.weightlessScroll():Modifier = this.verticalScroll(rememberScrollState())
