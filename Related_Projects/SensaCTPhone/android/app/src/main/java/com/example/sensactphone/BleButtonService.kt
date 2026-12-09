@file:Suppress("DEPRECATION")
package com.example.sensactphone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.util.UUID

/** One explicitly selected C5 connection. No audio profile, characteristic read or event replay. */
@SuppressLint("MissingPermission")
class BleButtonService : Service() {
    private var activeGatt: BluetoothGatt? = null
    private var ready = false
    private val sequence = ButtonSequence()
    private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "SensaCT Bluetooth connection", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopSelf(); return START_NOT_STICKY }
        if (!hasPermissions()) { AppState.log("Bluetooth permission is missing."); stopSelf(); return START_NOT_STICKY }
        try { startForeground(ID, notification("Connecting to selected SensaCT"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
        catch (e: RuntimeException) { AppState.log("Could not start Bluetooth service: ${e.javaClass.simpleName}"); stopSelf(); return START_NOT_STICKY }
        val address = intent?.getStringExtra(ADDRESS)
        if (address.isNullOrEmpty()) { stopSelf(); return START_NOT_STICKY }
        connect(address)
        // An unexpected process death must not silently re-arm call control.
        return START_NOT_STICKY
    }
    private fun hasPermissions(): Boolean = Build.VERSION.SDK_INT < 31 ||
            (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED)
    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 11, Intent(this, BleButtonService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("SensaCT button listener")
            .setContentText(text).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build()).build()
    }
    private fun status(text: String, subscribed: Boolean = false) {
        AppState.link(text, subscribed)
        getSystemService(NotificationManager::class.java).notify(ID, notification(text))
    }
    private fun connect(address: String) {
        clearGatt()
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { status("Bluetooth unavailable/off"); return }
        status("Connecting…")
        sequence.reset()
        try {
            val device = adapter.getRemoteDevice(address)
            activeGatt = device.connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE)
            val token = generation
            AppState.main.postDelayed({
                if (generation == token && !ready) {
                    AppState.log("BLE setup timed out. Disconnect nRF Connect and try again.")
                    clearGatt(); status("Connection/subscription timed out")
                }
            }, 20000L)
        } catch (e: RuntimeException) { clearGatt(); status("Could not connect"); AppState.log(e.javaClass.simpleName) }
    }
    private fun fail(gatt: BluetoothGatt, text: String) {
        if (gatt !== activeGatt) return
        AppState.log(text); clearGatt(); status("Disconnected — tap Scan to retry")
    }
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            AppState.main.post {
                if (gatt !== activeGatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    fail(gatt, "BLE disconnected (status $status). Remote control disabled.")
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    sequence.reset()
                    this@BleButtonService.status("Connected — discovering services…")
                    if (!gatt.discoverServices()) fail(gatt, "Service discovery could not start.")
                }
            }
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            AppState.main.post {
                if (gatt !== activeGatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { fail(gatt, "Service discovery failed: $status"); return@post }
                val characteristic = gatt.getService(SERVICE_UUID)?.getCharacteristic(BUTTON_UUID)
                if (characteristic == null || characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0) {
                    fail(gatt, "Expected C5 NOTIFY characteristic was not found."); return@post
                }
                val descriptor = characteristic.getDescriptor(CCCD)
                if (descriptor == null || !gatt.setCharacteristicNotification(characteristic, true)) {
                    fail(gatt, "Could not enable local notifications."); return@post
                }
                this@BleButtonService.status("Connected — enabling notifications…")
                val started = if (Build.VERSION.SDK_INT >= 33) {
                    gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                } else {
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(descriptor)
                }
                if (!started) fail(gatt, "Could not write notification subscription.")
            }
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            AppState.main.post {
                if (gatt !== activeGatt || descriptor.uuid != CCCD) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { fail(gatt, "Subscription rejected: $status"); return@post }
                ready = true
                this@BleButtonService.status("Connected • notifications ON", true)
                AppState.log("C5 subscribed. Press SensaCT; events are logged until live control is enabled.")
            }
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) accept(gatt, characteristic.uuid, characteristic.value?.clone() ?: byteArrayOf())
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            accept(gatt, characteristic.uuid, value.clone())
        }
    }
    private fun accept(gatt: BluetoothGatt, uuid: UUID, bytes: ByteArray) {
        AppState.main.post {
            if (gatt !== activeGatt || !ready || uuid != BUTTON_UUID) return@post
            if (bytes.size !in 6..17 || bytes.any { it.toInt() !in 32..126 }) {
                AppState.log("Ignored malformed button message."); return@post
            }
            val payload = bytes.toString(Charsets.US_ASCII)
            val event = sequence.accept(payload)
            if (event == null) { AppState.log("Ignored duplicate, old or unsupported event."); return@post }
            AppState.receive(event)
        }
    }
    private fun clearGatt() {
        generation++; ready = false; sequence.reset()
        val old = activeGatt; activeGatt = null
        try { old?.disconnect(); old?.close() } catch (_: RuntimeException) { }
        AppState.link("Not connected")
    }
    override fun onDestroy() {
        clearGatt(); stopForeground(STOP_FOREGROUND_REMOVE)
        AppState.log("Bluetooth listener stopped. Reconnect and enable live control again when needed.")
        super.onDestroy()
    }
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("7d2a0001-9c7d-4c6d-a8c4-6f6e4c534143")
        val BUTTON_UUID: UUID = UUID.fromString("7d2a0002-9c7d-4c6d-a8c4-6f6e4c534143")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val ADDRESS = "selected_address"
        const val STOP = "com.example.sensactphone.STOP_BLE"
        const val CHANNEL = "sensact_ble"
        const val ID = 41
    }
}
