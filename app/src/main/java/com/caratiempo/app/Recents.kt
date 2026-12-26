package com.caratiempo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class RecentCall(val id:String,val person:Person,val video:Boolean,val outgoing:Boolean,val status:String,val created:Long,val duration:Long,val group:Boolean=false,val participants:List<String> = emptyList()){
    val missed get()=!outgoing&&status=="missed"
}
/** Calls in a row with the same person and the same result that read as one line. Every record stays separate underneath. */
internal data class CallGroup(val calls:List<RecentCall>){
    val first get()=calls.first()
    val person get()=first.person
    val key get()=first.id
    fun without(removed:List<RecentCall>):CallGroup?=calls.filter{c->removed.none{it.id==c.id}}.takeIf{it.isNotEmpty()}?.let{CallGroup(it)}
}
internal data class CallDay(val title:String,val groups:List<CallGroup>)

internal object RecentsText{
    private fun day(ms:Long,zone:ZoneId)=Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun title(date:LocalDate,today:LocalDate):String=when(date){
        today->"Today"
        today.minusDays(1)->"Yesterday"
        else->date.format(DateTimeFormatter.ofPattern(if(date.year==today.year)"EEEE, MMMM d" else "MMMM d, yyyy",Locale.ENGLISH))
    }
    fun days(calls:List<RecentCall>,now:Long,zone:ZoneId=ZoneId.systemDefault()):List<CallDay>{
        val today=day(now,zone)
        return calls.distinctBy{it.id}.sortedByDescending{it.created}.groupBy{day(it.created,zone)}.map{(date,list)->
            val groups=mutableListOf<MutableList<RecentCall>>()
            for(c in list){
                val last=groups.lastOrNull()?.first()
                if(last!=null&&!last.group&&!c.group&&last.person.id==c.person.id&&last.outgoing==c.outgoing&&last.status==c.status&&last.video==c.video)groups.last().add(c) else groups.add(mutableListOf(c))
            }
            CallDay(title(date,today),groups.map{CallGroup(it)})
        }
    }
    fun status(c:RecentCall):String=when(c.status){
        "completed"->if(c.outgoing)"Outgoing" else "Incoming"
        "missed"->if(c.outgoing)"No answer" else "Missed"
        "declined"->"Declined"
        "cancelled"->"Cancelled"
        "busy"->"Busy"
        else->"Didn't connect"
    }
    fun duration(seconds:Long):String=when{
        seconds<60->"$seconds sec"
        seconds<3600->"${seconds/60} min"+(seconds%60).let{if(it>0)" $it sec" else ""}
        else->"${seconds/3600} hr"+(seconds/60%60).let{if(it>0)" $it min" else ""}
    }
    fun short(seconds:Long)=if(seconds<60)"$seconds sec" else if(seconds<3600)"${seconds/60} min" else duration(seconds)
    /** The second line in the details: what happened, in full. */
    fun full(c:RecentCall):String{
        val kind=if(c.video)"video call" else "voice call"
        return when(c.status){
            "completed"->"${if(c.outgoing)"Outgoing" else "Incoming"} $kind"
            "missed"->if(c.outgoing)"No answer, $kind" else "Missed $kind"
            "declined"->if(c.outgoing)"They declined, $kind" else "You declined, $kind"
            "cancelled"->"Cancelled $kind"
            "busy"->"Busy, $kind"
            else->"Didn't connect, $kind"
        }
    }
}
/** Order, colors and words of the main screen. The website uses the same rules (home.js). */
internal object Tiles{
    /** Whoever you talked to last comes first; the rest follow by name. */
    fun sort(people:List<Person>)=people.sortedWith(compareByDescending<Person>{it.last?.created?:0L}.thenBy{it.label.lowercase()})
    fun find(people:List<Person>,query:String):List<Person>{
        val wanted=query.trim().lowercase().removePrefix("@")
        return people.filter{wanted in it.label.lowercase()||wanted in it.username}.sortedBy{it.label.lowercase()}
    }
    fun tone(username:String)=username.codePoints().sum()%6
    /** The day of a call, or null for today, when the hour says more. */
    fun day(ms:Long,now:Long,zone:ZoneId=ZoneId.systemDefault(),locale:Locale=Locale.ENGLISH):String?{
        val date=Instant.ofEpochMilli(ms).atZone(zone).toLocalDate();val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when{
            !date.isBefore(today)->null
            date==today.minusDays(1)->"Yesterday"
            date.isAfter(today.minusDays(7))->date.format(DateTimeFormatter.ofPattern("EEEE",locale))
            else->date.format(DateTimeFormatter.ofPattern(if(date.year==today.year)"MMM d" else "MMM d, yyyy",locale))
        }
    }
}
/** What a caller reads when the server closes the call. */
internal fun endedText(reason:String)=when(reason){"declined"->"Call declined";"missed"->"No answer";"failed"->"Could not connect";else->"Call ended"}

