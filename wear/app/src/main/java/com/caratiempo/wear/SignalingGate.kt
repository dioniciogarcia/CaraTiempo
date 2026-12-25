package com.caratiempo.wear

/**
 * A room accepts only a join as the first message on each WebSocket.
 * All other signaling (including periodic pings) must wait for joined.
 * Owned by CallEngine's main-thread event loop.
 */
internal class SignalingGate {
    private enum class State { NEW, JOIN_SENT, JOINED }
    private var state = State.NEW
    fun reset() { state = State.NEW }
    fun allowSend(type: String): Boolean {
        if (type == "join") {
            if (state != State.NEW) return false
            state = State.JOIN_SENT
            return true
        }
        return state == State.JOINED
    }
    fun acceptJoined(): Boolean {
        if (state != State.JOIN_SENT) return false
        state = State.JOINED
        return true
    }
}
