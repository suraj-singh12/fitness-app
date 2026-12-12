package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.GeoPoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/** Displacement is committed only after motion can be resolved. No coordinates are synthesized. */
internal class Trajectory(private val policy: CalculationPolicy) {
    data class Step(val distance: Double, val spanMillis: Long, val speed: Double)
    private var anchor: GeoPoint? = null
    private var movementStart: GeoPoint? = null
    private var previousNorth = 0.0
    private var previousEast = 0.0
    var liveSpeed: Double? = null
        private set

    fun restart(point: GeoPoint) {
        anchor = point
        movementStart = null
        previousNorth = 0.0
        previousEast = 0.0
        liveSpeed = null
    }

    fun step(previous: GeoPoint, point: GeoPoint, chord: Double): Step {
        val origin = anchor ?: previous
        val displacement = if (origin === previous) chord else GeoMath.distanceMeters(origin, point)
        val dtMillis = point.timestampMillis - previous.timestampMillis
        val spanMillis = point.timestampMillis - origin.timestampMillis
        val dt = dtMillis / 1000.0
        val rawSpeed = chord / dt
        val uncertainty = max(origin.horizontalAccuracyMeters ?: 0f, point.horizontalAccuracyMeters ?: 0f).toDouble()
        val threshold = uncertainty.coerceAtMost(20.0)
        // Use a local direction vector solely to test continuity once motion is resolved.
        val north = point.latitudeDegrees - previous.latitudeDegrees
        val east = ((point.longitudeDegrees - previous.longitudeDegrees + 540) % 360 - 180) *
            kotlin.math.cos(Math.toRadians(point.latitudeDegrees))
        val aligned = previousNorth * north + previousEast * east > 0
        val reported = point.sensorSpeedMetersPerSecond?.toDouble()?.takeIf {
            it <= policy.maximumPlausibleSpeedMetersPerSecond && abs(it - rawSpeed) * dt <= max(1.0, uncertainty * 2)
        }
        val moving = policy.movingSpeedThresholdMetersPerSecond
        val supported = reported?.let { it >= moving } ?: (aligned && rawSpeed >= moving)
        // While displacement is unresolved, remember the beginning of consecutive
        // moving steps. A restart must not credit the preceding dwell as moving time.
        if ((reported ?: rawSpeed) < moving) movementStart = null
        else if (movementStart == null) movementStart = previous
        val recent = movementStart
        val legOrigin = when {
            recent == null || recent === origin -> origin
            reported != null && reported >= moving -> recent
            displacement >= threshold && displacement * 1000 / spanMillis < moving -> recent
            else -> origin
        }
        val legDistance = when (legOrigin) {
            origin -> displacement
            previous -> chord
            else -> GeoMath.distanceMeters(legOrigin, point)
        }
        val legMillis = point.timestampMillis - legOrigin.timestampMillis
        val crossesRadius = legDistance >= threshold
        // A slowly wandering fix eventually crosses even a large uncertainty radius.
        // Rebase when both longer-term displacement and the latest step indicate rest.
        val drift = threshold > 0 && crossesRadius && !supported && spanMillis > dtMillis &&
            displacement * 1000 / spanMillis < moving / 2 && rawSpeed < moving
        val resolved = !drift && (crossesRadius || supported)
        val previousSpeed = previous.sensorSpeedMetersPerSecond?.toDouble()
        // At short intervals a noisy position chord can greatly exceed travel. Use
        // two consistent speed observations only within the positional uncertainty.
        val integrated = if (reported != null && previousSpeed != null && spanMillis == dtMillis &&
            previousSpeed <= policy.maximumPlausibleSpeedMetersPerSecond && reported >= moving && previousSpeed >= moving)
            dt * (previousSpeed + reported) / 2 else null
        val distance = when {
            !resolved -> 0.0
            integrated != null && abs(legDistance - integrated) in (0.5 * dt)..uncertainty -> integrated
            else -> legDistance
        }
        val speed = if (resolved) distance / (legMillis / 1000.0) else 0.0
        if (resolved || drift) {
            anchor = point
            movementStart = null
        }
        previousNorth = if (speed >= moving) north else 0.0
        previousEast = if (speed >= moving) east else 0.0
        // Never raise a sub-threshold interval to the moving threshold by shortening it.
        val movingSpan = if (distance > 0) legMillis else dtMillis
        val estimate = reported ?: when {
            resolved -> speed
            liveSpeed == null && spanMillis < 8_000 -> return Step(distance, movingSpan, speed)
            else -> 0.0
        }
        val weight = 1.0 - exp(-dt / 1.8)
        liveSpeed = liveSpeed?.let { it + weight * (estimate - it) } ?: estimate
        return Step(distance, movingSpan, speed)
    }
}

/** Transient motion evidence for auto-pause, including while the recording is automatically paused. */
class MotionEvidence(type: com.recoveredfitness.core.domain.ActivityType) {
    private val policy = CalculationPolicy.forActivity(type)
    private val trajectory = Trajectory(policy)
    private var last: GeoPoint? = null

    fun observe(point: GeoPoint): Double? {
        val previous = last
        val provider = point.sensorSpeedMetersPerSecond?.toDouble()?.takeIf { it <= policy.maximumPlausibleSpeedMetersPerSecond }
        if (previous == null || point.timestampMillis - previous.timestampMillis > 3_000) {
            last = point
            trajectory.restart(point)
            return provider
        }
        val dt = (point.timestampMillis - previous.timestampMillis) / 1000.0
        val chord = GeoMath.distanceMeters(previous, point)
        if (dt <= 0 || chord > dt * policy.maximumPlausibleSpeedMetersPerSecond) return null
        trajectory.step(previous, point, chord)
        last = point
        return trajectory.liveSpeed
    }
}
