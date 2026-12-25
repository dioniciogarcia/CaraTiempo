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
    @Test fun progressWords() {
        assertEquals("61 MB",UpdateRules.megabytes(60_900_000))
        assertEquals("",UpdateRules.timeLeft(10_000_000,0))
        assertEquals("a few seconds left",UpdateRules.timeLeft(3_000_000,1_000_000))
        assertEquals("about 15 seconds left",UpdateRules.timeLeft(12_000_000,1_000_000))
        assertEquals("about a minute left",UpdateRules.timeLeft(60_000_000,1_000_000))
        assertEquals("about 3 minutes left",UpdateRules.timeLeft(180_000_000,1_000_000))
    }
    @Test fun notesOnlyForTheirOwnVersion() {
        val text="# 0.3.1\n\n- First\nplain text\n-  Second \n"
        assertEquals(listOf("First","Second"),UpdateRules.notes(text,"v0.3.1"))
        assertEquals(emptyList<String>(),UpdateRules.notes(text,"v0.3.2"))
        assertEquals(emptyList<String>(),UpdateRules.notes("","v0.3.1"))
    }
}
