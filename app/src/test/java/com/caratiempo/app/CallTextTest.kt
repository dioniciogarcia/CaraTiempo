package com.caratiempo.app
import org.junit.Assert.assertEquals
import org.junit.Test
class CallTextTest {
    private val lucy=Contact("abc","lucy")
    @Test fun contactCallsNeverMentionRooms() {
        assertEquals("Calling…",waitingText(CallState(status="Opening private room…",contact=lucy),false))
        assertEquals("Calling…",waitingText(CallState(status="Waiting for lucy",contact=lucy),false))
        assertEquals("Connecting…",waitingText(CallState(status="Waiting for lucy",contact=lucy),true))
        assertEquals("Reconnecting…",waitingText(CallState(status="Reconnecting…",contact=lucy),false))
    }
    @Test fun privateRoomKeepsItsOwnStatus() = assertEquals("Waiting for guest",waitingText(CallState(status="Waiting for guest"),false))
    @Test fun clockShowsHoursOnlyWhenNeeded() {
        assertEquals("04:12",clock(252));assertEquals("59:59",clock(3599));assertEquals("1:00:05",clock(3605))
    }
    @Test fun usernamesAreShownAsNames() = assertEquals("Lucy",displayName("lucy"))
}
