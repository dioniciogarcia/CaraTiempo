package com.caratiempo.app

import org.json.JSONObject

/** Someone who belongs to the group, whether or not they are here now. [origin] was in the private call before it. */
internal data class Member(val id:String,val name:String,val status:String,val origin:Boolean=false){
    val ringing get()=status=="invited"||status=="accepted"
}
internal fun personName(o:JSONObject)=o.optString("displayName").ifBlank{displayName(o.optString("username","Participant"))}
internal fun member(o:JSONObject)=Member(o.getString("id"),personName(o),o.optString("status"),o.optBoolean("origin"))

/** Words and limits for a group call. Four people at most, including you. */
internal object GroupRules{
    const val LIMIT=4
    fun taken(members:List<Member>,connected:Int)=maxOf(connected+1,members.count{it.ringing||it.status=="joined"})
    fun free(members:List<Member>,connected:Int)=(LIMIT-taken(members,connected)).coerceAtLeast(0)
    /** Everyone who cannot be invited now. People who declined or left can be asked again. */
    fun present(members:List<Member>,self:String)=members.filter{it.ringing||it.status=="joined"}.map{it.id}.toSet()+self
    /** Who just declined or did not answer, to say it once. */
    fun news(before:List<Member>,after:List<Member>)=after.firstNotNullOfOrNull{m->
        val was=before.firstOrNull{it.id==m.id}
        if(was?.ringing!=true)null else when(m.status){"declined"->"${m.name} declined";"missed"->"${m.name} did not answer";else->null}
    }
    fun status(broken:Boolean,note:String,anyUp:Boolean,connecting:Boolean,ringing:List<String>)=when{
        broken->"Reconnecting…"
        note.isNotEmpty()->note
        ringing.isNotEmpty()->"Calling "+ringing.joinToString(", ")+"…"
        anyUp->"Connected"
        connecting->"Connecting…"
        else->"Waiting for the others…"
    }
    /** Everyone sends one copy to each other person, so each copy gets smaller as the group grows. */
    fun rate(others:Int,step:VideoStep)=minOf(step.rate,when{others<=1->2_500_000;others==2->1_800_000;else->1_200_000})
}