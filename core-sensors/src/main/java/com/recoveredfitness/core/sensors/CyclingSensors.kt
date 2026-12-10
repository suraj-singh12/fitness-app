package com.recoveredfitness.core.sensors

/** Little-endian readers over the public Bluetooth SIG GATT characteristic layouts. */
internal class LeReader(private val bytes: ByteArray, private val what: String) {
    var offset = 0
        private set
    private fun need(n: Int) = require(bytes.size >= offset + n) { "truncated $what" }
    fun u8(): Int { need(1); return bytes[offset++].toInt() and 0xff }
    fun u16(): Int { need(2); val v = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8); offset += 2; return v }
    fun s16(): Int = u16().toShort().toInt()
    fun u32(): Long { need(4); val v = u16().toLong() or (u16().toLong() shl 16); return v }
}

/** Cycling Speed and Cadence Measurement (0x2A5B). Cumulative counters roll over; use [CscTracker] to turn them into rates. */
data class CscMeasurement(
    val cumulativeWheelRevolutions: Long?, val lastWheelEventTime1024: Int?,
    val cumulativeCrankRevolutions: Int?, val lastCrankEventTime1024: Int?
)

object CscMeasurementParser {
    fun parse(bytes: ByteArray): CscMeasurement {
        require(bytes.isNotEmpty()) { "empty CSC measurement" }
        val r = LeReader(bytes, "CSC measurement")
        val flags = r.u8()
        var wheel: Long? = null; var wheelTime: Int? = null; var crank: Int? = null; var crankTime: Int? = null
        if (flags and 0x01 != 0) { wheel = r.u32(); wheelTime = r.u16() }
        if (flags and 0x02 != 0) { crank = r.u16(); crankTime = r.u16() }
        require(wheel != null || crank != null) { "CSC measurement carries neither wheel nor crank data" }
        return CscMeasurement(wheel, wheelTime, crank, crankTime)
    }
}

/** Instantaneous power in watts, optional pedal balance (percent, reference undefined by the sensor) and crank data (0x2A63). */
data class CyclingPowerMeasurement(
    val instantaneousPowerWatts: Int, val pedalPowerBalancePercent: Int?,
    val cumulativeCrankRevolutions: Int?, val lastCrankEventTime1024: Int?
)

object CyclingPowerMeasurementParser {
    fun parse(bytes: ByteArray): CyclingPowerMeasurement {
        require(bytes.size >= 4) { "truncated cycling power measurement" }
        val r = LeReader(bytes, "cycling power measurement")
        val flags = r.u16()
        val power = r.s16()
        val balance = if (flags and 0x0001 != 0) r.u8() / 2 else null
        if (flags and 0x0004 != 0) r.u16() // accumulated torque, not used
        if (flags and 0x0010 != 0) { r.u32(); r.u16() } // wheel revolution data, not used (speed comes from CSC)
        var crank: Int? = null; var crankTime: Int? = null
        if (flags and 0x0020 != 0) { crank = r.u16(); crankTime = r.u16() }
        return CyclingPowerMeasurement(power, balance, crank, crankTime)
    }
}

/** Running Speed and Cadence Measurement (0x2A53). */
data class RunningSpeedCadenceMeasurement(val speedMetersPerSecond: Double, val cadenceStepsPerMinute: Int, val strideLengthMeters: Double?, val totalDistanceMeters: Double?, val running: Boolean)

object RunningSpeedCadenceParser {
    fun parse(bytes: ByteArray): RunningSpeedCadenceMeasurement {
        require(bytes.size >= 4) { "truncated RSC measurement" }
        val r = LeReader(bytes, "RSC measurement")
        val flags = r.u8()
        val speed = r.u16() / 256.0
        val cadence = r.u8()
        val stride = if (flags and 0x01 != 0) r.u16() / 100.0 else null
        val distance = if (flags and 0x02 != 0) r.u32() / 10.0 else null
        return RunningSpeedCadenceMeasurement(speed, cadence, stride, distance, flags and 0x04 != 0)
    }
}

data class CscRates(val speedMetersPerSecond: Double?, val cadenceRpm: Double?)

/**
 * Converts consecutive CSC (or power-meter crank) counters into rates, handling uint16 / uint32 rollover.
 * A repeated event time means the sensor sent no new event: the previous rate is kept until [staleAfterMillis] has passed, then it becomes zero.
 */
class CscTracker(private val wheelCircumferenceMeters: Double = 2.105, private val staleAfterMillis: Long = 3_000) {
    private var lastWheelRevs: Long? = null; private var lastWheelTime: Int? = null
    private var lastCrankRevs: Int? = null; private var lastCrankTime: Int? = null
    private var speed: Double? = null; private var cadence: Double? = null
    private var wheelChangedAt = 0L; private var crankChangedAt = 0L

    init { require(wheelCircumferenceMeters > 0) { "wheel circumference must be positive" } }

    fun update(nowMillis: Long, m: CscMeasurement): CscRates = update(nowMillis, m.cumulativeWheelRevolutions, m.lastWheelEventTime1024, m.cumulativeCrankRevolutions, m.lastCrankEventTime1024)

    fun update(nowMillis: Long, wheelRevs: Long?, wheelTime: Int?, crankRevs: Int?, crankTime: Int?): CscRates {
        if (wheelRevs != null && wheelTime != null) {
            val pr = lastWheelRevs; val pt = lastWheelTime
            if (pr != null && pt != null) {
                val dt = (wheelTime - pt) and 0xffff
                if (dt > 0) {
                    val dr = (wheelRevs - pr) and 0xffffffffL
                    speed = dr * wheelCircumferenceMeters / (dt / 1024.0); wheelChangedAt = nowMillis
                } else if (nowMillis - wheelChangedAt > staleAfterMillis) speed = 0.0
            } else wheelChangedAt = nowMillis
            lastWheelRevs = wheelRevs; lastWheelTime = wheelTime
        }
        if (crankRevs != null && crankTime != null) {
            val pr = lastCrankRevs; val pt = lastCrankTime
            if (pr != null && pt != null) {
                val dt = (crankTime - pt) and 0xffff
                if (dt > 0) {
                    val dr = (crankRevs - pr) and 0xffff
                    cadence = dr * 60.0 / (dt / 1024.0); crankChangedAt = nowMillis
                } else if (nowMillis - crankChangedAt > staleAfterMillis) cadence = 0.0
            } else crankChangedAt = nowMillis
            lastCrankRevs = crankRevs; lastCrankTime = crankTime
        }
        return CscRates(speed, cadence)
    }
}
