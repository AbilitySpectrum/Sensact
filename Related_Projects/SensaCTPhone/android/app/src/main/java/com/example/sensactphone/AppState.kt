package com.example.sensactphone

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SensactApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.log("App opened. Remote call control is OFF until explicitly enabled.")
    }
}

/** All changes to this process-local state happen on the main thread. Nothing is uploaded. */
object AppState {
    val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private val logs = ArrayDeque<String>()
    var bleStatus = "Not connected"; private set
    var subscribed = false; private set
    var remoteEnabled = false; private set
    var receivedCount = 0; private set
    var lastEvent = "No button event yet"; private set
    var callStatus = "No live call"; private set
    var routeStatus = "No call audio route"; private set
    var muted = false; private set
    private var lastRemoteMs = -10000L

    fun watch(listener: () -> Unit) { listeners.add(listener); listener() }
    fun unwatch(listener: () -> Unit) { listeners.remove(listener) }
    fun changed() { listeners.toList().forEach { it() } }
    fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs.addLast("$time  $message")
        while (logs.size > 100) logs.removeFirst()
        changed()
    }
    fun logText(): String = logs.joinToString("\n")
    fun clearLog() { logs.clear(); changed() }
    fun link(status: String, ready: Boolean = false) {
        bleStatus = status
        subscribed = ready
        if (!ready) remoteEnabled = false
        changed()
    }
    fun arm(enabled: Boolean) {
        remoteEnabled = enabled && subscribed
        lastRemoteMs = -10000L
        log(if (remoteEnabled) "LIVE remote control enabled for this connection."
        else "LIVE remote control disabled.")
    }
    fun call(status: String) { callStatus = status; changed() }
    fun audio(status: String, microphoneMuted: Boolean = muted) {
        routeStatus = status; muted = microphoneMuted; changed()
    }
    fun receive(event: ButtonEvent) {
        receivedCount++
        lastEvent = event.payload
        log("Received $lastEvent")
        if (!remoteEnabled) { log("Event logged only: live control is OFF."); return }
        val now = SystemClock.elapsedRealtime()
        if (now - lastRemoteMs < 400L) { log("Rapid duplicate/bounce event ignored."); return }
        lastRemoteMs = now

        when (event.gesture) {
            RemoteGesture.SHORT -> CallController.hardwarePress()
            RemoteGesture.LONG -> CallController.hardwareLongPress()
        }
    }
}
