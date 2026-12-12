package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs

/** Analytic distances in the local tangent plane at the equator, one fix per second. */
class MeasurementReplayTest {
    private fun fix(t: Int, east: Double, north: Double, speed: Float?, altitude: Double = 50.0) =
        GeoPoint(t * 1000L, Math.toDegrees(north / 6371000.0), Math.toDegrees(east / 6371000.0),
            altitude, 5f, speed)

    @Test fun replay() {
        fun trace(name: String, type: ActivityType, distance: Double, points: List<GeoPoint>, breaks: Set<Int> = emptySet()) {
            val acc = ActivityAccumulator(CalculationPolicy.forActivity(type))
            points.forEachIndexed { i, p -> acc.add(p, i in breaks) }
            val m = acc.metrics()
            val stationary = name.startsWith("stationary")
            assertEquals(name, distance, m.distanceMeters, if (stationary) 2.0 else distance * 0.03)
            if (stationary) {
                assertTrue(m.movingMillis <= 2_000)
                assertTrue(m.elevationGainMeters <= 3.0)
            }
            if (name == "corner-climb") assertEquals(40.0, m.elevationGainMeters, 5.0)
            println(String.format(Locale.ROOT, "%s,%.2f,%.2f,%.1f,%.2f,%.2f,%d", name, distance,
                m.distanceMeters, m.movingMillis / 1000.0, m.elevationGainMeters, m.maxSpeedMetersPerSecond, acc.rejectedCount))
        }
        val t = 0..120
        for (reported in listOf(true, false)) {
            trace("stationary-provider-$reported", ActivityType.WALK, 0.0, t.map {
                fix(it, 2 * sin(it * PI / 3), 2 * cos(it * PI / 3), if (reported) 0f else null, 50.0 + 2.2 * sin(it * PI / 2))
            })
        }
        for ((sport, speed) in listOf(ActivityType.WALK to 0.5, ActivityType.WALK to 1.4, ActivityType.RUN to 3.0, ActivityType.RIDE to 8.0)) {
            trace("$sport-$speed", sport, speed * 120, t.map { fix(it, speed * it, 0.0, null) })
        }
        trace("corner-climb", ActivityType.RUN, 360.0, t.map { fix(it, 3.0 * minOf(it,60),
            3.0 * maxOf(0,it-60), 3f, 50.0 + it / 3.0) })
        val interrupted = t.filter { it !in 21..99 }.map { fix(it, 2.0 * it, 0.0, 2f) }
        trace("signal-gap", ActivityType.RUN, 80.0, interrupted)
        trace("manual-pause", ActivityType.RUN, 80.0, interrupted, setOf(21))
        trace("isolated-jump", ActivityType.RUN, 360.0, t.map { fix(it, 3.0 * it, if (it == 90) 300.0 else 0.0, 3f) })
    }
    @Test fun gradualBiasAndRestartDoNotCreditStoppedTime() {
        for (provider in listOf(null, 0f)) {
            val parked = ActivityAccumulator(CalculationPolicy.forActivity(ActivityType.WALK))
            for (t in 0..300) parked.add(fix(t, 0.05 * t, 1.2 * sin(0.2 * t), provider))
            assertEquals(0.0, parked.metrics().distanceMeters, 0.01)
            assertEquals(0L, parked.metrics().movingMillis)
        }
        val walk = ActivityAccumulator(CalculationPolicy.forActivity(ActivityType.WALK))
        for (t in 0..240) walk.add(fix(t, 0.5 * maxOf(0, t - 120), 0.0, null))
        assertEquals(60.0, walk.metrics().distanceMeters, 0.01)
        assertEquals(120_000L, walk.metrics().movingMillis)

        val run = ActivityAccumulator(CalculationPolicy.forActivity(ActivityType.RUN))
        for (t in 0..300) {
            val speed = when {
                t <= 100 -> 1.2f
                t <= 200 -> 0f
                else -> 3f
            }
            run.add(fix(t, 1.2 * minOf(t, 100) + 3 * maxOf(0, t - 200), 0.0, speed))
        }
        assertEquals(420.0, run.metrics().distanceMeters, 0.01)
        assertEquals(200_000L, run.metrics().movingMillis)
    }

    @Test fun liveSpeedResponseAndRecovery() {
        val acc = ActivityAccumulator(CalculationPolicy.forActivity(ActivityType.RUN))
        var east = 0.0
        var response: Int? = null
        var peakError = 0.0
        var peakPaceError = 0.0
        val baselineErrors = mutableListOf<Double>()
        val errors = mutableListOf<Double>()
        for (t in 0..100) {
            val v = when (t) { in 0..25 -> 2.0; in 26..55 -> 4.0; in 56..70 -> 0.0; else -> 2.0 }
            if (t > 0) east += v
            val jitter = if (t % 2 == 0) 0.2 else -0.2
            val provider = if (t in 79..89) null else (v + jitter).coerceAtLeast(0.0).toFloat()
            acc.add(fix(t, east, 0.0, provider))
            val speed = acc.liveSpeedMetersPerSecond ?: continue
            if (t >= 26 && response == null && abs(speed - 4) <= 0.5) response = t - 26
            if (t in 32..55) {
                peakError = maxOf(peakError, abs(speed-v))
                peakPaceError = maxOf(peakPaceError, abs(1000 / speed - 1000 / v))
                baselineErrors += abs(east / t - v)
                errors += speed - v
            }
            if (t in 64..70) assertTrue("stop at $t", speed < 0.3)
            if (t in 78..98) assertEquals(2.0, speed, 0.5)
        }
        assertTrue(response != null && response <= 5)
        assertTrue(peakError <= 0.5)
        println("Speed step: response=${response}s, max settled error=${peakError}m/s, max pace error=${peakPaceError}s/km")
        println("Baseline average-speed MAE=${baselineErrors.average()}, rolling MAE=${errors.map(::abs).average()}, rolling range=${errors.max()-errors.min()}")
    }

    @Test fun irregularSwitchbacksAndMalformedFixes() {
        val acc = ActivityAccumulator(CalculationPolicy.forActivity(ActivityType.RUN))
        var t = 0
        var east = 0.0
        var expected = 0.0
        acc.add(fix(t, east, 0.0, 3f))
        repeat(80) { i ->
            val seconds = 1 + i % 3
            t += seconds
            east += (if ((i / 10) % 2 == 0) 3 else -3) * seconds
            expected += 3 * seconds
            val point = fix(t, east, 0.0, 3f)
            assertTrue(acc.add(point))
            assertTrue(!acc.add(point))
            assertTrue(!acc.add(point.copy(timestampMillis = point.timestampMillis - 100)))
            assertTrue(!acc.add(point.copy(timestampMillis = point.timestampMillis + 200, horizontalAccuracyMeters = 90f)))
        }
        assertEquals(expected, acc.metrics().distanceMeters, expected * 0.03)
        assertEquals(240, acc.rejectedCount)
    }

}
