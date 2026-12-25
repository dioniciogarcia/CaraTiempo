package com.caratiempo.wear

import org.junit.Assert.*
import org.junit.Test

class SignalingGateTest {
    @Test fun heartbeatCannotPrecedeLogin() {
        val g = SignalingGate()
        assertFalse(g.allowSend("ping"))
        assertFalse(g.allowSend("media"))
        assertFalse(g.acceptJoined())
        assertTrue(g.allowSend("join"))
        assertFalse(g.allowSend("join"))
        assertFalse(g.allowSend("ping"))
        assertFalse(g.allowSend("invite"))
        assertTrue(g.acceptJoined())
        assertTrue(g.allowSend("ping"))
        assertTrue(g.allowSend("invite"))
        assertTrue(g.allowSend("offer"))
        assertTrue(g.allowSend("leave"))
    }
    @Test fun reconnectMustAuthenticateAgain() {
        val g = SignalingGate()
        assertTrue(g.allowSend("join"))
        assertTrue(g.acceptJoined())
        g.reset()
        assertFalse(g.allowSend("ping"))
        assertFalse(g.allowSend("invite"))
        assertTrue(g.allowSend("join"))
        assertFalse(g.allowSend("ping"))
        assertTrue(g.acceptJoined())
        assertTrue(g.allowSend("ping"))
    }
}
