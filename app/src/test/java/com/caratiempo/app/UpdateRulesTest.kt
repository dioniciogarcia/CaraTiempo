package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class UpdateRulesTest {
    @Test fun semanticVersions() {
        assertTrue(UpdateRules.newer("v0.2.10","0.2.9"))
        assertFalse(UpdateRules.newer("v0.2.1","0.2.1"))
        assertFalse(UpdateRules.newer("v0.2.0","0.2.1"))
        assertFalse(UpdateRules.newer("v1.0.0-beta","0.2.1"))
        assertNull(UpdateRules.expectedUrl("v1.0.0/../bad"))
        assertEquals("https://github.com/dioniciogarcia/CaraTiempo/releases/download/v0.2.2/CaraTiempo-v0.2.2.apk",UpdateRules.expectedUrl("v0.2.2"))
    }
    @Test fun packageAndSignerMustMatch() {
        val good=setOf("abc")
        assertTrue(UpdateRules.allowArchive("app","app",5,6,good,good))
        assertFalse(UpdateRules.allowArchive("app","other",5,6,good,good))
        assertFalse(UpdateRules.allowArchive("app","app",5,5,good,good))
        assertFalse(UpdateRules.allowArchive("app","app",5,6,good,setOf("bad")))
        assertFalse(UpdateRules.allowArchive("app","app",5,6,emptySet(),emptySet()))
    }
}
