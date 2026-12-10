package com.recoveredfitness.core.domain

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingTest {
    private val zone = ZoneOffset.UTC
    private fun step(sec: Int, kind: StepKind = StepKind.WORK) = WorkoutStep(kind, durationSeconds = sec)
    private val intervals = Workout("w1", "4x2min", ActivityType.RUN, listOf(
        WorkoutBlock(1, listOf(WorkoutStep(StepKind.WARMUP, distanceMeters = 1000.0))),
        WorkoutBlock(4, listOf(step(120), step(60, StepKind.RECOVERY)))))
    private fun activity(id: String, type: ActivityType, date: LocalDate, movingSec: Long, meters: Double): ActivitySummary {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli() + 8 * 3_600_000
        return ActivitySummary(id, type, start, start + movingSec * 1000, ActivityMetrics(movingSec * 1000, movingSec * 1000, meters, 0.0, 0.0, 0.0, 0.0, 0.0, 0), emptyList())
    }

    @Test fun `repeated blocks are written out in order`() {
        val steps = intervals.expandedSteps()
        assertEquals(9, steps.size)
        assertEquals(StepKind.WARMUP, steps[0].kind)
        assertEquals(listOf(StepKind.WORK, StepKind.RECOVERY), steps.subList(1, 3).map { it.kind })
        assertEquals(4 * 180, intervals.plannedDurationSeconds)
        assertEquals(1000.0, intervals.plannedDistanceMeters, 0.0)
    }

    @Test fun `invalid steps are rejected`() {
        runCatching { WorkoutStep(StepKind.WORK) }.let { assertTrue(it.isFailure) }
        runCatching { WorkoutStep(StepKind.WORK, 10, 100.0) }.let { assertTrue(it.isFailure) }
        runCatching { WorkoutStep(StepKind.WORK, 10, targetKind = TargetKind.POWER_WATTS, targetLow = 300.0, targetHigh = 200.0) }.let { assertTrue(it.isFailure) }
        runCatching { WorkoutStep(StepKind.WORK, 10, targetLow = 100.0) }.let { assertTrue(it.isFailure) }
        runCatching { WorkoutBlock(0, listOf(step(10))) }.let { assertTrue(it.isFailure) }
    }

    @Test fun `adherence classifies completed partial missed today and upcoming`() {
        val today = LocalDate.of(2025, 3, 12)
        val steady = Workout("w2", "Easy 30", ActivityType.RUN, listOf(WorkoutBlock(1, listOf(step(1800, StepKind.STEADY)))))
        val entries = listOf(
            PlanEntry("e1", today.minusDays(3), "w2"), PlanEntry("e2", today.minusDays(2), "w2"), PlanEntry("e3", today.minusDays(1), "w2"),
            PlanEntry("e4", today, "w2"), PlanEntry("e5", today.plusDays(1), "w2"), PlanEntry("e6", today.minusDays(4), "missing"))
        val acts = listOf(
            activity("a1", ActivityType.RUN, today.minusDays(3), 1700, 5000.0),   // 94%: completed
            activity("a2", ActivityType.RUN, today.minusDays(2), 600, 2000.0),    // 33%: partial
            activity("a3", ActivityType.RIDE, today.minusDays(1), 3600, 20000.0)) // wrong sport: missed
        val r = PlanAdherence.evaluate(entries, mapOf("w2" to steady), acts, today, zone).entries.associateBy { it.entry.id }
        assertEquals(AdherenceStatus.COMPLETED, r.getValue("e1").status)
        assertEquals("a1", r.getValue("e1").activityId)
        assertEquals(AdherenceStatus.PARTIAL, r.getValue("e2").status)
        assertEquals(AdherenceStatus.MISSED, r.getValue("e3").status)
        assertEquals(AdherenceStatus.TODAY, r.getValue("e4").status)
        assertEquals(AdherenceStatus.UPCOMING, r.getValue("e5").status)
        assertEquals(AdherenceStatus.MISSED, r.getValue("e6").status)
        val summary = PlanAdherence.evaluate(entries, mapOf("w2" to steady), acts, today, zone)
        assertEquals(0.25, summary.adherenceFraction!!, 1e-9) // 1 completed of 4 due (completed, partial, 2 missed)
    }

    @Test fun `one activity satisfies only one entry and no due entries gives no figure`() {
        val today = LocalDate.of(2025, 3, 12)
        val steady = Workout("w2", "Easy 30", ActivityType.RUN, listOf(WorkoutBlock(1, listOf(step(1800)))))
        val twice = listOf(PlanEntry("a", today.minusDays(1), "w2"), PlanEntry("b", today.minusDays(1), "w2"))
        val r = PlanAdherence.evaluate(twice, mapOf("w2" to steady), listOf(activity("x", ActivityType.RUN, today.minusDays(1), 1800, 5000.0)), today, zone)
        assertEquals(1, r.completed); assertEquals(1, r.missed)
        assertNull(PlanAdherence.evaluate(listOf(PlanEntry("f", today.plusDays(2), "w2")), mapOf("w2" to steady), emptyList(), today, zone).adherenceFraction)
    }

    @Test fun `guidance advances by time or distance one step at a time`() {
        val g = WorkoutGuidance(intervals.expandedSteps())
        var s = g.update(0.0, 0.0)
        assertEquals(0, s.stepIndex); assertEquals(1000.0, s.remainingMeters!!, 1e-9); assertEquals(StepKind.WORK, s.next!!.kind)
        s = g.update(200.0, 1000.0)
        assertEquals(1, s.stepIndex); assertEquals(120, s.remainingSeconds)
        s = g.update(260.0, 1200.0)
        assertEquals(1, s.stepIndex); assertEquals(60, s.remainingSeconds)
        // A very late sample finishes only one step; the next call judges the following step from this reading.
        s = g.update(1000.0, 5000.0)
        assertEquals(2, s.stepIndex)
        s = g.update(1061.0, 5100.0)
        assertEquals(3, s.stepIndex)
        assertFalse(s.finished)
    }

    @Test fun `guidance reports finished after the last step`() {
        val g = WorkoutGuidance(listOf(step(10)))
        assertFalse(g.update(5.0, 0.0).finished)
        val done = g.update(10.0, 0.0)
        assertTrue(done.finished); assertNull(done.step)
    }
}
