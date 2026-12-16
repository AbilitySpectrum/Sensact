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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.util.UUID

/** Keeps a connection to the C5 selected in Setup and subscribes again after each reconnect. */
@SuppressLint("MissingPermission")
class BleButtonService : Service() {
    private var activeGatt: BluetoothGatt? = null
    private var ready = false
    private val sequence = ButtonSequence()
    private var targetAddress: String? = null
    private var retryDelayMs = FIRST_RETRY_MS
    private val retryTask = Runnable { connect(autoConnect = true) }
    private val setupTimeout = Runnable {
        retryConnection("C5 connection setup timed out.")
    }
    private val adapterEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED || targetAddress == null) return
            if (!canConnect(this@BleButtonService)) {
                stopSelf()
                return
            }
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> if (adapter.isEnabled && activeGatt == null) {
                    connect(autoConnect = true)
                }
                BluetoothAdapter.STATE_OFF -> if (!adapter.isEnabled) {
                    clearGatt()
                    status("Bluetooth off. Waiting for it to turn on.")
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "SensaCT Bluetooth connection", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val adapterFilter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(adapterEvents, adapterFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(adapterEvents, adapterFilter)
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            AppState.disconnectC5()
            clearGatt()
            stopSelf()
            return START_NOT_STICKY
        }
        val selection = intent?.getStringExtra(ADDRESS)
        val address = selection ?: AppState.selectedC5Address
        if (address == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!canConnect(this)) {
            AppState.log("Bluetooth permission is missing.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (selection == null && targetAddress == address) return START_STICKY
        try { startForeground(ID, notification("Connecting to selected SensaCT"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
        catch (e: RuntimeException) { AppState.log("Could not start Bluetooth service: ${e.javaClass.simpleName}"); stopSelf(); return START_NOT_STICKY }

        if (selection != null) AppState.selectC5(address)
        targetAddress = address
        retryDelayMs = FIRST_RETRY_MS
        connect(autoConnect = selection == null)
        return START_STICKY
    }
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
    private fun connect(autoConnect: Boolean) {
        val address = targetAddress ?: return
        if (AppState.selectedC5Address != address) return
        clearGatt()
        if (!canConnect(this)) {
            AppState.log("Bluetooth permission is missing.")
            stopSelf()
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            status("Bluetooth off. Waiting for it to turn on.")
            return
        }
        status(if (autoConnect) "Waiting for selected C5" else "Connecting to selected C5…")
        try {
            val device = adapter.getRemoteDevice(address)
            activeGatt = device.connectGatt(this, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
            if (activeGatt == null) {
                retryConnection("Android could not open the Bluetooth connection.")
            } else if (!autoConnect) {
                AppState.main.postDelayed(setupTimeout, SETUP_TIMEOUT_MS)
            }
        } catch (e: RuntimeException) {
            retryConnection("Could not connect to the C5: ${e.javaClass.simpleName}.")
        }
    }
    private fun retryConnection(message: String) {
        clearGatt()
        val address = targetAddress ?: return
        if (AppState.selectedC5Address != address) return
        status("C5 disconnected. Reconnecting automatically…")
        AppState.log(message)
        AppState.main.postDelayed(retryTask, retryDelayMs)
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_MS)
    }
    private fun fail(gatt: BluetoothGatt, text: String) {
        if (gatt !== activeGatt) return
        retryConnection(text)
    }
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            AppState.main.post {
                if (gatt !== activeGatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    fail(gatt, "BLE disconnected (status $status). Waiting for the saved C5.")
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    sequence.reset()
                    AppState.main.removeCallbacks(setupTimeout)
                    AppState.main.postDelayed(setupTimeout, SETUP_TIMEOUT_MS)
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
                if (gatt !== activeGatt || descriptor.uuid != CCCD || descriptor.characteristic.uuid != BUTTON_UUID) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { fail(gatt, "Subscription rejected: $status"); return@post }
                ready = true
                retryDelayMs = FIRST_RETRY_MS
                AppState.main.removeCallbacks(setupTimeout)
                this@BleButtonService.status("Connected • notifications ON", true)
                AppState.log(if (AppState.remoteEnabled) "C5 connected. LIVE call control is ready."
                else "C5 connected. Check call control on Home and the default Phone role in Setup.")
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
        AppState.main.removeCallbacks(retryTask)
        AppState.main.removeCallbacks(setupTimeout)
        ready = false
        sequence.reset()
        val old = activeGatt; activeGatt = null
        try { old?.disconnect() } catch (_: RuntimeException) { }
        try { old?.close() } catch (_: RuntimeException) { }
        AppState.link("Not connected")
    }
    override fun onDestroy() {
        unregisterReceiver(adapterEvents)
        targetAddress = null
        clearGatt(); stopForeground(STOP_FOREGROUND_REMOVE)
        AppState.log("SensaCT Bluetooth listener stopped.")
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
        private const val FIRST_RETRY_MS = 1000L
        private const val MAX_RETRY_MS = 30000L
        private const val SETUP_TIMEOUT_MS = 20000L

        fun canConnect(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
