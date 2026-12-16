@file:Suppress("DEPRECATION")
package com.example.sensactphone

import android.os.SystemClock
import android.telecom.Call
import android.telecom.VideoProfile

/** Real call control. Never invoked by DemoModel. Only Android Telecom supplies these calls. */
object CallController {
    var service: SensactInCallService? = null
        private set

    private val callbacks = linkedMapOf<Call, Call.Callback>()
    private val pending = mutableMapOf<Call, Int>()
    private var operationId = 0

    // Calls in this set should be routed to the PHONE speaker once they become ACTIVE.
    // Keep the intent until Android actually confirms the speaker route.
    private val speakerWanted = mutableSetOf<Call>()

    private var blockedUntil = 0L

    fun calls(): List<Call> = callbacks.keys.filter { it.state != Call.STATE_DISCONNECTED }
    fun hasCalls(): Boolean = calls().isNotEmpty()

    fun attach(value: SensactInCallService) {
        service = value
    }

    fun detach(value: SensactInCallService) {
        if (service !== value) return

        callbacks.forEach { (call, callback) -> call.unregisterCallback(callback) }
        callbacks.clear()
        pending.clear()
        speakerWanted.clear()
        service = null

        // InCallService can be destroyed after a call ends and recreated for the next call.
        // Keep the user's LIVE remote-control choice armed for the current BLE connection.
        AppState.call("No live call")
        AppState.audio("No call audio route", false)
        AppState.log(
            if (AppState.remoteEnabled)
                "Call ended. LIVE remote control remains enabled for the current C5 connection."
            else
                "Call service ended. LIVE remote control is OFF."
        )
    }

    fun add(call: Call) {
        if (callbacks.containsKey(call)) return

        var outgoingSpeakerHandled = false
        fun routeOutgoingCallToSpeaker() {
            if (outgoingSpeakerHandled || !callbacks.containsKey(call) ||
                call.state != Call.STATE_ACTIVE ||
                call.details.callDirection != Call.Details.DIRECTION_OUTGOING
            ) return

            val owner = service ?: return
            outgoingSpeakerHandled = true
            if (!owner.speakerConfirmed) requestSpeaker(call)
        }

        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                if (state == Call.STATE_ACTIVE) {
                    pending.remove(call)

                    if (speakerWanted.contains(call)) {
                        blockedUntil = SystemClock.elapsedRealtime() + 1500L
                        // A previous call may have left speakerConfirmed=true in the same
                        // InCallService instance. Reset it for THIS call before retrying.
                        service?.resetSpeakerConfirmation()
                        requestSpeaker(call)
                    }
                    routeOutgoingCallToSpeaker()
                }

                if (state == Call.STATE_DISCONNECTED) {
                    pending.remove(call)
                    speakerWanted.remove(call)
                }

                refresh()
            }

