package com.caratiempo.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RingRulesTest{
    private val pushed=Ringing("a","lucy",false)
    private val now=1_000_000L
    private fun read(json:String)=RingRules.read(JSONObject(json))

    @Test fun ringsForAsLongAsTheServerSays(){
        val check=read("""{"active":true,"state":"ringing","incoming":true,"username":"lucy","video":true,"left":40000}""")
        val call=RingRules.decide(pushed,check,5_000,now)!!
        assertEquals(now+40_000,call.until);assertTrue("the server's call type wins over the push",call.video)
    }
    @Test fun aLatePushNeverRings(){
        assertNull(RingRules.decide(pushed,read("""{"active":false,"state":"ended","incoming":true,"outcome":"missed"}"""),1_000,now))
        assertEquals(RingCheck.Over(true),read("""{"active":false,"state":"ended","incoming":true,"outcome":"missed"}"""))
        assertEquals("a declined call is not a missed call",RingCheck.Over(false),read("""{"active":false,"state":"ended","incoming":true,"outcome":"declined"}"""))
    }
    @Test fun answeredElsewhereOrOwnCallNeverRings(){
        assertEquals(RingCheck.Over(false),read("""{"active":true,"state":"accepted","incoming":true,"mine":false}"""))
        assertEquals(RingCheck.Over(false),read("""{"active":true,"state":"connected","incoming":true}"""))
        assertEquals(RingCheck.Over(false),read("""{"active":true,"state":"ringing","incoming":false}"""))
    }
    @Test fun withoutConnectionOnlyAFreshPushRings(){
        assertEquals(now+RingRules.LIFE-3_000,RingRules.decide(pushed,RingCheck.Unknown,3_000,now)!!.until)
        assertNull(RingRules.decide(pushed,RingCheck.Unknown,45_000,now))
        assertEquals("a clock that is behind counts as fresh",now+RingRules.LIFE,RingRules.decide(pushed,RingCheck.Unknown,-9_000,now)!!.until)
    }
    @Test fun olderWebsiteStillWorks(){
        val live=read("""{"active":true}""")
        assertEquals("lucy",RingRules.decide(pushed.copy(video=true),live,0,now)!!.username)
        assertTrue(RingRules.decide(pushed.copy(video=true),live,0,now)!!.video)
        assertEquals(RingCheck.Over(false),read("""{"active":false}"""))
    }
    @Test fun aCancelThatArrivesFirstIsRemembered(){
        val ledger=CallLedger()
        assertTrue(ledger.close("a"));assertFalse("twice is once",ledger.close("a"))
        val restarted=CallLedger(ledger.save())
        assertTrue(restarted.closed("a"));assertFalse(restarted.closed("b"))
    }
    @Test fun theListOfFinishedCallsStaysShort(){
        val ledger=CallLedger(keep=3)
        listOf("a","b","c","d").forEach{ledger.close(it)}
        assertFalse(ledger.closed("a"));assertEquals("b,c,d",ledger.save())
    }
}
