package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.LocationQuality

data class LocationAssessment(val quality: LocationQuality, val reason: String? = null)

object LocationQualityGate {
    private const val MAX_FIX_AGE_MILLIS = 10_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 2_000L
    private const val MAX_ACCEPTED_ACCURACY_METERS = 50f
    private const val DEGRADED_ACCURACY_METERS = 20f

    fun assess(timestampMillis: Long, nowMillis: Long, horizontalAccuracyMeters: Float?): LocationAssessment {
        if (timestampMillis > nowMillis + MAX_FUTURE_SKEW_MILLIS) return LocationAssessment(LocationQuality.REJECTED, "fix timestamp is implausibly in the future")
        if (nowMillis - timestampMillis > MAX_FIX_AGE_MILLIS) return LocationAssessment(LocationQuality.REJECTED, "stale location fix")
        val accuracy = horizontalAccuracyMeters ?: return LocationAssessment(LocationQuality.DEGRADED, "accuracy unavailable")
        return when {
            accuracy > MAX_ACCEPTED_ACCURACY_METERS -> LocationAssessment(LocationQuality.REJECTED, "horizontal accuracy worse than $MAX_ACCEPTED_ACCURACY_METERS m")
            accuracy > DEGRADED_ACCURACY_METERS -> LocationAssessment(LocationQuality.DEGRADED, "horizontal accuracy degraded")
            else -> LocationAssessment(LocationQuality.GOOD)
        }
    }
}
