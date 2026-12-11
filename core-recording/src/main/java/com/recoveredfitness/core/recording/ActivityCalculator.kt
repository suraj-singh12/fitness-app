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
    val splitDistanceMeters: Double = 1000.0,
    val adaptive: Boolean = true
) {
    companion object {
        fun forActivity(type: ActivityType): CalculationPolicy = when (type.family) {
            ActivityType.WALK, ActivityType.HIKE -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 12.0, movingSpeedThresholdMetersPerSecond = 0.35)
            ActivityType.RUN -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 15.0, movingSpeedThresholdMetersPerSecond = 0.5)
            ActivityType.RIDE -> CalculationPolicy(maximumPlausibleSpeedMetersPerSecond = 45.0, movingSpeedThresholdMetersPerSecond = 1.0)
            else -> CalculationPolicy()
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
    private var trackBreaks = kotlinx.collections.immutable.persistentSetOf<Int>()
    val routeBreaks: Set<Int> get() = trackBreaks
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

    private val trajectory = Trajectory(policy)
    private var lastIntervalMillis: Long? = null
    private var filteredAltitude: Double? = null
    /** Unsmooth interval values for saved analysis. A segment start has no velocity. */
    var intervalSpeedMetersPerSecond: Double? = null
        private set
    var intervalDistanceMeters = 0.0
        private set
    val analysisAltitudeMeters: Double? get() = filteredAltitude
    val liveSpeedMetersPerSecond: Double? get() = if (policy.adaptive) trajectory.liveSpeed else intervalSpeedMetersPerSecond

    var startsNewTrackSegment = false
        private set

    private fun outage(point: GeoPoint): Boolean {
        val prior = last ?: return false
        val cadence = lastIntervalMillis ?: return false
        val gap = point.timestampMillis - prior.timestampMillis
        return policy.adaptive && gap > maxOf(if (point.horizontalAccuracyMeters != null) 10_000L else 60_000L, cadence * 5)
    }

    fun accepts(point: GeoPoint, breakBefore: Boolean = false): Boolean =
        accepts(point, breakBefore, last?.let { GeoMath.distanceMeters(it, point) } ?: 0.0)

    private fun accepts(point: GeoPoint, breakBefore: Boolean, chord: Double): Boolean {
        if ((point.horizontalAccuracyMeters ?: 0f) > policy.maximumAcceptedAccuracyMeters) return false
        val prior = last ?: return true
        val dt = (point.timestampMillis - prior.timestampMillis) / 1000.0
        return dt > 0 && (breakBefore || pendingBreak || outage(point) ||
            chord <= policy.maximumPlausibleSpeedMetersPerSecond * dt)
    }

    fun add(point: GeoPoint, breakBefore: Boolean = false): Boolean {
        if (breakBefore) pendingBreak = true
        val prior = last
        val chord = prior?.let { GeoMath.distanceMeters(it, point) } ?: 0.0
        if (!accepts(point, pendingBreak, chord)) { rejectedCount++; return false }
        val gap = outage(point)
        acceptedCount++
        if (retainAcceptedPoints) accepted += point
        startsNewTrackSegment = prior == null || pendingBreak || gap
        if (prior == null || startsNewTrackSegment) {
            if (prior != null) trackBreaks = trackBreaks.add(acceptedCount - 1)
            trajectory.restart(point)
            intervalSpeedMetersPerSecond = null
            intervalDistanceMeters = 0.0
            referenceAltitude = point.altitudeMeters
            filteredAltitude = point.altitudeMeters
            lastIntervalMillis = null
            if (prior == null) first = point
            else if (pendingBreak) pauseMillis += point.timestampMillis - prior.timestampMillis
            else currentSplitMillis += point.timestampMillis - prior.timestampMillis
        } else {
            val interval = point.timestampMillis - prior.timestampMillis
            accumulate(prior, point, chord)
            point.altitudeMeters?.let { altitude ->
                val verticalRate = prior.altitudeMeters?.let { kotlin.math.abs(altitude - it) * 1000 / interval }
                val weight = if (policy.adaptive && interval < 8_000L && verticalRate != null && verticalRate > 1.0) 1.0 - kotlin.math.exp(-interval / 2500.0) else 1.0
                filteredAltitude = filteredAltitude?.let { it + weight * (altitude - it) } ?: altitude
                updateElevation(checkNotNull(filteredAltitude))
            } ?: run { if (policy.adaptive) { referenceAltitude = null; filteredAltitude = null } }
            lastIntervalMillis = interval
        }
        pendingBreak = false
        last = point
        return true
    }

    private fun accumulate(a: GeoPoint, b: GeoPoint, chord: Double) {
        val dtMillis = (b.timestampMillis - a.timestampMillis).coerceAtLeast(0)
        val step = if (policy.adaptive) trajectory.step(a, b, chord) else null
        val segmentDistance = step?.distance ?: chord
        val span = step?.spanMillis ?: dtMillis
        val speed = step?.speed ?: (segmentDistance / (dtMillis / 1000.0))
        intervalSpeedMetersPerSecond = speed
        intervalDistanceMeters = segmentDistance
        val segmentStartDistance = distance
        distance += segmentDistance
        maxSpeed = max(maxSpeed, speed)
        if (speed >= policy.movingSpeedThresholdMetersPerSecond) movingMillis += span
        var consumed = (span - dtMillis).coerceAtLeast(0)
        while (nextSplitBoundary <= distance && segmentDistance > 0.0) {
            val fraction = ((nextSplitBoundary - segmentStartDistance) / segmentDistance).coerceIn(0.0, 1.0)
            val boundaryOffset = (span * fraction).toLong()
            val duration = (currentSplitMillis + boundaryOffset - consumed).coerceAtLeast(1)
            completedSplits += Split(completedSplits.size + 1, policy.splitDistanceMeters, duration, policy.splitDistanceMeters / (duration / 1000.0), true)
            currentSplitMillis = 0
            consumed = boundaryOffset
            nextSplitBoundary += policy.splitDistanceMeters
        }
        currentSplitMillis += span - consumed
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
