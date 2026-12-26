package com.caratiempo.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun GroupPicker(people:List<Person>,busy:Boolean,onClose:()->Unit,onStart:(List<Person>,Boolean)->Unit){
    var selected by remember{mutableStateOf(setOf<String>())}
    val contacts=people.filter{it.status=="accepted"}
    AlertDialog(onDismissRequest=onClose,title={Text("Group call")},text={
        Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){
            Text("Select two or three contacts. Four people maximum, including you.")
            Spacer(Modifier.height(12.dp))
            contacts.forEach{p->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=p.id in selected,onCheckedChange={checked->selected=if(checked&&selected.size<3)selected+p.id else selected-p.id},enabled=!busy&&(p.id in selected||selected.size<3))
                    Column{Text(p.label);Text("@"+p.username,style=MaterialTheme.typography.bodySmall)}
                }
            }
        }
    },confirmButton={
        Row{TextButton(enabled=!busy&&selected.size>=2,onClick={onStart(contacts.filter{it.id in selected},false)}){Text("Voice call")}
            TextButton(enabled=!busy&&selected.size>=2,onClick={onStart(contacts.filter{it.id in selected},true)}){Text("Video call")}}
    },dismissButton={TextButton(onClick=onClose){Text("Cancel")}})
}
