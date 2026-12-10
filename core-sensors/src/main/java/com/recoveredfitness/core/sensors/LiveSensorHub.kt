package com.recoveredfitness.core.sensors

/** One live reading. Null fields mean the sensor has not supplied that quantity (or it went stale). */
data class LiveSensorReading(
    val timestampMillis: Long,
    val cadence: Double? = null,
    val powerWatts: Int? = null,
    val speedMetersPerSecond: Double? = null,
    val source: String
)

/**
 * Turns raw characteristic payloads (CSC, cycling power, RSC) into session-ready readings.
 * It is pure: the caller supplies the clock and decides which readings to persist. Malformed payloads return null
 * and are never stored. Crank cadence from a power meter is used only while no CSC cadence is arriving.
 */
class LiveSensorHub(wheelCircumferenceMeters: Double = 2.105, private val staleAfterMillis: Long = 5_000) {
    private val csc = CscTracker(wheelCircumferenceMeters)
    private val powerCrank = CscTracker(wheelCircumferenceMeters)
    private var lastCscCadenceAt: Long? = null
    private var lastPower: Int? = null
    private var lastPowerAt = 0L

    fun onCsc(nowMillis: Long, payload: ByteArray): LiveSensorReading? {
        val m = runCatching { CscMeasurementParser.parse(payload) }.getOrNull() ?: return null
        val rates = csc.update(nowMillis, m)
        if (rates.cadenceRpm != null) lastCscCadenceAt = nowMillis
        return LiveSensorReading(nowMillis, cadence = rates.cadenceRpm, speedMetersPerSecond = rates.speedMetersPerSecond, source = "csc")
    }

    fun onPower(nowMillis: Long, payload: ByteArray): LiveSensorReading? {
        val m = runCatching { CyclingPowerMeasurementParser.parse(payload) }.getOrNull() ?: return null
        if (m.instantaneousPowerWatts < 0) return null
        lastPower = m.instantaneousPowerWatts; lastPowerAt = nowMillis
        val crank = powerCrank.update(nowMillis, null, null, m.cumulativeCrankRevolutions, m.lastCrankEventTime1024).cadenceRpm
        val cadence = if (lastCscCadenceAt?.let { nowMillis - it <= staleAfterMillis } == true) null else crank
        return LiveSensorReading(nowMillis, cadence = cadence, powerWatts = m.instantaneousPowerWatts, source = "power")
    }

    fun onRunning(nowMillis: Long, payload: ByteArray): LiveSensorReading? {
        val m = runCatching { RunningSpeedCadenceParser.parse(payload) }.getOrNull() ?: return null
        return LiveSensorReading(nowMillis, cadence = m.cadenceStepsPerMinute.toDouble(), speedMetersPerSecond = m.speedMetersPerSecond, source = "rsc")
    }

    /** Latest power, hidden once it is older than the stale window so a dropped meter never shows an old value. */
    fun currentPower(nowMillis: Long): Int? = lastPower?.takeIf { nowMillis - lastPowerAt <= staleAfterMillis }
}
