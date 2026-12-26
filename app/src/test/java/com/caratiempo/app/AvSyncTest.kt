package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class AvSyncTest {
    @Test fun rejectsFrozenAndInconsistentTiming(){
        val tracker=AvSyncTracker()
        fun sample(n:Int,offset:Int)=tracker.sample("a","v",mapOf("estimatedPlayoutTimestamp" to (10000+n*1000+offset),"jitterBufferEmittedCount" to n*48000),mapOf("estimatedPlayoutTimestamp" to (10000+n*1000),"framesDecoded" to n*30))
        assertNull(sample(0,100));assertNull(sample(1,100));assertNull(sample(2,110));assertEquals(110L,sample(3,120))
        assertNull(sample(3,8000));assertNull(sample(4,100));assertNull(sample(5,900));assertNull(sample(6,100))
    }
    @Test fun estimatesDirectionAndHandlesMissingStats(){
        assertEquals(120L,avSyncEstimate(1000120.0,1000000.0))
        assertEquals(-120L,avSyncEstimate(1000000.0,1000120.0))
        assertEquals("Audio ahead · 120 ms",avSyncLabel(120))
        assertEquals("Video ahead · 120 ms",avSyncLabel(-120))
        assertEquals("Near sync · 10 ms",avSyncLabel(10))
        assertNull(avSyncEstimate(null,1000.0))
        assertNull(avSyncEstimate(1000.0,Double.NaN))
    }
}
