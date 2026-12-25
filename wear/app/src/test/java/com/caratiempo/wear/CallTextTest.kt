package com.caratiempo.wear
import org.junit.Assert.assertEquals
import org.junit.Test
class CallTextTest {
    @Test fun plainWords() {
        val out=Contact("id","lucy")
        assertEquals("Calling…",callText(CallState(status="Preparing audio…",contact=out)))
        assertEquals("Calling…",callText(CallState(status="Waiting for lucy",contact=out)))
        assertEquals("Connecting…",callText(CallState(status="Waiting for lucy",contact=Contact("","lucy"))))
        assertEquals("Reconnecting…",callText(CallState(status="Reconnecting…",contact=out)))
        assertEquals("04:12",clock(252));assertEquals("1:00:05",clock(3605))
    }
}