            override fun onDetailsChanged(call: Call, details: Call.Details) {
                routeOutgoingCallToSpeaker()
                refresh()
            }
        }

        callbacks[call] = callback
        call.registerCallback(callback, AppState.main)
        routeOutgoingCallToSpeaker()
        refresh()
    }

    fun remove(call: Call) {
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        pending.remove(call)
        speakerWanted.remove(call)
        refresh()
    }

    fun refresh() {
        val items = calls()
        val text = when (items.size) {
            0 -> "No live call"
            1 -> stateName(items[0].state)
            else -> "${items.size} calls — remote actions paused; use on-screen controls"
        }

        AppState.call(text)
        if (items.isEmpty()) AppState.audio("No call audio route", false)
        service?.updateCallNotification()
    }

    fun phase(call: Call): CallPhase = when (call.state) {
        Call.STATE_RINGING -> CallPhase.RINGING
        Call.STATE_ACTIVE -> CallPhase.ACTIVE
        Call.STATE_CONNECTING,
        Call.STATE_DIALING,
        Call.STATE_SELECT_PHONE_ACCOUNT -> CallPhase.CONNECTING
        Call.STATE_DISCONNECTING -> CallPhase.ENDING
        Call.STATE_DISCONNECTED -> CallPhase.IDLE
        else -> CallPhase.OTHER
    }

    fun stateName(state: Int): String = when (state) {
        Call.STATE_RINGING -> "Incoming call"
        Call.STATE_ACTIVE -> "Call active"
        Call.STATE_HOLDING -> "Call on hold"
        Call.STATE_CONNECTING,
        Call.STATE_DIALING -> "Connecting call"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a calling account"
        Call.STATE_DISCONNECTING -> "Ending call"
        Call.STATE_DISCONNECTED -> "Call ended"
        else -> "Call state $state"
    }

    fun callerNumber(call: Call): String? =
        call.details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }

    /**
     * Android 11+ can perform the contacts lookup for an InCallService when the app
     * holds READ_CONTACTS. Fall back to the carrier-provided display name, then number.
     */
    fun callerName(call: Call): String? =
        call.details.contactDisplayName?.takeIf { it.isNotBlank() }
            ?: call.details.callerDisplayName?.takeIf { it.isNotBlank() }

    fun callerLabel(call: Call): String =
        callerName(call) ?: callerNumber(call) ?: "Private / unknown caller"

    /** Short press: answer a ringing call or end an active call. */
    fun hardwarePress() {
        val items = calls()
        if (service == null || items.size != 1) {
            AppState.log(
                "Remote press ignored: ${if (items.size > 1) "multiple calls" else "no controllable live call"}."
            )
            return
        }

        val call = items[0]
        if (pending.containsKey(call)) {
            AppState.log("Remote press ignored: call transition pending.")
            return
        }

        when (ButtonPolicy.action(phase(call), items.size, SystemClock.elapsedRealtime(), blockedUntil)) {
            ButtonAction.ANSWER -> answer(call)
            ButtonAction.END -> end(call)
            ButtonAction.IGNORE -> AppState.log("Remote press ignored: call not ready or post-answer guard.")
        }
    }

    /** Long press: reject only while the call is still ringing. */
    fun hardwareLongPress() {
        val items = calls()
        if (service == null || items.size != 1) {
            AppState.log(
                "Remote long press ignored: ${if (items.size > 1) "multiple calls" else "no controllable live call"}."
            )
            return
        }

        val call = items[0]
        if (pending.containsKey(call)) {
            AppState.log("Remote long press ignored: call transition pending.")
            return
        }

        if (call.state == Call.STATE_RINGING) {
            reject(call, "SensaCT long press")
        } else {
            AppState.log("Remote long press ignored: it only rejects a ringing call.")
        }
    }

    fun answer(call: Call) {
        if (!callbacks.containsKey(call) || call.state != Call.STATE_RINGING || pending.containsKey(call)) return

        pending[call] = ++operationId
        speakerWanted.add(call)
        service?.resetSpeakerConfirmation()
        blockedUntil = SystemClock.elapsedRealtime() + 1500L

        try {
            call.answer(VideoProfile.STATE_AUDIO_ONLY)
            AppState.log("Answer requested. Phone-speaker routing will be requested after ACTIVE.")
            pendingTimeout(call)
        } catch (e: RuntimeException) {
            pending.remove(call)
            speakerWanted.remove(call)
            AppState.log("Answer failed: ${e.javaClass.simpleName}")
        }
    }

    fun reject(call: Call, source: String = "on-screen control") {
        if (!callbacks.containsKey(call) || call.state != Call.STATE_RINGING || pending.containsKey(call)) return

        pending[call] = ++operationId
        try {
            call.reject(false, null)
            AppState.log("Reject requested by $source.")
            pendingTimeout(call)
        } catch (e: RuntimeException) {
            pending.remove(call)
            AppState.log("Reject failed: ${e.javaClass.simpleName}")
        }
    }

    fun end(call: Call) {
        if (!callbacks.containsKey(call) || call.state == Call.STATE_DISCONNECTED || pending.containsKey(call)) return

        pending[call] = ++operationId
        try {
            call.disconnect()
            AppState.log("End-call requested.")
            pendingTimeout(call)
        } catch (e: RuntimeException) {
            pending.remove(call)
            AppState.log("End-call failed: ${e.javaClass.simpleName}")
        }
    }

    private fun pendingTimeout(call: Call) {
        val expectedOperation = pending[call] ?: return

        AppState.main.postDelayed({
            if (pending[call] == expectedOperation) {
                pending.remove(call)
                if (call.state != Call.STATE_ACTIVE) speakerWanted.remove(call)
                AppState.log("Call operation still unconfirmed after 8 seconds; inspect call screen.")
            }
        }, 8000L)
    }

    /**
     * Start/restart a bounded set of speaker-route attempts. This is intentionally
     * retried because the speaker endpoint can appear only after the call becomes ACTIVE.
     */
    fun requestSpeaker(call: Call? = calls().firstOrNull { it.state == Call.STATE_ACTIVE }) {
        if (call == null || call.state != Call.STATE_ACTIVE) {
            AppState.log("Speaker request ignored: no active call.")
            return
        }

        speakerWanted.add(call)
        val owner = service ?: return
        val attemptToken = owner.beginSpeakerAttempt()
        val delays = longArrayOf(0L, 350L, 900L, 1800L, 3200L, 5000L)

        delays.forEach { wait ->
            AppState.main.postDelayed({
                if (
                    service === owner &&
                    owner.audioAttempt == attemptToken &&
                    callbacks.containsKey(call) &&
                    call.state == Call.STATE_ACTIVE &&
                    speakerWanted.contains(call) &&
                    !owner.speakerConfirmed
                ) {
                    owner.requestSpeakerRoute()
                }
            }, wait)
        }

        AppState.main.postDelayed({
            if (
                service === owner &&
                owner.audioAttempt == attemptToken &&
                call.state == Call.STATE_ACTIVE &&
                speakerWanted.contains(call) &&
                !owner.speakerConfirmed
            ) {
                AppState.log("WARNING: Android has not confirmed phone-speaker routing. Use the on-screen Speaker button and inspect the call audio.")
            }
        }, 7000L)
    }

    /** Called when Android reports that the set of available call endpoints changed. */
    fun retrySpeakerIfNeeded() {
        val call = calls().firstOrNull {
            it.state == Call.STATE_ACTIVE && speakerWanted.contains(it)
        } ?: return

        val owner = service ?: return
        if (!owner.speakerConfirmed) owner.requestSpeakerRoute()
    }

    /** Stop automatic retries once Android confirms the speaker endpoint. */
    fun onSpeakerConfirmed() {
        calls().filter { it.state == Call.STATE_ACTIVE }.forEach { speakerWanted.remove(it) }
        AppState.log("Phone speaker confirmed by Android.")
    }

    fun mute() {
        val owner = service ?: return
        owner.setMuted(!AppState.muted)
    }

    fun hold(call: Call) {
        if (call.state == Call.STATE_ACTIVE && call.details.can(Call.Details.CAPABILITY_HOLD)) {
            call.hold()
        } else if (call.state == Call.STATE_HOLDING) {
            call.unhold()
        }
    }

    fun dtmf(call: Call, digit: Char) {
        if (call.state != Call.STATE_ACTIVE || digit !in "0123456789*#") return
        call.playDtmfTone(digit)
        AppState.main.postDelayed({
            if (callbacks.containsKey(call)) call.stopDtmfTone()
        }, 160L)
    }
}
