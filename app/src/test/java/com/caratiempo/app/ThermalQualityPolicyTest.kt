package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class ThermalQualityPolicyTest {
    @Test fun capsImmediatelyAndRestoresGradually(){
        val p=ThermalQualityPolicy()
        assertEquals(0,p.select(0,0,0))
        assertEquals(2,p.select(0,3,1));assertTrue(p.limited)
        assertEquals(3,p.select(0,4,2))
        assertEquals(3,p.select(0,0,3))
        assertEquals(3,p.select(0,0,30_002))
        assertEquals(2,p.select(0,0,30_003))
        assertEquals(2,p.select(0,0,30_004))
        assertEquals(1,p.select(0,0,60_004))
        assertEquals(1,p.select(0,0,60_005))
        assertEquals(0,p.select(0,0,90_005));assertFalse(p.limited)
    }
    @Test fun respectsMobileSaver(){
        val p=ThermalQualityPolicy()
        assertEquals(3,p.select(3,3,0));assertFalse(p.limited)
    }
}
