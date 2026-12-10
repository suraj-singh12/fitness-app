package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualActivityAndTaxonomyTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun ready(input: ManualActivityInput) = (ManualActivityBuilder.build(input, now, "id-1") as ManualActivityOutcome.Ready).activity
    private fun reason(input: ManualActivityInput) = (ManualActivityBuilder.build(input, now, "id-1") as ManualActivityOutcome.Invalid).reason

    @Test fun `every sport maps to a base family and unknown names read as other`() {
        assertEquals(ActivityType.RUN, ActivityType.TRAIL_RUN.family)
        assertEquals(ActivityType.RUN, ActivityType.INDOOR_RUN.family)
        assertEquals(ActivityType.RIDE, ActivityType.GRAVEL_RIDE.family)
        assertEquals(ActivityType.RIDE, ActivityType.MOUNTAIN_BIKE.family)
        assertEquals(ActivityType.RIDE, ActivityType.E_BIKE.family)
        assertEquals(ActivityType.RIDE, ActivityType.INDOOR_RIDE.family)
        assertEquals(ActivityType.OTHER, ActivityType.WORKOUT.family)
        ActivityType.entries.forEach { assertEquals(it.family, it.family.family) }
        assertEquals(ActivityType.OTHER, ActivityType.parse("KAYAK_FROM_THE_FUTURE"))
        assertEquals(ActivityType.TRAIL_RUN, ActivityType.parse("TRAIL_RUN"))
        assertEquals(ActivityType.OTHER, ActivityType.parse(null))
    }

    @Test fun `indoor sports are not recordable by the GPS recorder`() {
        assertTrue(ActivityType.indoorNames().all { !ActivityType.parse(it).recordable })
        assertTrue(ActivityType.TRAIL_RUN.recordable && ActivityType.MOUNTAIN_BIKE.recordable)
        assertFalse(ActivityType.recordableEntries.any { it.indoor })
    }

    @Test fun `variants use the calculation rules of their family`() {
        assertEquals(CalculationPolicy.forActivity(ActivityType.RUN), CalculationPolicy.forActivity(ActivityType.TRAIL_RUN))
        assertEquals(CalculationPolicy.forActivity(ActivityType.RIDE), CalculationPolicy.forActivity(ActivityType.E_BIKE))
        assertEquals(AutoPauseConfig.forActivity(ActivityType.RIDE), AutoPauseConfig.forActivity(ActivityType.GRAVEL_RIDE))
    }

    @Test fun `a valid manual run has matching metrics, no track and the manual flag`() {
        val a = ready(ManualActivityInput(ActivityType.RUN, now - 3 * hour, hour, 10_000.0, 80.0, " Morning ", null, 6))
        val s = a.summary
        assertTrue(s.manual); assertEquals(6, s.sessionRpe); assertEquals("Morning", s.name); assertNull(s.notes)
        assertEquals(now - 2 * hour, s.endedAtMillis)
        assertEquals(3_600_000L, s.metrics.movingMillis); assertEquals(3_600_000L, s.metrics.activeMillis)
        assertEquals(10_000.0, s.metrics.distanceMeters, 1e-9); assertEquals(10_000.0 / 3600.0, s.metrics.averageSpeedMetersPerSecond, 1e-9)
        assertEquals(80.0, s.metrics.elevationGainMeters, 1e-9)
        assertTrue(a.points.isEmpty()); assertEquals("manual-entry/1", a.provenance!!.methodVersion)
    }

    @Test fun `distance and climb are optional for an indoor session`() {
        val a = ready(ManualActivityInput(ActivityType.WORKOUT, now - 2 * hour, 45 * 60_000L))
        assertEquals(0.0, a.summary.metrics.distanceMeters, 0.0)
        assertEquals(0.0, a.summary.metrics.averageSpeedMetersPerSecond, 0.0)
    }

    @Test fun `invalid entries are rejected with a reason`() {
        val ok = ManualActivityInput(ActivityType.RUN, now - 3 * hour, hour, 10_000.0)
        assertTrue(reason(ok.copy(durationMillis = 30_000)).contains("at least 1 minute"))
        assertTrue(reason(ok.copy(durationMillis = 73 * hour)).contains("72 hours"))
        assertTrue(reason(ok.copy(startedAtMillis = now)).contains("future"))
        assertTrue(reason(ok.copy(distanceMeters = -1.0)).contains("Distance"))
        assertTrue(reason(ok.copy(distanceMeters = Double.NaN)).contains("Distance"))
        assertTrue(reason(ok.copy(elevationGainMeters = -5.0)).contains("Climb"))
        assertTrue(reason(ok.copy(sessionRpe = 11)).contains("Effort"))
        assertTrue(reason(ok.copy(sessionRpe = 0)).contains("Effort"))
        assertTrue(reason(ok.copy(distanceMeters = 100_000.0)).contains("not plausible"))
    }

    @Test fun `the same ride distance is plausible on a bike and not on foot`() {
        val ride = ManualActivityInput(ActivityType.RIDE, now - 3 * hour, hour, 50_000.0)
        assertTrue(ManualActivityBuilder.build(ride, now) is ManualActivityOutcome.Ready)
        assertTrue(ManualActivityBuilder.build(ride.copy(type = ActivityType.TRAIL_RUN, distanceMeters = 60_000.0), now) is ManualActivityOutcome.Invalid)
    }

    @Test fun `an entry that ends a few minutes ahead of the clock is accepted`() {
        val a = ManualActivityInput(ActivityType.WALK, now - hour + 2 * 60_000, hour, 3_000.0)
        assertTrue(ManualActivityBuilder.build(a, now) is ManualActivityOutcome.Ready)
    }
}
