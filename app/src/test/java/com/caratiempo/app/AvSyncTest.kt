package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class AvSyncTest {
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
