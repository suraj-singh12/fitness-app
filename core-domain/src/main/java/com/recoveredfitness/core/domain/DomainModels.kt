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
    val points: List<GeoPoint>
)


data class SavedRoute(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAtMillis: Long,
    val points: List<GeoPoint>
)
