package com.caratiempo.wear

import org.junit.Assert.*
import org.junit.Test

class MicLevelTest {
    @Test fun silenceIsZero() {
        assertEquals(0f,micLevel(ShortArray(20),20),0.001f)
        assertEquals(0f,micLevel(ShortArray(0),0),0.001f)
    }
    @Test fun loudSignalExceedsQuietSignal() {
        val quiet=micLevel(ShortArray(20){200},20)
        val loud=micLevel(ShortArray(20){10000},20)
        assertTrue(quiet<loud)
        assertTrue(loud in 0f..1f)
        assertEquals(1f,micLevel(ShortArray(20){Short.MIN_VALUE},20),0.001f)
    }
}
