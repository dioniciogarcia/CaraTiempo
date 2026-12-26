package com.caratiempo.app
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class GroupRulesTest {
    private fun m(id:String,status:String)=Member(id,id.uppercase(),status)
    @Test fun roomForFourIncludingPeopleWhoAreStillRinging(){
        val two=listOf(m("a","joined"),m("b","joined"));assertEquals(2,GroupRules.free(two,1))
        assertEquals(0,GroupRules.free(two+m("c","invited")+m("d","accepted"),1));assertEquals(1,GroupRules.free(two+m("c","invited")+m("d","declined"),1))
        assertEquals("a connection counts even before the list arrives",2,GroupRules.free(emptyList(),1))
    }
    @Test fun peopleWhoDeclinedCanBeAskedAgain(){assertEquals(setOf("me","a","b"),GroupRules.present(listOf(m("a","joined"),m("b","invited"),m("c","declined"),m("d","left")),"me"))}
    @Test fun saysOnceWhoDidNotCome(){
        val ringing=listOf(m("a","joined"),m("b","invited"));val after=listOf(m("a","joined"),m("b","declined"))
        assertEquals("B declined",GroupRules.news(ringing,after));assertNull(GroupRules.news(after,after));assertEquals("B did not answer",GroupRules.news(ringing,listOf(m("b","missed"))));assertNull(GroupRules.news(ringing,listOf(m("b","joined"))))
    }
    @Test fun statusPutsTheMostImportantThingFirst(){
        assertEquals("Reconnecting…",GroupRules.status(true,"Ana left",true,true,listOf("Bo")));assertEquals("Ana left",GroupRules.status(false,"Ana left",true,true,listOf("Bo")))
        assertEquals("Calling Bo, Cy…",GroupRules.status(false,"",true,true,listOf("Bo","Cy")));assertEquals("Connected",GroupRules.status(false,"",true,true,emptyList()))
        assertEquals("Waiting for the others…",GroupRules.status(false,"",false,false,emptyList()))
    }
    @Test fun eachCopyGetsSmallerAsTheGroupGrows(){
        val hd=VIDEO_LADDER[2];assertEquals(listOf(2_500_000,1_800_000,1_200_000),(1..3).map{GroupRules.rate(it,hd)});assertEquals("heat still counts",500_000,GroupRules.rate(1,VIDEO_LADDER[5]))
    }
    @Test fun readsMembers(){
        val x=member(JSONObject("""{"id":"u1","username":"camila","displayName":"","status":"invited","origin":true}"""));assertEquals("Camila",x.name);assertTrue(x.origin&&x.ringing)
        assertEquals("Lucy M",member(JSONObject("""{"id":"u2","username":"lucy","displayName":"Lucy M","status":"joined"}""")).name)
    }
}