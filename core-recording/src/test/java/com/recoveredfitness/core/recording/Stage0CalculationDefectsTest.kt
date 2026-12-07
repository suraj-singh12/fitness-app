package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Golden numerical fixtures and regression tests for Stage 0 defects D-009 to D-013. */
class Stage0CalculationDefectsTest {
    /** One degree of latitude on the 6,371,000 m sphere used by GeoMath. */
    private val metersPerDegree = 6_371_000.0 * Math.PI / 180.0
    private fun step(deg: Double) = deg * metersPerDegree

    @Test
    fun `golden fixture straight meridian run gives analytic distance and interpolated splits`() {
        val points = (0..30).map { GeoPoint(it * 30_000L, 51.5 + it * 0.001, 0.0, horizontalAccuracyMeters = 5f) }
        val r = ActivityCalculator(CalculationPolicy.forActivity(ActivityType.RUN)).calculate(points)
        assertEquals(30 * step(0.001), r.metrics.distanceMeters, 1e-6)
        assertEquals(900_000, r.metrics.elapsedMillis)
        assertEquals(900_000, r.metrics.movingMillis)
        assertEquals(3, r.splits.count { it.complete })
        val expectedSplitMillis = 1000.0 / (step(0.001) / 30.0) * 1000.0
        r.splits.filter { it.complete }.forEach { assertEquals(expectedSplitMillis, it.durationMillis.toDouble(), 3.0) }
        val partial = r.splits.last()
        assertFalse(partial.complete)
        assertEquals(30 * step(0.001) - 3000.0, partial.distanceMeters, 1e-6)
    }

    @Test
    fun `D-010 split spanning a pause excludes the paused time`() {
        val pts = mutableListOf<GeoPoint>()
        for (i in 0..4) pts += GeoPoint(i * 30_000L, 51.5 + i * 0.001, 0.0)
        for (k in 5..12) pts += GeoPoint(720_000L + (k - 5) * 30_000L, 51.5 + k * 0.001, 0.0)
        val r = ActivityCalculator().calculate(pts, setOf(5))
        val first = r.splits.first()
        assertTrue(first.complete)
        val moving = 4 * 30_000.0 + 5 * 30_000.0 - 30_000.0 * (1.0 - (1000.0 - 4 * step(0.001) - 4 * step(0.001)) / step(0.001))
        assertEquals(moving, first.durationMillis.toDouble(), 50.0)
        assertTrue("split must not include the 10 minute pause", first.durationMillis < 300_000)
    }

    @Test
    fun `D-011 first fix after a pause is not speed checked against the last pre pause fix`() {
        val pts = listOf(
            GeoPoint(0, 51.5, 0.0), GeoPoint(10_000, 51.5001, 0.0), GeoPoint(20_000, 51.5002, 0.0),
            GeoPoint(80_000, 51.5502, 0.0), GeoPoint(90_000, 51.5503, 0.0)
        )
        val r = ActivityCalculator().calculate(pts, setOf(3))
        assertEquals(0, r.rejectedPointCount)
        assertEquals(2 * step(0.0001) + step(0.0001), r.metrics.distanceMeters, 1e-6)
        val withoutBreak = ActivityCalculator().calculate(pts)
        assertTrue(withoutBreak.rejectedPointCount > 0)
    }

    @Test
    fun `D-011 a pending break survives rejection of the first post pause fix`() {
        val pts = listOf(
            GeoPoint(0, 51.5, 0.0), GeoPoint(10_000, 51.5001, 0.0),
            GeoPoint(70_000, 51.6, 0.0, horizontalAccuracyMeters = 500f),
            GeoPoint(80_000, 51.6001, 0.0), GeoPoint(90_000, 51.6002, 0.0)
        )
        val r = ActivityCalculator().calculate(pts, setOf(2))
        assertEquals(1, r.rejectedPointCount)
        assertEquals(step(0.0001) + step(0.0001), r.metrics.distanceMeters, 1e-6)
        assertEquals(70_000, r.metrics.elapsedMillis - r.metrics.activeMillis - 0)
    }

