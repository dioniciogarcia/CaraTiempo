package com.caratiempo.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun SecurityDialog(token:String,alias:String,reset:Boolean,onClose:()->Unit,onSaved:(String)->Unit){
    var mode by remember {mutableStateOf(if(reset)"reset" else "menu")}
    var name by remember {mutableStateOf(alias)}
    var username by remember {mutableStateOf("")}
    var old by remember {mutableStateOf("")}
    var fresh by remember {mutableStateOf("")}
    var repeat by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var error by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun select(next:String){mode=next;old="";fresh="";repeat="";code="";error=""}
    fun submit(){
        if(busy)return
        if(mode in listOf("reset","password")&&(fresh.length<8||fresh!=repeat)){error="Enter matching passwords with at least 8 characters.";return}
        busy=true;error=""
        scope.launch{
            try{
                val body=JSONObject()
                when(mode){
                    "profile"->{AccountApi.request("profile",token,body.put("displayName",name));onSaved("Display name saved.");select("menu")}
                    "password"->{AccountApi.request("password/change",token,body.put("currentPassword",old).put("newPassword",fresh));onSaved("Password changed. Other devices were signed out. Create a new recovery code.");select("menu")}
                    "recovery"->{val res=AccountApi.request("recovery/create",token,body.put("currentPassword",old));old="";code=res.getString("code");mode="code"}
                    "reset"->{AccountApi.request("recovery/reset",body=body.put("username",username).put("code",code).put("password",fresh));onSaved("Password reset. Sign in with your new password.");onClose()}
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"Request failed."}
            finally{busy=false}
        }
    }
    AlertDialog(onDismissRequest={if(!busy)onClose()},properties=DialogProperties(dismissOnClickOutside=!busy,dismissOnBackPress=!busy,securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        title={Text(when(mode){"profile"->"Display name";"password"->"Change password";"recovery","code"->"Recovery code";"reset"->"Reset password";else->"Account and security"})},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            when(mode){
                "menu"->{
                    OutlinedButton(onClick={select("profile")},modifier=Modifier.fillMaxWidth()){Text("Edit display name")}
                    OutlinedButton(onClick={select("password")},modifier=Modifier.fillMaxWidth()){Text("Change password")}
                    OutlinedButton(onClick={select("recovery")},modifier=Modifier.fillMaxWidth()){Text("Create or replace recovery code")}
                    Text("Save a recovery code somewhere safe. Without it, CaraTiempo cannot reset a forgotten password.")
                }
                "profile"->OutlinedTextField(name,{name=it.take(48)},label={Text("Display name (optional)")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
                "password","recovery"->{
                    Text(if(mode=="password")"Changing the password signs out all other devices and invalidates your current recovery code." else "Creating a new recovery code replaces your previous one.")
                    OutlinedTextField(old,{old=it.take(128)},label={Text("Current password")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!busy)
                }
                "reset"->{
                    Text("Enter the one-time code you saved before losing your password. All devices will be signed out.")
                    OutlinedTextField(username,{username=it.take(24)},label={Text("Username")},singleLine=true,enabled=!busy)
                    OutlinedTextField(code,{code=it.take(64)},label={Text("Recovery code")},enabled=!busy)
                }
                "code"->{Text("Save this code offline now. It will not be shown again. Never share it.");SelectionContainer{Text(code)}}
            }
            if(mode=="password"||mode=="reset"){
                OutlinedTextField(fresh,{fresh=it.take(128)},label={Text("New password")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!busy)
                OutlinedTextField(repeat,{repeat=it.take(128)},label={Text("Confirm password")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!busy)
            }
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }},
        confirmButton={TextButton(enabled=!busy,onClick={if(mode=="menu"||mode=="code")onClose() else submit()}){Text(if(busy)"Working…" else if(mode=="menu"||mode=="code")"Done" else "Save")}},
        dismissButton={if(mode!="menu"&&mode!="code")TextButton(enabled=!busy,onClick={if(reset)onClose() else select("menu")}){Text("Cancel")}})
}
