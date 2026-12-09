package com.example.sensactphone

import android.os.SystemClock

/** A self-contained simulation: never calls Android Telecom or controls real calls. */
object DemoModel {
    var phase = CallPhase.IDLE; private set
    var route = "No simulated audio"; private set
    var events = 0; private set
    private var blockedUntil = 0L
    private var generation = 0

    fun incoming() {
        if (phase != CallPhase.IDLE) { AppState.log("DEMO: reset/end the current demo first."); return }
        generation++
        phase = CallPhase.RINGING; route = "Waiting for a deliberate press"
        blockedUntil = 0L
        AppState.log("DEMO: incoming call. It will NOT answer automatically.")
    }
    fun press() {
        events++
        val action = ButtonPolicy.action(phase, if (phase == CallPhase.IDLE) 0 else 1,
            SystemClock.elapsedRealtime(), blockedUntil)
        when (action) {
            ButtonAction.ANSWER -> {
                val token = ++generation
                phase = CallPhase.CONNECTING; route = "Speaker request (simulated)"
                blockedUntil = SystemClock.elapsedRealtime() + 1500L
                AppState.log("DEMO event $events: answer requested.")
                AppState.main.postDelayed({
                    if (generation == token && phase == CallPhase.CONNECTING) {
                        phase = CallPhase.ACTIVE; route = "Speaker ON (SIMULATED)"
                        AppState.log("DEMO: active call; speaker state simulated, not a hardware test.")
                    }
                }, 600L)
            }
            ButtonAction.END -> end("DEMO: call ended by simulated SensaCT press.")
            ButtonAction.IGNORE -> AppState.log("DEMO event $events: ignored (idle or transition guard).")
        }
    }
    fun reject() {
        if (phase == CallPhase.RINGING) end("DEMO: ringing call rejected by on-screen control.")
    }
    private fun end(message: String) {
        val token = ++generation
        phase = CallPhase.ENDING; route = "Ending simulated call"
        AppState.log(message)
        AppState.main.postDelayed({ if (generation == token) reset() }, 500L)
    }
    fun reset() {
        generation++; phase = CallPhase.IDLE; route = "No simulated audio"; blockedUntil = 0L
        AppState.changed()
    }
}
