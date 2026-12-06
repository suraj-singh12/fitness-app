package com.recoveredfitness.core.sensors

enum class SensorConnectionState { DISCONNECTED, SCANNING, CONNECTING, CONNECTED, RECONNECTING, FAILED }

data class HeartRateMeasurement(val heartRateBpm: Int, val energyExpendedJoules: Int? = null, val rrIntervalsMilliseconds: List<Int> = emptyList())

object HeartRateMeasurementParser {
    /** Parses the public Bluetooth SIG Heart Rate Measurement characteristic format. */
    fun parse(bytes: ByteArray): HeartRateMeasurement {
        require(bytes.isNotEmpty()) { "empty heart-rate measurement" }
        val flags = bytes[0].toInt() and 0xff
        var offset = 1
        val bpm = if ((flags and 0x01) == 0) {
            bytes[offset].toInt() and 0xff
        } else {
            require(bytes.size >= 3) { "truncated uint16 heart-rate value" }
            val value = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
            offset += 1
            value
        }
        offset += 1
        val energy = if ((flags and 0x08) != 0) {
            require(bytes.size >= offset + 2) { "truncated energy-expended value" }
            val value = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
            offset += 2
            value
        } else null
        val rr = mutableListOf<Int>()
        if ((flags and 0x10) != 0) {
            while (bytes.size >= offset + 2) {
                val raw = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
                rr += (raw * 1000) / 1024
                offset += 2
            }
        }
        return HeartRateMeasurement(bpm, energy, rr)
    }
}

class SensorConnectionMachine {
    var state = SensorConnectionState.DISCONNECTED
        private set
    fun scan() { require(state == SensorConnectionState.DISCONNECTED || state == SensorConnectionState.FAILED); state = SensorConnectionState.SCANNING }
    fun connect() { require(state == SensorConnectionState.SCANNING || state == SensorConnectionState.RECONNECTING); state = SensorConnectionState.CONNECTING }
    fun connected() { require(state == SensorConnectionState.CONNECTING); state = SensorConnectionState.CONNECTED }
    fun disconnected() { state = if (state == SensorConnectionState.CONNECTED) SensorConnectionState.RECONNECTING else SensorConnectionState.DISCONNECTED }
    fun failed() { state = SensorConnectionState.FAILED }
}
