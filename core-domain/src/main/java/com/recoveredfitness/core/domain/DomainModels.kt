package com.recoveredfitness.core.domain

import java.util.UUID

data class GeoPoint(
    val timestampMillis: Long,
    val latitudeDegrees: Double,
    val longitudeDegrees: Double,
    val altitudeMeters: Double? = null,
    val horizontalAccuracyMeters: Float? = null,
    val sensorSpeedMetersPerSecond: Float? = null
) {
    init {
        require(latitudeDegrees in -90.0..90.0) { "latitude outside valid range" }
        require(longitudeDegrees in -180.0..180.0) { "longitude outside valid range" }
        require(timestampMillis >= 0) { "timestamp must be epoch milliseconds" }
        require(latitudeDegrees.isFinite() && longitudeDegrees.isFinite()) { "coordinates must be finite" }
        require(altitudeMeters?.isFinite() != false) { "altitude must be finite" }
        require(horizontalAccuracyMeters?.isFinite() != false && (horizontalAccuracyMeters ?: 0f) >= 0f) { "accuracy must be finite and non-negative" }
        require(sensorSpeedMetersPerSecond?.isFinite() != false && (sensorSpeedMetersPerSecond ?: 0f) >= 0f) { "speed must be finite and non-negative" }
    }
}

enum class ActivityType { RUN, RIDE, WALK, HIKE, OTHER }

enum class LocationQuality { GOOD, DEGRADED, REJECTED }

data class ActivityMetrics(
    val elapsedMillis: Long,
    val movingMillis: Long,
    val distanceMeters: Double,
    val elevationGainMeters: Double,
    val elevationLossMeters: Double,
    val averageSpeedMetersPerSecond: Double,
    val averageMovingSpeedMetersPerSecond: Double,
    val maxSpeedMetersPerSecond: Double,
    val activeMillis: Long = elapsedMillis
) {
    val averagePaceSecondsPerKilometer: Double?
        get() = if (averageMovingSpeedMetersPerSecond > 0) 1000.0 / averageMovingSpeedMetersPerSecond else null
}

data class Split(val index: Int, val distanceMeters: Double, val durationMillis: Long, val averageSpeedMetersPerSecond: Double, val complete: Boolean = true)

data class ActivitySummary(
    val id: String = UUID.randomUUID().toString(),
    val type: ActivityType,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val metrics: ActivityMetrics,
    val splits: List<Split>,
    val name: String? = null,
    val notes: String? = null,
    val editedAtMillis: Long? = null
)

data class RecordedActivity(
    val summary: ActivitySummary,
    val points: List<GeoPoint>,
    val timing: ActivityTiming = ActivityTiming(),
    val provenance: CalculationProvenance? = null
)


data class SavedRoute(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAtMillis: Long,
    val points: List<GeoPoint>
)

/** Why a recording was not advancing. MANUAL is a user pause, AUTO a stationary pause, SYSTEM an OS or process interruption. */
enum class PauseType { MANUAL, AUTO, SYSTEM }

/** PROCESS_RESTART: same boot, monotonic clock still valid. REBOOT: monotonic clock reset or unknown, wall clock used for the gap. */
enum class DiscontinuityKind { PROCESS_RESTART, REBOOT }

/**
 * A period in which the recording was advancing. Durations of closed segments are measured on the monotonic clock
 * within one boot; [activeMillis] is fixed when the segment closes so it never depends on a later clock.
 */
data class RecordingSegment(
    val index: Int,
    val startedAtMillis: Long,
    val startedMonotonicMillis: Long,
    val endedAtMillis: Long? = null,
    val activeMillis: Long? = null
)

data class PauseInterval(
    val index: Int,
    val type: PauseType,
    val startedAtMillis: Long,
    val startedMonotonicMillis: Long,
    val endedAtMillis: Long? = null,
    val durationMillis: Long? = null
)

data class Discontinuity(val atMillis: Long, val kind: DiscontinuityKind, val gapMillis: Long, val detail: String)

data class ActivityTiming(
    val segments: List<RecordingSegment> = emptyList(),
    val pauses: List<PauseInterval> = emptyList(),
    val discontinuities: List<Discontinuity> = emptyList()
)

/** Records how derived numbers were produced so they can be recomputed or audited. Original samples are never modified. */
data class CalculationProvenance(val methodVersion: String, val parameters: Map<String, String>, val inputHash: String)
