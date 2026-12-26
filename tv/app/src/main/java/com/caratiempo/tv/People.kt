package com.caratiempo.tv

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class LastCall(val video:Boolean,val outgoing:Boolean,val status:String,val created:Long){val missed get()=!outgoing&&status=="missed"}
/** [photo] is the version of the picture to show. */
internal data class Person(val id:String,val username:String,val status:String="accepted",val outgoing:Boolean=false,val alias:String="",val photo:String="",val last:LastCall?=null){
    val label get()=alias.ifBlank{displayName(username)}
}
internal data class RecentCall(val id:String,val person:Person,val video:Boolean,val outgoing:Boolean,val status:String,val created:Long,val duration:Long,val group:Boolean=false){
    val missed get()=!outgoing&&status=="missed"
}
/** A call that is ringing, or one in progress on another device. */
internal data class Ringing(val id:String,val person:Person)

internal fun person(o:JSONObject)=Person(o.getString("id"),o.getString("username"),o.optString("status"),o.optBoolean("outgoing"),o.optString("displayName"),o.optString("photo"),
    o.optJSONObject("last")?.let{LastCall(it.optBoolean("video"),it.optBoolean("outgoing"),it.optString("status"),it.optLong("created"))})
internal fun recentCall(o:JSONObject)=RecentCall(o.getString("id"),Person(o.getString("userId"),o.getString("username"),alias=o.optString("displayName")),o.optBoolean("video"),o.optBoolean("outgoing"),o.optString("status"),o.optLong("created"),o.optLong("duration"),o.optBoolean("group"))
internal fun ringing(o:JSONObject)=Ringing(o.getString("id"),Person("",o.optString("username"),alias=o.optString("displayName")))

/** Order, colors and words; the same rules as the website and the phone. */
internal object Tiles{
    /** Whoever you talked to last comes first; the rest follow by name. */
    fun sort(people:List<Person>)=people.sortedWith(compareByDescending<Person>{it.last?.created?:0L}.thenBy{it.label.lowercase()})
    fun tone(username:String)=username.codePoints().sum()%6
    private fun date(ms:Long,zone:ZoneId)=Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    /** The day of a call, or null for today, when the hour says more. */
    fun day(ms:Long,now:Long,zone:ZoneId=ZoneId.systemDefault()):String?{
        val date=date(ms,zone);val today=date(now,zone)
        return when{
            !date.isBefore(today)->null
            date==today.minusDays(1)->"Yesterday"
            date.isAfter(today.minusDays(7))->date.format(DateTimeFormatter.ofPattern("EEEE",Locale.ENGLISH))
            else->date.format(DateTimeFormatter.ofPattern(if(date.year==today.year)"MMM d" else "MMM d, yyyy",Locale.ENGLISH))
        }
    }
    private fun title(date:LocalDate,today:LocalDate)=when(date){
        today->"Today"
        today.minusDays(1)->"Yesterday"
        else->date.format(DateTimeFormatter.ofPattern(if(date.year==today.year)"EEEE, MMMM d" else "MMMM d, yyyy",Locale.ENGLISH))
    }
    fun days(calls:List<RecentCall>,now:Long,zone:ZoneId=ZoneId.systemDefault()):List<Pair<String,List<RecentCall>>> =
        calls.distinctBy{it.id}.sortedByDescending{it.created}.groupBy{date(it.created,zone)}.map{(date,list)->title(date,date(now,zone)) to list}
    fun result(c:RecentCall)=when(c.status){
        "completed"->if(c.outgoing)"Outgoing" else "Incoming"
        "missed"->if(c.outgoing)"No answer" else "Missed"
        "declined"->"Declined"
        "cancelled"->"Cancelled"
        "busy"->"Busy"
        else->"Didn't connect"
    }+if(c.duration>0)", "+duration(c.duration) else ""
    fun duration(seconds:Long)=when{seconds<60->"$seconds sec";seconds<3600->"${seconds/60} min";else->"${seconds/3600} hr"+(seconds/60%60).let{if(it>0)" $it min" else ""}}
    fun clock(seconds:Long)=if(seconds<3600)"%02d:%02d".format(seconds/60,seconds%60) else "%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
    /** The engine talks about waiting and preparing; people just want to know if it is ringing. */
    fun callText(status:String,answering:Boolean)=if(status=="Preparing audio…"||status=="Connecting…"||status=="Calling…"||status.startsWith("Waiting for"))(if(answering)"Connecting…" else "Calling…") else status
}
