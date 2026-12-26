package com.caratiempo.app

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import java.util.UUID

/**
 * Android Telecom exposes a self-managed VoIP call to the system, Bluetooth and companion watches.
 * No media or session credentials pass through Telecom. Existing call screens, notifications and
 * services remain responsible for permissions, authentication, ringtone and WebRTC.
 * All records and Connection state transitions are confined to the main thread.
 */
internal object SystemCalls {
    private const val KEY = "com.caratiempo.app.SYSTEM_CALL_ID"
    private val main = Handler(Looper.getMainLooper())
    private data class Entry(
        val id: String, var name: String, val video: Boolean, val group: Boolean,
        val incoming: Ringing? = null, var accepted: Boolean = false,
        var running: Boolean = false, var answerRequested: Boolean = false,
        var connection: CaraConnection? = null
    )
    private val entries = mutableMapOf<String, Entry>()
    private val cancelled = linkedSetOf<String>()

    private fun dispatch(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }
    private fun handle(c: Context) =
        PhoneAccountHandle(ComponentName(c, CaraConnectionService::class.java), "caratiempo-voip")
    private fun manager(c: Context): TelecomManager {
        val tm = c.getSystemService(TelecomManager::class.java)
        val account = handle(c)
        if (tm.getPhoneAccount(account) == null) {
            tm.registerPhoneAccount(PhoneAccount.builder(account, "CaraTiempo")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_SIP)).build())
        }
        return tm
    }
    // A synthetic address, never a phone number or a password.
    private fun address(id: String) = Uri.fromParts(PhoneAccount.SCHEME_SIP, "$id@caratiempo.invalid", null)
    private fun extras(id: String) = Bundle().apply { putString(KEY, id) }
    private fun log(e: Throwable) { Log.w("CaraTelecom", "System call integration unavailable", e) }

    fun incoming(c: Context, call: Ringing) = dispatch {
        if (IncomingCalls.current.value?.id != call.id || entries.containsKey(call.id)) return@dispatch
        val entry = Entry(call.id, call.label, call.video, call.group, call)
        entries[call.id] = entry
        try {
            manager(c).addNewIncomingCall(handle(c), extras(call.id))
        } catch (e: Exception) {
            entries.remove(call.id); log(e) // The existing phone notification still works.
        }
    }

    fun accepted(id: String) = dispatch {
        entries[id]?.let { entry ->
            entry.accepted = true
            // A group unlock/permission flow or activity failure must not leave an orphaned system call.
            main.postDelayed({
                if (entries[id] === entry && !entry.running) finish(id)
            }, 45_000)
        }
    }
    fun ringingEnded(id: String) = dispatch {
        entries[id]?.let { if (!it.accepted && !it.running) finish(id, DisconnectCause.MISSED) }
    }
    fun retryAnswer(id: String) = dispatch { entries[id]?.answerRequested = false }

    /** Called only by a successfully started call service, before any media starts. */
    fun started(c: Context, id: String, name: String, video: Boolean, group: Boolean) = dispatch {
        val existing = entries[id]
        if (existing != null) {
            existing.running = true
            existing.connection?.setActive()
        } else {
            val entry = Entry(id, name, video, group, running = true)
            entries[id] = entry
            try {
                manager(c).placeCall(address(id), Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle(c))
                    putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, extras(id))
                })
            } catch (e: SecurityException) {
                // MANAGE_OWN_CALLS authorizes our self-managed account, but an OEM may still deny it.
                entries.remove(id); log(e)
            } catch (e: Exception) { entries.remove(id); log(e) }
        }
    }
    fun localId(room: String) = room.ifBlank { UUID.randomUUID().toString() }
    // Checked from the call-host and both services (main thread).
    fun mayStart(id: String) = id !in cancelled
    fun finish(id: String, cause: Int = DisconnectCause.LOCAL) = dispatch {
        entries.remove(id)?.connection?.let {
            it.setDisconnected(DisconnectCause(cause))
            it.destroy()
        }
    }

    /** A private call that became a group stays the same call for watches and headsets. */
    fun renamed(id: String, name: String) = dispatch {
        entries[id]?.let {
            it.name = name
            it.connection?.setCallerDisplayName(name, TelecomManager.PRESENTATION_ALLOWED)
        }
    }
    /** Asks Telecom to move the sound. False means that it cannot, and the audio system must be asked directly. */
    fun route(id: String, kind: RouteKind, name: String): Boolean {
        val entry = entries[id] ?: return false
        return entry.running && entry.connection?.use(kind, name) == true
    }

    fun requestId(request: ConnectionRequest): String? =
        request.extras?.getString(KEY)
            ?: request.extras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)?.getString(KEY)
            ?: request.address?.schemeSpecificPart?.substringBefore('@')

    fun create(c: Context, request: ConnectionRequest, incoming: Boolean): Connection {
        val id = requestId(request) ?: return Connection.createFailedConnection(DisconnectCause(DisconnectCause.CANCELED))
        val entry = entries[id]
        if (entry == null || (entry.incoming != null) != incoming || entry.connection != null)
            return Connection.createFailedConnection(DisconnectCause(DisconnectCause.CANCELED))
        val conn = CaraConnection(c.applicationContext, entry.id)
        entry.connection = conn
        conn.connectionProperties = Connection.PROPERTY_SELF_MANAGED
        conn.setAudioModeIsVoip(true)
        conn.setAddress(address(entry.id), TelecomManager.PRESENTATION_ALLOWED)
        conn.setCallerDisplayName(entry.name, TelecomManager.PRESENTATION_ALLOWED)
        conn.setVideoState(if (entry.video) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY)
        if (entry.running) conn.setActive()
        else if (incoming) conn.setRinging()
        else conn.setDialing()
        return conn
    }
    fun failed(c: Context, request: ConnectionRequest, incoming: Boolean) {
        val id = requestId(request) ?: return
        val entry = entries[id] ?: return
        finish(id, DisconnectCause.ERROR)
        // Telecom may refuse when another call (including an emergency call) owns the device.
        if (incoming && !entry.accepted) entry.incoming?.let { IncomingCalls.decline(c, it) }
    }

    fun answer(c: Context, id: String) = dispatch {
        val entry = entries[id] ?: return@dispatch
        val call = entry.incoming ?: return@dispatch
        if (entry.answerRequested || entry.accepted || IncomingCalls.current.value?.id != id ||
            call.until <= System.currentTimeMillis()) return@dispatch
        entry.answerRequested = true
        // Reuse the secure lock-screen activity. Android still enforces mic/camera permissions.
        // Opt into background launches for this single, user-initiated answer action only.
        try {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34)
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            if (Build.VERSION.SDK_INT >= 35)
                options.setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            val pi = PendingIntent.getActivity(c, 0, IncomingCallActivity.intent(c, call, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT,
                options.toBundle())
            pi.send(c, 0, null, null, null, null, options.toBundle())
            // Leave the normal notification available if an OEM blocks the activity launch.
            main.postDelayed({ if (!entry.accepted && !entry.running) entry.answerRequested = false }, 4_000)
        } catch (e: Exception) { entry.answerRequested = false; log(e) }
    }
    fun silence(c: Context, id: String) = dispatch {
        if (IncomingCalls.current.value?.id == id) IncomingCalls.silence(c)
    }
    fun disconnect(c: Context, id: String) = dispatch {
        val entry = entries[id] ?: return@dispatch
        if (entry.running) {
            c.stopService(Intent(c, if (entry.group) GroupCallService::class.java else CallService::class.java))
        } else if (entry.incoming != null) {
            cancelled.add(id)
            while (cancelled.size > 64) cancelled.remove(cancelled.first())
            finish(id, DisconnectCause.REJECTED)
            IncomingCalls.decline(c, entry.incoming)
        }
        finish(id, if (entry.running) DisconnectCause.LOCAL else DisconnectCause.REJECTED)
    }
}

