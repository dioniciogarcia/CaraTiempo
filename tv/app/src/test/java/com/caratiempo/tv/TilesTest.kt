package com.caratiempo.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TilesTest{
    private val zone=ZoneId.of("America/New_York")
    private fun at(day:Int,hour:Int)=LocalDateTime.of(2026,12,day,hour,0).atZone(zone).toInstant().toEpochMilli()
    private fun person(name:String,created:Long=0,alias:String="")=Person(name,name,alias=alias,last=if(created>0)LastCall(true,false,"completed",created) else null)
    private fun call(id:String,created:Long,status:String="completed",outgoing:Boolean=false,seconds:Long=0)=RecentCall(id,person("lucy"),false,outgoing,status,created,seconds)

    @Test fun latestCallFirstThenByName(){
        val people=listOf(person("zoe"),person("lucy",200),person("abuela"),person("randy",300),person("mimi",alias="Beto"))
        assertEquals(listOf("randy","lucy","abuela","mimi","zoe"),Tiles.sort(people).map{it.username})
    }
    /** The same numbers as on the phone and the website, so a person has one color everywhere. */
    @Test fun colorsMatchTheWebsite(){assertEquals(listOf(1,2,3,2,0),listOf("lucy","randy","marisol","tomas","abuela").map{Tiles.tone(it)})}
    @Test fun daysReadNaturally(){
        val now=at(26,9)
        assertNull(Tiles.day(at(26,1),now,zone));assertEquals("Yesterday",Tiles.day(at(25,23),now,zone));assertEquals("Sunday",Tiles.day(at(20,12),now,zone));assertEquals("Dec 19",Tiles.day(at(19,12),now,zone))
        assertEquals(listOf("Today","Yesterday","Sunday, December 20"),Tiles.days(listOf(call("a",at(20,12)),call("b",at(26,8)),call("c",at(25,8)),call("b",at(26,8))),now,zone).map{it.first})
    }
    @Test fun resultsAreClear(){
        assertEquals("Missed",Tiles.result(call("a",1,"missed")));assertEquals("No answer",Tiles.result(call("a",1,"missed",true)))
        assertEquals("Outgoing, 12 min",Tiles.result(call("a",1,outgoing=true,seconds=754)));assertEquals("Didn't connect",Tiles.result(call("a",1,"failed")))
    }
    @Test fun callsNeverMentionTechnicalSteps(){
        assertEquals("Calling…",Tiles.callText("Waiting for Lucy",false));assertEquals("Connecting…",Tiles.callText("Preparing audio…",true));assertEquals("Reconnecting…",Tiles.callText("Reconnecting…",false))
        assertEquals("04:12",Tiles.clock(252));assertEquals("1:00:05",Tiles.clock(3605))
    }
}
