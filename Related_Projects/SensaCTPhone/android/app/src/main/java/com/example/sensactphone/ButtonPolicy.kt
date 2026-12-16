package com.example.sensactphone

/** Pure Kotlin logic shared by the demo and the real Telecom controller. */
enum class CallPhase { IDLE, RINGING, CONNECTING, ACTIVE, ENDING, OTHER }
enum class ButtonAction { ANSWER, END, IGNORE }
enum class RemoteGesture { SHORT, LONG }

data class ButtonEvent(val gesture: RemoteGesture, val number: Long) {
    val payload: String
        get() = when (gesture) {
            RemoteGesture.SHORT -> "BUTTON:$number"
            RemoteGesture.LONG -> "LONG:$number"
        }
}

object ButtonPolicy {
    fun action(phase: CallPhase, callCount: Int, nowMs: Long, blockedUntilMs: Long): ButtonAction {
        if (callCount != 1 || nowMs < blockedUntilMs) return ButtonAction.IGNORE
        return when (phase) {
            CallPhase.RINGING -> ButtonAction.ANSWER
            CallPhase.ACTIVE -> ButtonAction.END
            else -> ButtonAction.IGNORE
        }
    }
}

/** Accepts only fresh BUTTON:<uint32> or LONG:<uint32> notifications.
 * Reset for each new BLE connection: the C5 counter resets when the board reboots.
 * This suppresses duplicates/out-of-order messages; it is NOT authentication.
 */
class ButtonSequence {
    private var previous: Long? = null
    private val format = Regex("^(BUTTON|LONG):([0-9]{1,10})$")

    fun reset() { previous = null }

    fun accept(payload: String): ButtonEvent? {
        val match = format.matchEntire(payload) ?: return null
        val number = match.groupValues[2].toLongOrNull() ?: return null
        if (number !in 0..0xffffffffL) return null

        previous?.let {
            val delta = (number - it) and 0xffffffffL
            if (delta == 0L || delta >= 0x80000000L) return null
        }
        previous = number

        val gesture = if (match.groupValues[1] == "LONG") {
            RemoteGesture.LONG
        } else {
            RemoteGesture.SHORT
        }
        return ButtonEvent(gesture, number)
    }
}
