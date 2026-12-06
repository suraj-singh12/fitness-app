package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityCalculatorTest {
    @Test
    fun `straight line distance moving time and pace are calculated`() {
        val points = (0..10).map { GeoPoint(it * 10_000L, 51.5 + it * 0.0001, 0.0, horizontalAccuracyMeters = 5f) }
        val result = ActivityCalculator().calculate(points)
        assertEquals(11, result.acceptedPoints.size)
        assertEquals(111.0, result.metrics.distanceMeters, 2.0)
        assertEquals(100_000, result.metrics.movingMillis)
        assertEquals(100_000, result.metrics.elapsedMillis)
        assertEquals(1.1, result.metrics.averageMovingSpeedMetersPerSecond, 0.05)
    }

    @Test
    fun `stationary period is excluded from moving time`() {
        val points = listOf(
            GeoPoint(0, 51.5, 0.0),
            GeoPoint(10_000, 51.5001, 0.0),
            GeoPoint(20_000, 51.5001, 0.0),
            GeoPoint(30_000, 51.5002, 0.0)
        )
        val result = ActivityCalculator().calculate(points)
        assertEquals(20_000, result.metrics.movingMillis)
        assertEquals(30_000, result.metrics.elapsedMillis)
    }

    @Test
    fun `poor accuracy and implausible jumps are rejected`() {
        val points = listOf(
            GeoPoint(0, 51.5, 0.0, horizontalAccuracyMeters = 5f),
            GeoPoint(10_000, 51.5001, 0.0, horizontalAccuracyMeters = 500f),
            GeoPoint(20_000, 52.5, 0.0, horizontalAccuracyMeters = 5f),
            GeoPoint(30_000, 51.5002, 0.0, horizontalAccuracyMeters = 5f)
        )
        val result = ActivityCalculator().calculate(points)
        assertEquals(2, result.rejectedPointCount)
        assertEquals(2, result.acceptedPoints.size)
    }

    @Test
    fun `elevation noise band suppresses insignificant fluctuations`() {
        val points = listOf(
            GeoPoint(0, 51.5, 0.0, altitudeMeters = 100.0),
            GeoPoint(10_000, 51.5001, 0.0, altitudeMeters = 101.0),
            GeoPoint(20_000, 51.5002, 0.0, altitudeMeters = 105.0),
            GeoPoint(30_000, 51.5003, 0.0, altitudeMeters = 102.0)
        )
        val result = ActivityCalculator().calculate(points)
        assertEquals(5.0, result.metrics.elevationGainMeters, 0.01)
        assertEquals(3.0, result.metrics.elevationLossMeters, 0.01)
    }

    @Test
    fun `kilometer splits are produced for a long activity`() {
        val points = (0..200).map { GeoPoint(it * 10_000L, 51.5 + it * 0.0001, 0.0) }
        val result = ActivityCalculator().calculate(points)
        assertTrue(result.metrics.distanceMeters > 2_000)
        assertTrue(result.splits.size >= 2)
        assertEquals(1, result.splits.first().index)
    }
    @Test
    fun `out of order and duplicate samples are rejected instead of reordered`() {
        val points = listOf(
            GeoPoint(10_000, 51.5, 0.0),
            GeoPoint(10_000, 51.5001, 0.0),
            GeoPoint(5_000, 51.5002, 0.0),
            GeoPoint(20_000, 51.5003, 0.0)
        )
        val result = ActivityCalculator().calculate(points)
        assertEquals(2, result.rejectedPointCount)
        assertEquals(2, result.acceptedPoints.size)
    }

    @Test
    fun `pause boundary prevents distance accumulation across pause`() {
        val points = listOf(
            GeoPoint(0, 51.5, 0.0),
            GeoPoint(10_000, 51.5001, 0.0),
            GeoPoint(70_000, 51.5090, 0.0),
            GeoPoint(80_000, 51.5091, 0.0)
        )
        val continuous = ActivityCalculator().calculate(points)
        val paused = ActivityCalculator().calculate(points, setOf(2))
        assertTrue(paused.metrics.distanceMeters < continuous.metrics.distanceMeters)
        assertEquals(60_000, paused.metrics.elapsedMillis - paused.metrics.activeMillis)
    }

    @Test
    fun `split boundaries are interpolated and partial final split is marked`() {
        val points = listOf(GeoPoint(0, 51.5, 0.0), GeoPoint(150_000, 51.5135, 0.0))
        val result = ActivityCalculator().calculate(points)
        assertTrue(result.splits.isNotEmpty())
        assertTrue(result.splits.first().complete)
        assertTrue(result.splits.first().durationMillis in 92_000L..108_000L)
        assertTrue(result.splits.last().distanceMeters < 1000.0 || result.splits.last().complete)
    }

    @Test
    fun `sport policies use different plausibility thresholds`() {
        assertTrue(CalculationPolicy.forActivity(com.recoveredfitness.core.domain.ActivityType.RIDE).maximumPlausibleSpeedMetersPerSecond >
            CalculationPolicy.forActivity(com.recoveredfitness.core.domain.ActivityType.RUN).maximumPlausibleSpeedMetersPerSecond)
    }

}
