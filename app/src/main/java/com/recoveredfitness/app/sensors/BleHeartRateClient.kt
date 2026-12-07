package com.recoveredfitness.app.sensors

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.recoveredfitness.core.sensors.HeartRateMeasurement
import com.recoveredfitness.core.sensors.HeartRateMeasurementParser
import com.recoveredfitness.core.sensors.LiveSensorHub
import com.recoveredfitness.core.sensors.LiveSensorReading
import com.recoveredfitness.core.sensors.ReconnectPolicy
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class BleSensorStatus(val state: String, val deviceName: String? = null, val message: String? = null)
data class TimestampedHeartRate(val timestampMillis: Long, val measurement: HeartRateMeasurement)
/** A heart-rate device seen during a scan. The user picks one; nothing connects automatically. */
data class BleCandidate(val address: String, val name: String?, val rssi: Int)

/** Bluetooth SIG heart-rate transport. Parsing remains in the pure core-sensors module. */
@SuppressLint("MissingPermission")
class BleHeartRateClient(private val context: Context) {
    companion object {
        val HEART_RATE_SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CCC_DESCRIPTOR: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val CSC_SERVICE: UUID = UUID.fromString("00001816-0000-1000-8000-00805f9b34fb")
        val CSC_MEASUREMENT: UUID = UUID.fromString("00002a5b-0000-1000-8000-00805f9b34fb")
        val POWER_SERVICE: UUID = UUID.fromString("00001818-0000-1000-8000-00805f9b34fb")
        val POWER_MEASUREMENT: UUID = UUID.fromString("00002a63-0000-1000-8000-00805f9b34fb")
        val RSC_SERVICE: UUID = UUID.fromString("00001814-0000-1000-8000-00805f9b34fb")
        val RSC_MEASUREMENT: UUID = UUID.fromString("00002a53-0000-1000-8000-00805f9b34fb")
        /** Services this client can subscribe to, with the notifying characteristic of each. */
        val SUBSCRIPTIONS: List<Pair<UUID, UUID>> = listOf(
            HEART_RATE_SERVICE to HEART_RATE_MEASUREMENT, CSC_SERVICE to CSC_MEASUREMENT,
            POWER_SERVICE to POWER_MEASUREMENT, RSC_SERVICE to RSC_MEASUREMENT
        )
    }

