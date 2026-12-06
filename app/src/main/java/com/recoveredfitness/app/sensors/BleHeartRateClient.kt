package com.recoveredfitness.app.sensors

import android.annotation.SuppressLint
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
import android.os.ParcelUuid
import com.recoveredfitness.core.sensors.HeartRateMeasurement
import com.recoveredfitness.core.sensors.HeartRateMeasurementParser
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class BleSensorStatus(val state: String, val deviceName: String? = null, val message: String? = null)
data class TimestampedHeartRate(val timestampMillis: Long, val measurement: HeartRateMeasurement)

/** Bluetooth SIG heart-rate transport. Parsing remains in the pure core-sensors module. */
@SuppressLint("MissingPermission")
class BleHeartRateClient(private val context: Context) {
    companion object {
        val HEART_RATE_SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CCC_DESCRIPTOR: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val bluetoothManager get() = context.getSystemService(BluetoothManager::class.java)
    private var gatt: BluetoothGatt? = null
    private var scanning = false
    private val mutableStatus = MutableStateFlow(BleSensorStatus("DISCONNECTED"))
    private val mutableMeasurement = MutableStateFlow<TimestampedHeartRate?>(null)
    val status: StateFlow<BleSensorStatus> = mutableStatus
    val measurement: StateFlow<TimestampedHeartRate?> = mutableMeasurement

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!scanning) return
            stopScan()
            connect(result.device)
        }
        override fun onScanFailed(errorCode: Int) {
            scanning = false
            mutableStatus.value = BleSensorStatus("FAILED", message = "BLE scan failed with code $errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothGatt.STATE_CONNECTED -> {
                    mutableStatus.value = BleSensorStatus("CONNECTED", gatt.device.name, "discovering services")
                    gatt.discoverServices()
                }
                BluetoothGatt.STATE_DISCONNECTED -> {
                    mutableStatus.value = BleSensorStatus("DISCONNECTED", gatt.device.name, if (status != 0) "disconnect status $status" else null)
                    gatt.close()
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val characteristic = gatt.getService(HEART_RATE_SERVICE)?.getCharacteristic(HEART_RATE_MEASUREMENT)
            if (status != BluetoothGatt.GATT_SUCCESS || characteristic == null) {
                mutableStatus.value = BleSensorStatus("FAILED", gatt.device.name, "heart-rate service or measurement characteristic unavailable")
                return
            }
            gatt.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(CCC_DESCRIPTOR)
            if (descriptor != null) {
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                gatt.writeDescriptor(descriptor)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mutableStatus.value = BleSensorStatus("CONNECTED", gatt.device.name, "heart-rate notifications enabled")
        }

        @Deprecated("Android framework callback")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid == HEART_RATE_MEASUREMENT) {
                val parsed = runCatching { HeartRateMeasurementParser.parse(characteristic.value) }.getOrNull()
                if (parsed != null) mutableMeasurement.value = TimestampedHeartRate(System.currentTimeMillis(), parsed)
            }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == HEART_RATE_MEASUREMENT) {
                val parsed = runCatching { HeartRateMeasurementParser.parse(value) }.getOrNull()
                if (parsed != null) mutableMeasurement.value = TimestampedHeartRate(System.currentTimeMillis(), parsed)
            }
        }
    }

    fun scanAndConnect() {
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
        scanning = true
        mutableStatus.value = BleSensorStatus("SCANNING")
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(HEART_RATE_SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
    }

    fun connect(device: BluetoothDevice) {
        mutableStatus.value = BleSensorStatus("CONNECTING", device.name)
        gatt?.close()
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        stopScan()
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        mutableStatus.value = BleSensorStatus("DISCONNECTED")
    }
}
