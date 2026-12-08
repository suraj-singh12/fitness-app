package com.recoveredfitness.core.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanCalendarTest {
    private val zone = ZoneOffset.UTC
    private val easy = Workout("w1", "Easy 40", ActivityType.RUN, listOf(WorkoutBlock(1, listOf(WorkoutStep(StepKind.STEADY, durationSeconds = 2400)))))
    private val workouts = mapOf("w1" to easy)
    private fun d(s: String) = LocalDate.parse(s)
    private fun run(id: String, date: String, minutes: Int = 40, type: ActivityType = ActivityType.RUN): ActivitySummary {
        val start = d(date).atStartOfDay(zone).toInstant().toEpochMilli() + 8 * 3_600_000; val ms = minutes * 60_000L
        return ActivitySummary(id, type, start, start + ms, ActivityMetrics(ms, ms, minutes * 150.0, 0.0, 0.0, 0.0, 0.0, 0.0, ms), emptyList())
    }
    private fun plan(vararg e: PlanEntry, recovery: Set<LocalDate> = emptySet()) = TrainingPlan("p", "Plan", e.toList(), recoveryWeekStarts = recovery)

    @Test fun `a skipped session is its own status, is not missed, and does not count against adherence`() {
        val p = plan(PlanEntry("a", d("2025-06-02"), "w1"), PlanEntry("b", d("2025-06-03"), "w1", skipped = true), PlanEntry("c", d("2025-06-04"), "w1"))
        val r = PlanAdherence.evaluate(p.entries, workouts, listOf(run("x", "2025-06-02")), d("2025-06-10"), zone)
        assertEquals(listOf(AdherenceStatus.COMPLETED, AdherenceStatus.SKIPPED, AdherenceStatus.MISSED), r.entries.map { it.status })
        assertEquals(1, r.skipped); assertEquals(1, r.missed); assertEquals(0.5, r.adherenceFraction!!, 1e-9)
    }

    @Test fun `an activity done on a skipped day still counts as done`() {
        val p = plan(PlanEntry("b", d("2025-06-03"), "w1", skipped = true))
        val r = PlanAdherence.evaluate(p.entries, workouts, listOf(run("x", "2025-06-03")), d("2025-06-10"), zone)
        assertEquals(AdherenceStatus.COMPLETED, r.entries.single().status)
    }

    @Test fun `rescheduling moves a missed session and clears the skip`() {
        val p = plan(PlanEntry("a", d("2025-06-02"), "w1", skipped = true), PlanEntry("b", d("2025-06-03"), "w1"))
        val moved = PlanEdits.reschedule(p, "a", d("2025-06-12"))
        assertEquals(d("2025-06-12"), moved.entries[0].date); assertFalse(moved.entries[0].skipped); assertEquals(d("2025-06-03"), moved.entries[1].date)
        val r = PlanAdherence.evaluate(moved.entries, workouts, emptyList(), d("2025-06-10"), zone)
        assertEquals(AdherenceStatus.UPCOMING, r.entries.last().status)
        assertTrue(PlanEdits.setSkipped(p, "b", true).entries[1].skipped); assertFalse(PlanEdits.setSkipped(PlanEdits.setSkipped(p, "b", true), "b", false).entries[1].skipped)
        assertEquals(p, PlanEdits.reschedule(p, "none", d("2025-07-01")))
    }

    @Test fun `a month is a grid of whole Monday to Sunday weeks with its days in the right place`() {
        val m = PlanCalendar.month(YearMonth.of(2025, 6), AdherenceSummary(emptyList()), emptyList(), emptySet(), d("2025-06-15"), zone)
        assertEquals(6, m.weeks.size) // June 2025 starts on a Sunday and ends on a Monday
        assertEquals(d("2025-05-26"), m.weeks.first().start); assertEquals(d("2025-06-30"), m.weeks.last().start)
        assertTrue(m.weeks.all { it.days.size == 7 && it.days.first().date == it.start })
        assertEquals(30, m.weeks.flatMap { it.days }.count { it.inMonth })
        assertEquals(d("2025-06-15"), m.weeks.flatMap { it.days }.single { it.isToday }.date)
        val feb = PlanCalendar.month(YearMonth.of(2026, 2), AdherenceSummary(emptyList()), emptyList(), emptySet(), d("2026-02-01"), zone)
        assertEquals(5, feb.weeks.size) // 1 Feb 2026 is a Sunday, so the grid starts on 26 Jan and ends on Sunday 1 Mar
        assertEquals(d("2026-01-26"), feb.weeks.first().start); assertEquals(d("2026-02-23"), feb.weeks.last().start)
        val march = PlanCalendar.month(YearMonth.of(2026, 3), AdherenceSummary(emptyList()), emptyList(), emptySet(), d("2026-03-01"), zone)
        assertEquals(d("2026-02-23"), march.weeks.first().start)
    }

    @Test fun `days carry the activities and planned entries with their status and weeks carry minutes`() {
        val p = plan(PlanEntry("a", d("2025-06-03"), "w1"), PlanEntry("b", d("2025-06-05"), "w1"), PlanEntry("c", d("2025-06-20"), "w1"), PlanEntry("s", d("2025-06-06"), "w1", skipped = true))
        val acts = listOf(run("x", "2025-06-03", 40), run("y", "2025-06-04", 30, ActivityType.RIDE))
        val adherence = PlanAdherence.evaluate(p.entries, workouts, acts, d("2025-06-10"), zone)
        val m = PlanCalendar.month(YearMonth.of(2025, 6), adherence, acts, setOf(d("2025-06-02")), d("2025-06-10"), zone)
        val week = m.weeks.first { it.start == d("2025-06-02") }
        assertTrue(week.isRecovery)
        assertEquals(70, week.actualMinutes); assertEquals(80, week.plannedMinutes) // skipped entry is not planned load
        val tue = week.days[1]; assertEquals(listOf("x"), tue.activities.map { it.id }); assertEquals(AdherenceStatus.COMPLETED, tue.planned.single().status)
        assertEquals(AdherenceStatus.MISSED, week.days[3].planned.single().status)
        assertEquals(AdherenceStatus.SKIPPED, week.days[4].planned.single().status)
        assertEquals(AdherenceStatus.UPCOMING, m.weeks.flatMap { it.days }.first { it.date == d("2025-06-20") }.planned.single().status)
        assertFalse(m.weeks.first { it.start == d("2025-06-09") }.isRecovery)
    }

    @Test fun `recovery week marks are by Monday and any day of the week sets it`() {
        val p = plan()
        val marked = PlanEdits.setRecoveryWeek(p, d("2025-06-12"), true)
        assertEquals(setOf(d("2025-06-09")), marked.recoveryWeekStarts)
        assertTrue(PlanEdits.setRecoveryWeek(marked, d("2025-06-09"), false).recoveryWeekStarts.isEmpty())
        runCatching { TrainingPlan("p", "P", emptyList(), recoveryWeekStarts = setOf(d("2025-06-10"))) }.let { assertTrue(it.isFailure) }
    }

    @Test fun `weekly history counts empty weeks as zero`() {
        val h = PlanCalendar.actualMinutesByWeek(listOf(run("x", "2025-06-03", 40), run("y", "2025-06-05", 20), run("z", "2025-06-17", 50)), d("2025-06-23"), 4, zone)
        assertEquals(listOf(d("2025-06-02") to 60, d("2025-06-09") to 0, d("2025-06-16") to 50), h.drop(1)); assertEquals(d("2025-05-26"), h.first().first)
    }

    @Test fun `an easier week is suggested only after three trained build weeks without a recovery week`() {
        val h = listOf(d("2025-05-19") to 200, d("2025-05-26") to 240, d("2025-06-02") to 220)
        val s = RecoveryWeeks.suggest(h, emptySet(), d("2025-06-09"))!!
        assertEquals(d("2025-06-09"), s.weekStart); assertEquals(154, s.targetMinutes); assertTrue(s.reason.contains("average 220 minutes"))
        assertNull("already a recovery week", RecoveryWeeks.suggest(h, setOf(d("2025-06-09")), d("2025-06-09")))
        assertNull("a recovery week inside the build", RecoveryWeeks.suggest(h, setOf(d("2025-05-26")), d("2025-06-09")))
        assertNull("only two weeks of history", RecoveryWeeks.suggest(h.drop(1), emptySet(), d("2025-06-09")))
        assertNull("an untrained week is not a build week", RecoveryWeeks.suggest(h.take(2) + (d("2025-06-02") to 20), emptySet(), d("2025-06-09")))
        assertNull("a week in the future is judged on earlier weeks only", RecoveryWeeks.suggest(h, emptySet(), d("2025-05-26")))
    }

    @Test fun `a recovery week that plans nearly as much as the build weeks gets a warning`() {
        val h = listOf(d("2025-05-19") to 200, d("2025-05-26") to 240, d("2025-06-02") to 220)
        fun week(planned: Int) = CalendarWeek(d("2025-06-09"), emptyList(), true, planned, 0)
        assertNull(RecoveryWeeks.warning(week(150), h, setOf(d("2025-06-09"))))
        val w = RecoveryWeeks.warning(week(210), h, setOf(d("2025-06-09")))!!
        assertEquals(220, w.buildAverageMinutes); assertTrue(w.ratio > 0.85)
        assertNull("not a recovery week", RecoveryWeeks.warning(week(300).copy(isRecovery = false), h, emptySet()))
        assertNotNull(RecoveryWeeks.warning(week(300), h, setOf(d("2025-06-09"))))
    }

    @Test fun `recovery thresholds are configurable, validated and default to the documented values`() {
        val h = listOf(d("2025-05-19") to 200, d("2025-05-26") to 240, d("2025-06-02") to 220)
        assertTrue(RecoveryThresholds().isDefault)
        assertNull("four build weeks are needed when configured so", RecoveryWeeks.suggest(h, emptySet(), d("2025-06-09"), RecoveryThresholds(buildWeeks = 4)))
        assertEquals(110, RecoveryWeeks.suggest(h, emptySet(), d("2025-06-09"), RecoveryThresholds(targetFraction = 0.5))!!.targetMinutes)
        assertNull("a higher minimum excludes these weeks", RecoveryWeeks.suggest(h, emptySet(), d("2025-06-09"), RecoveryThresholds(minBuildMinutes = 230)))
        val week = CalendarWeek(d("2025-06-09"), emptyList(), true, 150, 0)
        assertNull(RecoveryWeeks.warning(week, h, setOf(d("2025-06-09"))))
        assertNotNull(RecoveryWeeks.warning(week, h, setOf(d("2025-06-09")), RecoveryThresholds(warningFraction = 0.6)))
        assertTrue(runCatching { RecoveryThresholds(buildWeeks = 1) }.isFailure)
        assertTrue(runCatching { RecoveryThresholds(targetFraction = 1.2) }.isFailure)
    }
}
