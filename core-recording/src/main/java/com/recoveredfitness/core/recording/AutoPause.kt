package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType

enum class AutoPauseDecision { NONE, PAUSE, RESUME }

/** Thresholds in metres per second and milliseconds. Values below [stopBelowSpeed] for [stopAfterMillis] pause; values at or above [moveAboveSpeed] for [moveAfterMillis] resume. */
data class AutoPauseConfig(
    val stopBelowSpeed: Double, val moveAboveSpeed: Double,
    val stopAfterMillis: Long = 8_000, val moveAfterMillis: Long = 2_000, val maxAccuracyMeters: Float = 25f
) {
    init { require(stopBelowSpeed in 0.0..moveAboveSpeed) { "stop speed must not exceed move speed" } }
    companion object {
        fun forActivity(type: ActivityType) = when (type.family) {
            ActivityType.RIDE -> AutoPauseConfig(stopBelowSpeed = 1.0, moveAboveSpeed = 1.8)
            ActivityType.RUN -> AutoPauseConfig(stopBelowSpeed = 0.6, moveAboveSpeed = 1.2)
            else -> AutoPauseConfig(stopBelowSpeed = 0.4, moveAboveSpeed = 0.9)
        }
    }
}

/**
 * Decides when a stationary period should become an AUTO pause and when movement should end it.
 * Validation: a sample with poor accuracy or no speed never starts or ends a pause, and a single slow or fast sample
 * does nothing, so GPS jitter at a standstill cannot create pauses or resumes. It only resumes a pause it started,
 * so a manual pause is never ended by movement. The caller owns the clock; time comes from sample timestamps.
 */
class AutoPauseDetector(private val config: AutoPauseConfig, initiallyAutoPaused: Boolean = false) {
    private var slowSince: Long? = null
    private var fastSince: Long? = null
    private var autoPaused = initiallyAutoPaused
    private var lastObservation: Long? = null

    val isAutoPaused: Boolean get() = autoPaused

    /** Call with the state the recorder is really in, so a manual pause or resume resets the detector. */
    fun onManualStateChange() { slowSince = null; fastSince = null; lastObservation = null; autoPaused = false }

    fun onSample(timestampMillis: Long, speedMetersPerSecond: Double?, accuracyMeters: Float?, recording: Boolean): AutoPauseDecision {
        val prior = lastObservation
        if (prior != null && timestampMillis <= prior) return AutoPauseDecision.NONE
        lastObservation = timestampMillis
        val reliable = speedMetersPerSecond != null && speedMetersPerSecond.isFinite() && speedMetersPerSecond >= 0 &&
            accuracyMeters != null && accuracyMeters.isFinite() && accuracyMeters in 0f..config.maxAccuracyMeters
        if (!reliable || (prior != null && timestampMillis - prior > 3_000L)) {
            slowSince = null
            fastSince = null
        }
        if (!reliable) return AutoPauseDecision.NONE
        val speed = checkNotNull(speedMetersPerSecond)
        if (recording) {
            fastSince = null
            if (speed >= config.stopBelowSpeed) { slowSince = null; return AutoPauseDecision.NONE }
            val since = slowSince ?: timestampMillis.also { slowSince = it }
            if (timestampMillis - since >= config.stopAfterMillis) { slowSince = null; autoPaused = true; return AutoPauseDecision.PAUSE }
            return AutoPauseDecision.NONE
        }
        slowSince = null
        if (!autoPaused) return AutoPauseDecision.NONE
        if (speed < config.moveAboveSpeed) { fastSince = null; return AutoPauseDecision.NONE }
        val since = fastSince ?: timestampMillis.also { fastSince = it }
        if (timestampMillis - since >= config.moveAfterMillis) { fastSince = null; autoPaused = false; return AutoPauseDecision.RESUME }
        return AutoPauseDecision.NONE
    }
}