    @Test
    fun `D-009 elevation is not accumulated across a paused segment`() {
        val pts = listOf(
            GeoPoint(0, 51.5, 0.0, altitudeMeters = 100.0), GeoPoint(10_000, 51.5001, 0.0, altitudeMeters = 100.0),
            GeoPoint(70_000, 51.5002, 0.0, altitudeMeters = 200.0), GeoPoint(80_000, 51.5003, 0.0, altitudeMeters = 210.0)
        )
        val r = ActivityCalculator().calculate(pts, setOf(2))
        assertEquals(10.0, r.metrics.elevationGainMeters, 1e-9)
        assertEquals(0.0, r.metrics.elevationLossMeters, 1e-9)
        assertEquals(110.0, ActivityCalculator().calculate(pts).metrics.elevationGainMeters, 1e-9)
    }

    @Test
    fun `D-012 finalizing zero one or two unusable samples reports why instead of throwing`() {
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 1_000))
        machine.transition(RecordingEvent.Stop(2_000))
        val none = RecordingFinalizer.finalize(machine.snapshot)
        assertTrue(none is FinalizeOutcome.Insufficient)
        assertEquals(0, (none as FinalizeOutcome.Insufficient).sampleCount)
        assertEquals(0.0, ActivityCalculator().calculate(emptyList()).metrics.distanceMeters, 0.0)

        val one = RecordingStateMachine()
        one.transition(RecordingEvent.Start(ActivityType.RUN, 1_000))
        one.transition(RecordingEvent.Sample(GeoPoint(1_500, 51.5, 0.0)))
        one.transition(RecordingEvent.Stop(2_000))
        assertTrue(RecordingFinalizer.finalize(one.snapshot) is FinalizeOutcome.Insufficient)
    }

    @Test
    fun `finalizing a recording yields timing provenance and the session id as activity id`() {
        val m = RecordingStateMachine()
        m.transition(RecordingEvent.Start(ActivityType.RUN, 0))
        for (i in 0..5) m.transition(RecordingEvent.Sample(GeoPoint(i * 10_000L, 51.5 + i * 0.0001, 0.0)))
        m.transition(RecordingEvent.Stop(60_000))
        val ready = RecordingFinalizer.finalize(m.snapshot) as FinalizeOutcome.Ready
        assertEquals(m.snapshot.sessionId, ready.activity.summary.id)
        assertEquals(1, ready.activity.timing.segments.size)
        assertEquals(60_000L, ready.activity.timing.segments.single().activeMillis)
        assertEquals(ActivityProvenance.METHOD_VERSION, ready.activity.provenance!!.methodVersion)
        assertEquals(64, ready.activity.provenance!!.inputHash.length)
        val again = RecordingFinalizer.finalize(m.snapshot) as FinalizeOutcome.Ready
        assertEquals(ready.activity.provenance, again.activity.provenance)
        val changed = ActivityProvenance.inputHash(m.snapshot.points.dropLast(1), emptySet())
        assertTrue(changed != ready.activity.provenance!!.inputHash)
    }

    @Test
    fun `D-013 incremental live metrics equal the batch calculation on a noisy trajectory with pauses`() {
        val random = Random(42)
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 0))
        var lat = 51.5; var lon = 0.0; var t = 0L; var alt = 100.0
        for (i in 1..3000) {
            if (i % 400 == 0) { machine.transition(RecordingEvent.Pause(t, t)); t += 90_000; machine.transition(RecordingEvent.Resume(t, t)) }
            t += 1_000L + random.nextLong(0, 1500)
            lat += random.nextDouble(-0.00002, 0.00006); lon += random.nextDouble(-0.00002, 0.00006)
            alt += random.nextDouble(-1.5, 1.6)
            val acc = if (random.nextInt(20) == 0) 120f else random.nextFloat() * 15f
            machine.transition(RecordingEvent.Sample(GeoPoint(t, lat, lon, alt, acc)))
        }
        val batch = ActivityCalculator(CalculationPolicy.forActivity(ActivityType.RUN)).calculate(machine.snapshot.points, machine.snapshot.breakBeforeSourceIndices)
        assertEquals(batch.metrics, machine.liveMetrics())
        assertEquals(batch.splits, machine.liveSplits())
        assertEquals(batch.rejectedPointCount, machine.liveRejectedPointCount)
        assertTrue(batch.rejectedPointCount > 0)
        assertTrue(batch.splits.size > 3)
        val restored = RecordingStateMachine(machine.snapshot)
        assertEquals(batch.metrics, restored.liveMetrics())
    }
}
