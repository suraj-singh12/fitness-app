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

/**
 * The sport taxonomy. The first five are the original base sports and keep their stored names. Every other entry belongs to a [family]
 * that decides calculation, auto-pause and exchange-format behavior, so adding a sport is one line here plus its label. [indoor] sports
 * have no GPS track and are created by manual entry or import, never by the GPS recorder.
 */
enum class ActivityType(val label: String, val indoor: Boolean = false) {
    RUN("Run"), RIDE("Ride"), WALK("Walk"), HIKE("Hike"), OTHER("Other"),
    TRAIL_RUN("Trail run"), INDOOR_RUN("Treadmill run", true),
    GRAVEL_RIDE("Gravel ride"), MOUNTAIN_BIKE("Mountain bike"), E_BIKE("E-bike ride"), INDOOR_RIDE("Indoor ride", true),
    WORKOUT("Workout", true);

    /** The base sport this one behaves like. */
    val family: ActivityType get() = when (this) {
        TRAIL_RUN, INDOOR_RUN -> RUN
        GRAVEL_RIDE, MOUNTAIN_BIKE, E_BIKE, INDOOR_RIDE -> RIDE
        WORKOUT -> OTHER
        else -> this
    }

    /** True for sports the GPS recorder can start. */
    val recordable: Boolean get() = !indoor

    companion object {
        /** Unknown names (written by a newer app or server) read as [OTHER] instead of failing the whole list. */
        fun parse(name: String?): ActivityType = entries.firstOrNull { it.name == name } ?: OTHER
        val recordableEntries: List<ActivityType> get() = entries.filter { it.recordable }
        fun indoorNames(): List<String> = entries.filter { it.indoor }.map { it.name }
    }
}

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
    val editedAtMillis: Long? = null,
    /** Session RPE on the 1 to 10 scale, entered by the athlete after the activity. Null means not rated. */
    val sessionRpe: Int? = null,
    /** True when the athlete typed the activity in instead of recording or importing it. Such an activity has no track. */
    val manual: Boolean = false
) {
    init { require(sessionRpe == null || sessionRpe in 1..10) { "session RPE must be 1 to 10" } }
}

/** One lap marked by the athlete during a recording. Measured on active time, so paused time never counts. */
data class ActivityLap(val index: Int, val activeMillis: Long, val distanceMeters: Double) {
    val averageSpeedMetersPerSecond: Double get() = if (activeMillis > 0) distanceMeters / (activeMillis / 1000.0) else 0.0
}

data class RecordedActivity(
    val summary: ActivitySummary,
    val points: List<GeoPoint>,
    val timing: ActivityTiming = ActivityTiming(),
    val provenance: CalculationProvenance? = null,
    val laps: List<ActivityLap> = emptyList()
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
