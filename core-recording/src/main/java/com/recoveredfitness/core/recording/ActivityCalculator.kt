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

/**
 * Incremental implementation of the activity calculation rules. Each [add] is O(1) except when split boundaries are
 * crossed, so live metrics never need to rescan the whole sample list. [ActivityCalculator] feeds it in batch.
 *
 * Rules that involve pauses: the first accepted point after a break is never speed-checked against the last pre-break
 * point, a break stays pending until a point is accepted, no distance or elevation is accumulated across a break, the
 * elevation reference restarts after a break, and split durations exclude paused time.
 */
class ActivityAccumulator(private val policy: CalculationPolicy, private val retainAcceptedPoints: Boolean = false) {
    private val accepted = mutableListOf<GeoPoint>()
    private val completedSplits = mutableListOf<Split>()
    private var first: GeoPoint? = null
    private var last: GeoPoint? = null
    private var pendingBreak = false
    private var distance = 0.0
    private var movingMillis = 0L
    private var pauseMillis = 0L
    private var maxSpeed = 0.0
    private var gain = 0.0
    private var loss = 0.0
    private var referenceAltitude: Double? = null
    private var currentSplitMillis = 0L
    private var nextSplitBoundary = policy.splitDistanceMeters
    var acceptedCount = 0
        private set
    var rejectedCount = 0
        private set
    val acceptedPoints: List<GeoPoint> get() = accepted

    /** Returns true when the point was accepted. [breakBefore] marks the first sample after a pause. */
    fun add(point: GeoPoint, breakBefore: Boolean = false): Boolean {
        if (breakBefore) pendingBreak = true
        val prior = last
        val invalidAccuracy = point.horizontalAccuracyMeters?.let { it > policy.maximumAcceptedAccuracyMeters } ?: false
        val nonMonotonic = prior != null && point.timestampMillis <= prior.timestampMillis
        val implausible = prior != null && !pendingBreak && !nonMonotonic && run {
            val dt = (point.timestampMillis - prior.timestampMillis) / 1000.0
            val speed = GeoMath.distanceMeters(prior, point) / dt
            !speed.isFinite() || speed > policy.maximumPlausibleSpeedMetersPerSecond
        }
        if (invalidAccuracy || nonMonotonic || implausible) { rejectedCount++; return false }
        acceptedCount++
        if (retainAcceptedPoints) accepted += point
        if (prior == null) first = point else accumulate(prior, point)
        point.altitudeMeters?.let { alt -> updateElevation(alt) }
        if (pendingBreak) { referenceAltitude = point.altitudeMeters; pendingBreak = false }
        last = point
        return true
    }

    private fun accumulate(a: GeoPoint, b: GeoPoint) {
        val dtMillis = (b.timestampMillis - a.timestampMillis).coerceAtLeast(0)
        if (pendingBreak) {
            pauseMillis += dtMillis
            return
        }
        val segmentDistance = GeoMath.distanceMeters(a, b)
        val dt = dtMillis / 1000.0
        val speed = if (dt > 0) segmentDistance / dt else 0.0
        val segmentStartDistance = distance
        distance += segmentDistance
        maxSpeed = max(maxSpeed, speed)
        if (speed >= policy.movingSpeedThresholdMetersPerSecond) movingMillis += dtMillis
        var consumed = 0L
        while (nextSplitBoundary <= distance && segmentDistance > 0.0) {
            val fraction = ((nextSplitBoundary - segmentStartDistance) / segmentDistance).coerceIn(0.0, 1.0)
            val boundaryOffset = (dtMillis * fraction).toLong()
            val duration = (currentSplitMillis + boundaryOffset - consumed).coerceAtLeast(1)
            completedSplits += Split(completedSplits.size + 1, policy.splitDistanceMeters, duration, policy.splitDistanceMeters / (duration / 1000.0), true)
            currentSplitMillis = 0
            consumed = boundaryOffset
            nextSplitBoundary += policy.splitDistanceMeters
        }
        currentSplitMillis += dtMillis - consumed
    }

    private fun updateElevation(alt: Double) {
        if (pendingBreak) return
        val ref = referenceAltitude
        if (ref == null) { referenceAltitude = alt; return }
        val delta = alt - ref
        if (delta >= policy.elevationNoiseThresholdMeters) { gain += delta; referenceAltitude = alt }
        else if (delta <= -policy.elevationNoiseThresholdMeters) { loss += -delta; referenceAltitude = alt }
    }

    fun metrics(): ActivityMetrics {
        val f = first; val l = last
        if (acceptedCount < 2 || f == null || l == null) return ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0)
        val elapsed = l.timestampMillis - f.timestampMillis
        val active = (elapsed - pauseMillis).coerceAtLeast(0)
        val averageSpeed = if (elapsed > 0) distance / (elapsed / 1000.0) else 0.0
        val averageMovingSpeed = if (movingMillis > 0) distance / (movingMillis / 1000.0) else 0.0
        return ActivityMetrics(elapsed, movingMillis, distance, gain, loss, averageSpeed, averageMovingSpeed, maxSpeed, active)
    }

    fun splits(): List<Split> {
        if (acceptedCount < 2) return emptyList()
        val remaining = distance - completedSplits.size * policy.splitDistanceMeters
        if (remaining <= 0.0) return completedSplits.toList()
        val duration = currentSplitMillis.coerceAtLeast(1)
        return completedSplits + Split(completedSplits.size + 1, remaining, duration, remaining / (duration / 1000.0), false)
    }
}

class ActivityCalculator(private val policy: CalculationPolicy = CalculationPolicy()) {
    data class Result(val metrics: ActivityMetrics, val splits: List<Split>, val acceptedPoints: List<GeoPoint>, val rejectedPointCount: Int)

    /**
     * Calculates metrics from input-order samples. [breakBeforeSourceIndices] identifies positions in the original
     * input before which no distance/time may be accumulated, normally the first sample after a pause.
     */
    fun calculate(points: List<GeoPoint>, breakBeforeSourceIndices: Set<Int> = emptySet()): Result {
        val acc = ActivityAccumulator(policy, retainAcceptedPoints = true)
        points.forEachIndexed { index, point -> acc.add(point, breakBeforeSourceIndices.contains(index)) }
        return Result(acc.metrics(), acc.splits(), acc.acceptedPoints, acc.rejectedCount)
    }
}
