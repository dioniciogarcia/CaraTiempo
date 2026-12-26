package com.caratiempo.app

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class RecentsTest{
    private val zone=ZoneId.of("America/Santo_Domingo")
    private fun at(day:Int,hour:Int,minute:Int=0,month:Int=12)=ZonedDateTime.of(2026,month,day,hour,minute,0,0,zone).toInstant().toEpochMilli()
    private val now=at(25,9)
    private var n=0
    private fun call(who:String,time:Long,status:String="completed",outgoing:Boolean=false,video:Boolean=false,seconds:Long=0)=RecentCall("id${n++}",Person(who,who,"accepted"),video,outgoing,status,time,seconds)

    @Test fun groupsByDayNewestFirst(){
        val days=RecentsText.days(listOf(call("lucy",at(24,23,59)),call("randy",at(25,0,1)),call("lucy",at(20,12)),call("lucy",at(25,8))),now,zone)
        assertEquals(listOf("Today","Yesterday","Sunday, December 20"),days.map{it.title})
        assertEquals(listOf("lucy","randy"),days[0].groups.map{it.person.username})
    }
    @Test fun repeatedCallsShareALineButKeepTheirRecords(){
        val calls=listOf(call("lucy",at(25,8,3),"missed"),call("lucy",at(25,8,2),"missed"),call("lucy",at(25,8,1),"missed",outgoing=true),call("lucy",at(25,8),"missed"),call("lucy",at(24,8),"missed"))
        val days=RecentsText.days(calls,now,zone)
        assertEquals(listOf(2,1,1),days[0].groups.map{it.calls.size});assertEquals(1,days[1].groups.size)
        val group=days[0].groups[0]
        assertEquals(1,group.without(listOf(group.first))!!.calls.size);assertNull(group.without(group.calls))
    }
    @Test fun differentResultsNeverHideEachOther(){
        assertEquals(2,RecentsText.days(listOf(call("lucy",at(25,8,2),"declined"),call("lucy",at(25,8,1),seconds=60)),now,zone)[0].groups.size)
    }
    @Test fun theSameCallNeverShowsTwice(){
        val c=call("lucy",at(25,8));assertEquals(1,RecentsText.days(listOf(c,c),now,zone)[0].groups[0].calls.size)
    }
    @Test fun wordsForEveryResult(){
        assertTrue(call("a",now,"missed").missed);assertFalse("unanswered, but not missed by me",call("a",now,"missed",outgoing=true).missed)
        assertEquals("No answer",RecentsText.status(call("a",now,"missed",outgoing=true)))
        assertEquals("Missed video call",RecentsText.full(call("a",now,"missed",video=true)))
        assertEquals("They declined, voice call",RecentsText.full(call("a",now,"declined",outgoing=true)))
        assertEquals("Didn't connect",RecentsText.status(call("a",now,"failed")))
        assertEquals("Call declined",endedText("declined"));assertEquals("Call ended",endedText(""))
    }
    @Test fun durations(){
        assertEquals("45 sec",RecentsText.duration(45));assertEquals("2 min",RecentsText.duration(120));assertEquals("12 min 5 sec",RecentsText.duration(725));assertEquals("1 hr 1 min",RecentsText.duration(3_665))
    }
    @Test fun lastYearShowsTheYear(){assertEquals("March 2, 2025",RecentsText.title(java.time.LocalDate.of(2025,3,2),java.time.LocalDate.of(2026,12,25)))}
}
