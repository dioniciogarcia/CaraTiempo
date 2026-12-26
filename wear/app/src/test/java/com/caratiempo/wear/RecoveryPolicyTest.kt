package com.caratiempo.wear
import com.caratiempo.wear.RecoveryPolicy.Step.*
import org.junit.Assert.*
import org.junit.Test
class RecoveryPolicyTest {
    private fun RecoveryPolicy.run(seconds:IntRange,ready:(Int)->Boolean={true})=seconds.map{it to step(it*1000L,ready(it))}.filter{it.second!=WAIT}
    @Test fun leavesHealthyCallsAlone(){
        val p=RecoveryPolicy();assertTrue(p.run(0..30).isEmpty())
        p.broken(1000,false);assertEquals(WAIT,p.step(2000,true));assertTrue(p.healthy());assertFalse(p.healthy())
    }
    @Test fun newPathsFirstThenANewConnectionThenGivesUp(){
        val p=RecoveryPolicy();p.broken(0,true)
        assertEquals(listOf(0 to RESTART,4 to RESTART,10 to RESTART,18 to REBUILD,28 to REBUILD,38 to REBUILD,48 to REBUILD,58 to REBUILD,60 to LOST),p.run(0..60))
    }
    @Test fun spendsNoAttemptsWhileNobodyCanBeAsked(){
        val p=RecoveryPolicy();p.broken(0,true)
        assertEquals(listOf(25 to RESTART,29 to RESTART),p.run(0..30){it>=25})
    }
    @Test fun anotherNetworkIsUsedAtOnceAndOnlyOnce(){
        val p=RecoveryPolicy();p.networkChanged(5000)
        assertEquals(WAIT,p.step(5000,false));assertEquals(RESTART,p.step(6000,true));assertEquals(WAIT,p.step(7000,true));assertFalse(p.active)
        p.broken(8000,false);p.networkChanged(8500);assertEquals(RESTART,p.step(9000,true))
    }
    @Test fun rebuildingDoesNotStartTheClockOver(){
        val p=RecoveryPolicy();p.begin(0);assertEquals(WAIT,p.step(14_000,true));assertEquals(RESTART,p.step(15_000,true))
        p.begin(30_000);assertEquals(WAIT,p.step(44_000,true));assertEquals(LOST,p.step(60_000,true))
    }
    @Test fun waitsWhileTheOtherSideRepairs(){
        val p=RecoveryPolicy();p.broken(0,true);p.underway(1000);assertEquals(WAIT,p.step(4000,true));assertEquals(RESTART,p.step(5000,true))
    }
    @Test fun signalingPausesGrowAndStayBounded(){
        assertEquals(listOf(500L,1000L,2000L,4000L,8000L,15000L,15000L),listOf(0,1,2,3,4,5,40).map{signalDelay(it,.5)})
        assertTrue(signalDelay(3,0.0)<signalDelay(3,1.0))
    }
    @Test fun recognisesARealChangeOfNetwork(){
        val t=LinkTracker();assertFalse("the first network is where the call starts",t.available(1));assertFalse(t.available(1))
        assertFalse(t.links(1,setOf("192.168.1.5","2001:db8::1")));assertFalse("one address is still there",t.links(1,setOf("192.168.1.5","2001:db8::2")))
        assertTrue("router restarted",t.links(1,setOf("192.168.1.9")));assertFalse(t.links(1,emptySet()));assertFalse(t.links(7,setOf("x")))
        t.lost(1);assertFalse(t.online);assertTrue("back after a gap",t.available(2));assertTrue("Wi-Fi to mobile",t.available(3));assertTrue(t.online)
        t.lost(2);assertTrue("an old network that ends late means nothing",t.online)
    }
}