internal fun recentCall(o:JSONObject)=RecentCall(o.getString("id"),Person(o.getString("userId"),o.getString("username"),"accepted",alias=o.optString("displayName")),o.optBoolean("video"),o.optBoolean("outgoing"),o.optString("status"),o.optLong("created"),o.optLong("duration"),
    o.optBoolean("group"),o.optJSONArray("participants").objects().map{it.optString("displayName").ifBlank{displayName(it.optString("username"))}})

/** Call history from the account. Nothing is kept on the phone, so every device shows the same. */
internal class RecentsState(private val scope:CoroutineScope,private val token:()->String,private val onError:(Exception)->Unit){
    var calls by mutableStateOf(emptyList<RecentCall>());private set
    var onlyMissed by mutableStateOf(false);private set
    var loading by mutableStateOf(false);private set
    var loaded by mutableStateOf(false);private set
    var more by mutableStateOf(false);private set
    /** The website has not been updated to the version that keeps history. */
    var unsupported by mutableStateOf(false);private set
    var revision by mutableLongStateOf(-1L)
    var missed by mutableIntStateOf(0)
    private var next=""
    private var job:Job?=null

    fun reset(){job?.cancel();calls=emptyList();onlyMissed=false;loading=false;loaded=false;more=false;unsupported=false;revision=-1;missed=0;next=""}
    fun filter(missedOnly:Boolean){
        if(onlyMissed==missedOnly)return
        onlyMissed=missedOnly;calls=emptyList();loaded=false;more=false;load()
    }
    fun load()=fetch("")
    fun loadMore(){if(more&&!loading)fetch(next)}
    private fun fetch(before:String){
        job?.cancel()
        job=scope.launch{
            val credential=token();loading=true
            try{
                val page=AccountApi.request("history?limit=30"+(if(onlyMissed)"&filter=missed" else "")+(if(before.isEmpty())"" else "&before=$before"),credential)
                if(token()!=credential)return@launch
                val fresh=page.optJSONArray("calls").objects().map(::recentCall)
                calls=if(before.isEmpty())fresh else (calls+fresh).distinctBy{it.id}
                next=page.optString("next").takeUnless{page.isNull("next")}.orEmpty();more=next.isNotEmpty();loaded=true;unsupported=false
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(e is AccountError&&e.status==404)unsupported=true else if(token()==credential)onError(e)}
            finally{if(job===coroutineContext[Job])loading=false}
        }
    }
    private fun change(path:String,body:JSONObject){
        val credential=token()
        scope.launch{try{AccountApi.request(path,credential,body)}catch(e:CancellationException){throw e}catch(e:Exception){onError(e);load()}}
    }
    fun delete(removed:List<RecentCall>){
        val ids=removed.map{it.id}
        calls=calls.filter{it.id !in ids}
        ids.chunked(50).forEach{change("history/delete",JSONObject().put("ids",JSONArray(it)))}
    }
    fun clear(){calls=emptyList();more=false;missed=0;change("history/clear",JSONObject())}
    fun seen(){missed=0;change("missed/clear",JSONObject())}
}
