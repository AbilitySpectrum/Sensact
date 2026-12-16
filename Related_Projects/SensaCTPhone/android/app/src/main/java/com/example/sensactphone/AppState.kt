package com.example.sensactphone

import android.app.Application
import android.app.role.RoleManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SensactApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.initialize(this)
    }
}

/** Main-thread app state. Device and call-control choices are stored locally. */
object AppState {
    val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private val logs = ArrayDeque<String>()
    private lateinit var preferences: SharedPreferences
    private var roleManager: RoleManager? = null
    var selectedC5Address: String? = null; private set
    var controlRequested = false; private set
    var bleStatus = "Not connected"; private set
    var subscribed = false; private set
    val remoteEnabled: Boolean
        get() = subscribed && controlRequested && isDefaultDialer()
    var receivedCount = 0; private set
    var lastEvent = "No button event yet"; private set
    var callStatus = "No live call"; private set
    var routeStatus = "No call audio route"; private set
    var muted = false; private set
    private var lastRemoteMs = -10000L

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("sensact_connection", Context.MODE_PRIVATE)
        roleManager = context.getSystemService(RoleManager::class.java)
        selectedC5Address = preferences.getString("selected_c5", null)
        controlRequested = selectedC5Address != null && preferences.getBoolean("call_control", false)
    }

    fun isDefaultDialer(): Boolean = roleManager?.isRoleHeld(RoleManager.ROLE_DIALER) == true

    fun selectC5(address: String) {
        if (selectedC5Address != address) subscribed = false
        selectedC5Address = address
        controlRequested = true
        lastRemoteMs = -10000L
        preferences.edit().putString("selected_c5", address).putBoolean("call_control", true).apply()
        log("C5 selected. Call control is enabled when the Bluetooth link and Phone role are ready.")
    }

    fun disconnectC5() {
        selectedC5Address = null
        controlRequested = false
        preferences.edit().remove("selected_c5").remove("call_control").apply()
        link("Not connected")
    }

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
        subscribed = ready && selectedC5Address != null
        if (!subscribed) lastRemoteMs = -10000L
        changed()
    }
    fun arm(enabled: Boolean) {
        controlRequested = enabled && selectedC5Address != null
        preferences.edit().putBoolean("call_control", controlRequested).apply()
        lastRemoteMs = -10000L
        log(when {
            remoteEnabled -> "LIVE remote control enabled."
            controlRequested -> "Call control will resume when the Bluetooth link and Phone role are ready."
            else -> "LIVE remote control disabled."
        })
    }
    fun call(status: String) { callStatus = status; changed() }
    fun audio(status: String, microphoneMuted: Boolean = muted) {
        routeStatus = status; muted = microphoneMuted; changed()
    }
    fun receive(event: ButtonEvent) {
        receivedCount++
        lastEvent = event.payload
        log("Received $lastEvent")
        if (!remoteEnabled) { log("Event logged only: call control is unavailable or off."); return }
        val now = SystemClock.elapsedRealtime()
        if (now - lastRemoteMs < 400L) { log("Rapid duplicate/bounce event ignored."); return }
        lastRemoteMs = now

        when (event.gesture) {
            RemoteGesture.SHORT -> CallController.hardwarePress()
            RemoteGesture.LONG -> CallController.hardwareLongPress()
        }
    }
}