internal class CaraConnection(private val context: Context, private val id: String) : Connection() {
    // These work on every supported Android version; the replacements exist only from Android 14.
    // Without the Bluetooth permission the names stay unknown and Telecom picks the headset itself.
    @android.annotation.SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun use(kind: RouteKind, name: String): Boolean {
        val now = callAudioState ?: return false
        val route = when (kind) {
            RouteKind.EARPIECE -> CallAudioState.ROUTE_EARPIECE
            RouteKind.SPEAKER -> CallAudioState.ROUTE_SPEAKER
            RouteKind.WIRED, RouteKind.USB -> CallAudioState.ROUTE_WIRED_HEADSET
            RouteKind.BLUETOOTH, RouteKind.HEARING -> CallAudioState.ROUTE_BLUETOOTH
            RouteKind.OTHER -> return false
        }
        if (now.supportedRouteMask and route == 0) return false
        val headset = if (route == CallAudioState.ROUTE_BLUETOOTH) runCatching {
            now.supportedBluetoothDevices.firstOrNull { it.name == name || it.alias == name }
        }.getOrNull() else null
        return runCatching { if (headset != null) requestBluetoothAudio(headset) else setAudioRoute(route) }.isSuccess
    }
    override fun onAnswer() = SystemCalls.answer(context, id)
    override fun onAnswer(videoState: Int) = SystemCalls.answer(context, id)
    override fun onReject() = SystemCalls.disconnect(context, id)
    override fun onReject(replyMessage: String?) = SystemCalls.disconnect(context, id)
    override fun onDisconnect() = SystemCalls.disconnect(context, id)
    override fun onAbort() = SystemCalls.disconnect(context, id)
    override fun onSilence() = SystemCalls.silence(context, id)
}

/** Bound by Android itself, not by other applications. */
class CaraConnectionService : ConnectionService() {
    override fun onCreateIncomingConnection(connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest): Connection =
        SystemCalls.create(applicationContext, request, true)
    override fun onCreateOutgoingConnection(connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest): Connection =
        SystemCalls.create(applicationContext, request, false)
    override fun onCreateIncomingConnectionFailed(connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest) =
        SystemCalls.failed(applicationContext, request, true)
    override fun onCreateOutgoingConnectionFailed(connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest) =
        SystemCalls.failed(applicationContext, request, false)
}
