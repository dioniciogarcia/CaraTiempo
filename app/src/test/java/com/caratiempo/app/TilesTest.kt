package com.caratiempo.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TilesTest{
    private val zone=ZoneId.of("America/New_York")
    private fun at(day:Int,hour:Int,minute:Int=0,month:Int=12,year:Int=2026)=LocalDateTime.of(year,month,day,hour,minute).atZone(zone).toInstant().toEpochMilli()
    private fun person(name:String,created:Long=0,alias:String="")=Person(name,name,"accepted",alias=alias,last=if(created>0)LastCall(true,false,"completed",created) else null)

    @Test fun latestCallFirstThenByName(){
        val people=listOf(person("zoe"),person("lucy",200),person("abuela"),person("randy",300),person("mimi",alias="Beto"))
        assertEquals(listOf("randy","lucy","abuela","mimi","zoe"),Tiles.sort(people).map{it.username})
    }
    @Test fun findsByNameOrUsername(){
        val people=listOf(person("mimi",alias="Beto López"),person("lucy"))
        assertEquals(listOf("mimi"),Tiles.find(people,"beto").map{it.username})
        assertEquals(listOf("lucy"),Tiles.find(people," @LUC").map{it.username})
        assertEquals(listOf("mimi","lucy"),Tiles.find(people,"").map{it.username})
        assertEquals(0,Tiles.find(people,"nobody").size)
    }
    @Test fun daysReadNaturally(){
        val now=at(26,9)
        assertNull(Tiles.day(at(26,0,1),now,zone))
        assertEquals("Yesterday",Tiles.day(at(25,23,59),now,zone))
        assertEquals("Sunday",Tiles.day(at(20,12),now,zone))
        assertEquals("Dec 19",Tiles.day(at(19,12),now,zone))
        assertEquals("Dec 19, 2025",Tiles.day(at(19,12,year=2025),now,zone))
        // A phone whose clock is slightly behind still reads as today.
        assertNull(Tiles.day(at(26,9,1),now,zone))
    }
    /** The same numbers as toneOf in home.js, so a person has one color everywhere. */
    @Test fun colorsMatchTheWebsite(){assertEquals(listOf(1,2,3,2,0),listOf("lucy","randy","marisol","tomas","abuela").map{Tiles.tone(it)})}
    @Test fun onlyUnansweredIncomingCallsAreMissed(){
        assertEquals(listOf(true,false,false),listOf(LastCall(true,false,"missed",1),LastCall(true,true,"missed",1),LastCall(true,false,"declined",1)).map{it.missed})
    }
    @Test fun readsACallFromTheServer(){
        val c=recentCall(JSONObject("""{"id":"a","userId":"u","username":"lucy","displayName":"Lucía","video":true,"outgoing":false,"status":"missed","created":5,"duration":0}"""))
        assertEquals("Lucía",c.person.label);assertEquals(true,c.missed)
    }
}
