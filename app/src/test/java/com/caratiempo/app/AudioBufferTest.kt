package com.caratiempo.app

import org.junit.Assert.*
import org.junit.Test

class AudioBufferTest {
    @Test fun intervalAverageAndResets(){
        val t=AudioBufferTracker()
        fun stats(delay:Double,count:Double)=mapOf<String,Any>("jitterBufferDelay" to delay,"jitterBufferEmittedCount" to count)
        assertNull(t.sample("a",stats(10.0,100.0)))
        assertEquals(40L,t.sample("a",stats(14.0,200.0)))
        assertNull(t.sample("a",stats(14.0,200.0)))
        assertNull(t.sample("b",stats(1.0,20.0)))
        assertEquals(100L,t.sample("b",stats(3.0,40.0)))
        assertNull(t.sample("b",stats(0.0,0.0)))
        assertNull(t.sample("b",null))
        assertNull(t.sample("b",stats(2.0,20.0)))
    }
}