    private val bluetoothManager get() = context.getSystemService(BluetoothManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val reconnectPolicy = ReconnectPolicy()
    private var gatt: BluetoothGatt? = null
    private var scanning = false
    private var targetAddress: String? = null
    private var userRequestedDisconnect = false
    private var notificationsEnabled = false
    private val mutableStatus = MutableStateFlow(BleSensorStatus("DISCONNECTED"))
    private val mutableMeasurement = MutableStateFlow<TimestampedHeartRate?>(null)
    private val mutableCandidates = MutableStateFlow<List<BleCandidate>>(emptyList())
    private val mutableLive = MutableStateFlow<LiveSensorReading?>(null)
    private val hub = LiveSensorHub()
    private val pendingSubscriptions = ArrayDeque<BluetoothGattCharacteristic>()
    /** Latest cadence, power or speed reading from CSC, cycling power or RSC sensors. Each emission is one new sample. */
    val live: StateFlow<LiveSensorReading?> = mutableLive
    val status: StateFlow<BleSensorStatus> = mutableStatus
    val measurement: StateFlow<TimestampedHeartRate?> = mutableMeasurement
    val candidates: StateFlow<List<BleCandidate>> = mutableCandidates

    private val scanTimeout = Runnable { stopScan(); if (mutableStatus.value.state == "SCANNING") mutableStatus.value = BleSensorStatus("DISCONNECTED", message = "Scan finished: ${mutableCandidates.value.size} sensor(s) found") }
    private val connectTimeout = Runnable { failConnection("connection timed out") }
    private val reconnect = Runnable { targetAddress?.let { openGatt(it) } }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!scanning) return
            val candidate = BleCandidate(result.device.address, result.device.name, result.rssi)
            mutableCandidates.value = mutableCandidates.value.filter { it.address != candidate.address } + candidate
        }
        override fun onScanFailed(errorCode: Int) {
            scanning = false
            handler.removeCallbacks(scanTimeout)
            mutableStatus.value = BleSensorStatus("FAILED", message = "BLE scan failed with code $errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (gatt !== this@BleHeartRateClient.gatt) { gatt.close(); return@post }
                when (newState) {
                    BluetoothGatt.STATE_CONNECTED -> {
                        mutableStatus.value = BleSensorStatus("CONNECTED", gatt.device.name, "discovering services")
                        gatt.discoverServices()
                    }
                    BluetoothGatt.STATE_DISCONNECTED -> onLinkLost(gatt, status)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val found = SUBSCRIPTIONS.mapNotNull { (service, characteristic) -> gatt.getService(service)?.getCharacteristic(characteristic) }
            if (status != BluetoothGatt.GATT_SUCCESS || found.isEmpty()) {
                handler.post { failConnection("no supported sensor service (heart rate, cadence, power or running) found") }
                return
            }
            handler.post { pendingSubscriptions.clear(); pendingSubscriptions.addAll(found); subscribeNext(gatt) }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            handler.post {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (pendingSubscriptions.isNotEmpty()) { subscribeNext(gatt); return@post }
                    handler.removeCallbacks(connectTimeout)
                    notificationsEnabled = true
                    reconnectPolicy.onConnected()
                    mutableStatus.value = BleSensorStatus("CONNECTED", gatt.device.name, "sensor notifications enabled")
                } else failConnection("could not enable sensor notifications (status $status)")
            }
        }

        @Deprecated("Android framework callback")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            publish(characteristic.uuid, characteristic.value)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            publish(characteristic.uuid, value)
        }

        private fun publish(uuid: UUID, value: ByteArray?) {
            if (value == null) return
            val now = System.currentTimeMillis()
            when (uuid) {
                HEART_RATE_MEASUREMENT -> runCatching { HeartRateMeasurementParser.parse(value) }.getOrNull()
                    ?.let { mutableMeasurement.value = TimestampedHeartRate(now, it) }
                CSC_MEASUREMENT -> hub.onCsc(now, value)?.let { mutableLive.value = it }
                POWER_MEASUREMENT -> hub.onPower(now, value)?.let { mutableLive.value = it }
                RSC_MEASUREMENT -> hub.onRunning(now, value)?.let { mutableLive.value = it }
            }
        }
    }

    /** Enables notifications one characteristic at a time: Android allows a single outstanding descriptor write. */
    private fun subscribeNext(gatt: BluetoothGatt) {
        val characteristic = pendingSubscriptions.removeFirstOrNull() ?: return
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CCC_DESCRIPTOR)
        if (descriptor == null) { subscribeNext(gatt); return }
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        gatt.writeDescriptor(descriptor)
    }

    /** Scans for heart-rate devices and lists them. It never connects by itself. */
    fun startScan() {
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            mutableStatus.value = BleSensorStatus("FAILED", message = "Bluetooth unavailable or disabled")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            mutableStatus.value = BleSensorStatus("FAILED", message = "BLE scanner unavailable")
            return
        }
        stopScan()
        mutableCandidates.value = emptyList()
        scanning = true
        mutableStatus.value = BleSensorStatus("SCANNING", message = "Select a device from the list")
        val filters = SUBSCRIPTIONS.map { ScanFilter.Builder().setServiceUuid(ParcelUuid(it.first)).build() }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, scanCallback)
        handler.postDelayed(scanTimeout, ReconnectPolicy.SCAN_TIMEOUT_MILLIS)
    }

    fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        if (!scanning) return
        scanning = false
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
    }

    /** Connects to the device the user selected, identified by its address. */
    fun connect(address: String) {
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
            mutableStatus.value = BleSensorStatus("FAILED", message = "Invalid or unavailable sensor address")
            return
        }
        stopScan()
        cancelPending()
        userRequestedDisconnect = false
        reconnectPolicy.reset()
        targetAddress = address
        openGatt(address)
    }

    private fun openGatt(address: String) {
        val device = bluetoothManager?.adapter?.getRemoteDevice(address) ?: run { failConnection("Bluetooth unavailable"); return }
        notificationsEnabled = false
        mutableStatus.value = BleSensorStatus("CONNECTING", device.name)
        gatt?.close()
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        handler.removeCallbacks(connectTimeout)
        handler.postDelayed(connectTimeout, ReconnectPolicy.CONNECT_TIMEOUT_MILLIS)
    }

    private fun onLinkLost(lost: BluetoothGatt, status: Int) {
        handler.removeCallbacks(connectTimeout)
        lost.close()
        gatt = null
        mutableMeasurement.value = null; mutableLive.value = null
        if (userRequestedDisconnect) return
        val delay = reconnectPolicy.nextDelayMillis()
        if (delay == null || targetAddress == null) {
            mutableStatus.value = BleSensorStatus("FAILED", lost.device.name, "sensor lost (status $status); retries exhausted. Select the sensor again to reconnect")
        } else {
            mutableStatus.value = BleSensorStatus("RECONNECTING", lost.device.name, "link lost (status $status); retry ${reconnectPolicy.attempts} of ${reconnectPolicy.maxAttempts} in ${delay / 1000}s")
            handler.postDelayed(reconnect, delay)
        }
    }

    private fun failConnection(message: String) {
        cancelPending()
        gatt?.disconnect(); gatt?.close(); gatt = null
        mutableMeasurement.value = null; mutableLive.value = null
        mutableStatus.value = BleSensorStatus("FAILED", message = message)
    }

    private fun cancelPending() {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(reconnect)
    }

    /** User-requested disconnect: no retry, no stale reading left behind. */
    fun disconnect() {
        userRequestedDisconnect = true
        targetAddress = null
        stopScan()
        cancelPending()
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        mutableMeasurement.value = null; mutableLive.value = null
        mutableStatus.value = BleSensorStatus("DISCONNECTED")
    }

    /** Lifecycle cleanup when the UI goes away: stop scanning, keep an established connection. */
    fun onUiStopped() = stopScan()
}
