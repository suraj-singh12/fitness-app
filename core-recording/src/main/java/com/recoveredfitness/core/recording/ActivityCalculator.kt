package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.Split
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class CalculationPolicy(
    val maximumAcceptedAccuracyMeters: Float = 50f,
    val maximumPlausibleSpeedMetersPerSecond: Double = 35.0,
    val movingSpeedThresholdMetersPerSecond: Double = 0.5,
    val elevationNoiseThresholdMeters: Double = 2.0,
    val splitDistanceMeters: Double = 1000.0
) {
    companion object {
        fun forActivity(type: ActivityType): CalculationPolicy = when (type) {
            ActivityType.WALK, ActivityType.HIKE -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 12.0, movingSpeedThresholdMetersPerSecond = 0.35)
            ActivityType.RUN -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 15.0, movingSpeedThresholdMetersPerSecond = 0.5)
            ActivityType.RIDE -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 45.0, movingSpeedThresholdMetersPerSecond = 1.0)
            ActivityType.OTHER -> CalculationPolicy()
        }
    }
}

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.latitudeDegrees)
        val lat2 = Math.toRadians(b.latitudeDegrees)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians((b.longitudeDegrees - a.longitudeDegrees + 540.0) % 360.0 - 180.0)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(h).coerceAtMost(1.0))
    }
}

class ActivityCalculator(private val policy: CalculationPolicy = CalculationPolicy()) {
    data class Result(val metrics: ActivityMetrics, val splits: List<Split>, val acceptedPoints: List<GeoPoint>, val rejectedPointCount: Int)

    /**
     * Calculates metrics from input-order samples. [breakBeforeSourceIndices] identifies positions in the original
     * input before which no distance/time may be accumulated, normally the first sample after a pause.
     */
    fun calculate(points: List<GeoPoint>, breakBeforeSourceIndices: Set<Int> = emptySet()): Result {
        if (points.size < 2) return emptyResult(points, 0)
        data class Indexed(val sourceIndex: Int, val point: GeoPoint)
        val acceptedIndexed = mutableListOf<Indexed>()
        var rejected = 0
        var last: GeoPoint? = null
        points.forEachIndexed { index, point ->
            val accuracy = point.horizontalAccuracyMeters
            val prior = last
            val invalidAccuracy = accuracy != null && (accuracy > policy.maximumAcceptedAccuracyMeters)
            val nonMonotonic = prior != null && point.timestampMillis <= prior.timestampMillis
            val implausible = prior != null && !nonMonotonic && run {
                val dt = (point.timestampMillis - prior.timestampMillis) / 1000.0
                val speed = GeoMath.distanceMeters(prior, point) / dt
                !speed.isFinite() || speed > policy.maximumPlausibleSpeedMetersPerSecond
            }
            if (invalidAccuracy || nonMonotonic || implausible) rejected++ else {
                acceptedIndexed += Indexed(index, point)
                last = point
            }
        }
        val accepted = acceptedIndexed.map { it.point }
        if (accepted.size < 2) return emptyResult(accepted, rejected)

        var distance = 0.0
        var movingMillis = 0L
        var pauseMillis = 0L
        var maxSpeed = 0.0
        val splitParts = mutableListOf<Pair<Double, Long>>()
        var splitStartTime = accepted.first().timestampMillis
        var nextSplitBoundary = policy.splitDistanceMeters

        for (i in 1 until acceptedIndexed.size) {
            val sourceIndex = acceptedIndexed[i].sourceIndex
            val a = acceptedIndexed[i - 1].point
            val b = acceptedIndexed[i].point
            val dtMillis = (b.timestampMillis - a.timestampMillis).coerceAtLeast(0)
            if (breakBeforeSourceIndices.contains(sourceIndex)) {
                pauseMillis += dtMillis
                splitStartTime = b.timestampMillis
                continue
            }
            val segmentDistance = GeoMath.distanceMeters(a, b)
            val dt = dtMillis / 1000.0
            val speed = if (dt > 0) segmentDistance / dt else 0.0
            val segmentStartDistance = distance
            distance += segmentDistance
            maxSpeed = max(maxSpeed, speed)
            if (speed >= policy.movingSpeedThresholdMetersPerSecond) movingMillis += dtMillis

            while (nextSplitBoundary <= distance && segmentDistance > 0.0) {
                val fractionToBoundary = ((nextSplitBoundary - segmentStartDistance) / segmentDistance).coerceIn(0.0, 1.0)
                val boundaryOffset = (dtMillis * fractionToBoundary).toLong()
                val boundaryTime = a.timestampMillis + boundaryOffset
                splitParts += policy.splitDistanceMeters to (boundaryTime - splitStartTime)
                splitStartTime = boundaryTime
                nextSplitBoundary += policy.splitDistanceMeters
            }
        }
        val remainingSplitDistance = distance - ((nextSplitBoundary - policy.splitDistanceMeters).takeIf { splitParts.isNotEmpty() } ?: 0.0)
        if (remainingSplitDistance > 0.0) {
            splitParts += -remainingSplitDistance to (accepted.last().timestampMillis - splitStartTime)
        }

        val elapsed = accepted.last().timestampMillis - accepted.first().timestampMillis
        val active = (elapsed - pauseMillis).coerceAtLeast(0)
        var gain = 0.0
        var loss = 0.0
        var referenceAltitude: Double? = null
        for (p in accepted) {
            val alt = p.altitudeMeters ?: continue
            val ref = referenceAltitude
            if (ref == null) referenceAltitude = alt
            else {
                val delta = alt - ref
                if (delta >= policy.elevationNoiseThresholdMeters) { gain += delta; referenceAltitude = alt }
                else if (delta <= -policy.elevationNoiseThresholdMeters) { loss += -delta; referenceAltitude = alt }
            }
        }
        val averageSpeed = if (elapsed > 0) distance / (elapsed / 1000.0) else 0.0
        val averageMovingSpeed = if (movingMillis > 0) distance / (movingMillis / 1000.0) else 0.0
        val splits = splitParts.mapIndexed { index, pair ->
            val complete = pair.first >= 0
            val splitDistance = if (complete) pair.first else -pair.first
            val duration = pair.second.coerceAtLeast(1)
            Split(index + 1, splitDistance, duration, splitDistance / (duration / 1000.0), complete)
        }
        return Result(ActivityMetrics(elapsed, movingMillis, distance, gain, loss, averageSpeed, averageMovingSpeed, maxSpeed, active), splits, accepted, rejected)
    }

    private fun emptyResult(points: List<GeoPoint>, rejected: Int) = Result(
        ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), emptyList(), points, rejected
    )
}
