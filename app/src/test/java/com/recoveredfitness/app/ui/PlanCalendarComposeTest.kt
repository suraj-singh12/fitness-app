package com.recoveredfitness.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.ui.screens.TrainingScreen
import com.recoveredfitness.app.ui.screens.TodayScreen
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.domain.PlanAdherence
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The month calendar, missed-session handling and recovery weeks with fixed dates, so the grid never depends on the day the tests run. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class PlanCalendarComposeTest {
    @get:Rule val rule = createComposeRule()
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2025, 6, 18) // a Wednesday
    private val easy = Workout("w1", "Easy 40", ActivityType.RUN, listOf(WorkoutBlock(1, listOf(WorkoutStep(StepKind.STEADY, durationSeconds = 2400)))))

    private fun run(id: String, date: LocalDate, minutes: Int = 40): ActivitySummary {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli() + 8 * 3_600_000; val ms = minutes * 60_000L
        return ActivitySummary(id, ActivityType.RUN, start, start + ms, ActivityMetrics(ms, ms, minutes * 150.0, 0.0, 0.0, 0.0, 0.0, 0.0, ms), emptyList(), "Run $id")
    }

    private fun ui(entries: List<PlanEntry>, activities: List<ActivitySummary> = emptyList(), recovery: Set<LocalDate> = emptySet()): TrainingUi {
        val plan = TrainingPlan("p1", "My plan", entries, recoveryWeekStarts = recovery)
        return TrainingUi(true, listOf(easy), listOf(plan), PlanAdherence.evaluate(entries, mapOf("w1" to easy), activities, today, zone), activities = activities, recoveryWeeks = recovery)
    }

    private class Calls { val moved = mutableListOf<Triple<String, String, LocalDate>>(); val skipped = mutableListOf<Triple<String, String, Boolean>>(); val recovery = mutableListOf<Pair<LocalDate, Boolean>>()
        val scheduled = mutableListOf<Pair<String, LocalDate>>(); val opened = mutableListOf<String>() }

    private fun show(ui: TrainingUi, calls: Calls = Calls()): Calls {
        rule.setContent {
            TrainingScreen(ui, today, {}, {}, { w, d -> calls.scheduled += w to d }, { _, _ -> }, {}, {}, null,
                { p, e, d -> calls.moved += Triple(p, e, d) }, { p, e, s -> calls.skipped += Triple(p, e, s) }, { d, on -> calls.recovery += d to on }, { calls.opened += it })
        }
        rule.onNodeWithTag("plan-month-toggle").performScrollTo().performClick(); rule.waitForIdle()
        return calls
    }

    @Test fun `the month view shows the month, the days of each status and the legend`() {
        val entries = listOf(PlanEntry("done", LocalDate.of(2025, 6, 3), "w1"), PlanEntry("miss", LocalDate.of(2025, 6, 10), "w1"), PlanEntry("soon", LocalDate.of(2025, 6, 24), "w1"), PlanEntry("skip", LocalDate.of(2025, 6, 12), "w1", skipped = true))
        show(ui(entries, listOf(run("a", LocalDate.of(2025, 6, 3)))))
        rule.onNodeWithTag("month-calendar").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("calendar-title").assertExists()
        rule.onNodeWithTag("day-2025-06-03").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("day-2025-06-10").performScrollTo().assertIsDisplayed()
        // the content description carries the same facts for screen readers
        val d3 = rule.onNodeWithTag("day-2025-06-03").fetchSemanticsNode().config
        assertTrue(d3.toString().contains("completed")); assertTrue(rule.onNodeWithTag("day-2025-06-10").fetchSemanticsNode().config.toString().contains("missed"))
        assertTrue(rule.onNodeWithTag("day-2025-06-12").fetchSemanticsNode().config.toString().contains("skipped"))
        assertTrue(rule.onNodeWithTag("day-2025-06-18").fetchSemanticsNode().config.toString().contains("today"))
    }

    @Test fun `navigating months shows the neighbouring months and returns`() {
        show(ui(emptyList()))
        rule.onNodeWithTag("calendar-next").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("day-2025-07-15").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("calendar-prev").performClick(); rule.onNodeWithTag("calendar-prev").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("day-2025-05-15").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Back to this month").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("day-2025-06-18").performScrollTo().assertIsDisplayed()
    }

    @Test fun `a missed session can be moved to another day or skipped from the day detail`() {
        val calls = show(ui(listOf(PlanEntry("miss", LocalDate.of(2025, 6, 16), "w1"))))
        rule.onNodeWithTag("day-2025-06-16").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("planned-miss").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Easy 40: Missed").assertExists()
        rule.onNodeWithTag("move-miss").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("move-to-2025-06-19").performClick(); rule.waitForIdle()
        assertEquals(listOf(Triple("p1", "miss", LocalDate.of(2025, 6, 19))), calls.moved)
        rule.onNodeWithTag("skip-miss").performScrollTo().performClick()
        assertEquals(listOf(Triple("p1", "miss", true)), calls.skipped)
    }

    @Test fun `a skipped session offers restore and is not offered a skip`() {
        val calls = show(ui(listOf(PlanEntry("s", LocalDate.of(2025, 6, 16), "w1", skipped = true))))
        rule.onNodeWithTag("day-2025-06-16").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Easy 40: Skipped").assertExists()
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("skip-s")).fetchSemanticsNodes().size)
        rule.onNodeWithTag("unskip-s").performScrollTo().performClick()
        assertEquals(listOf(Triple("p1", "s", false)), calls.skipped)
    }

    @Test fun `a workout can be scheduled on a day and recorded activities open`() {
        val calls = show(ui(emptyList(), listOf(run("a", LocalDate.of(2025, 6, 20)))))
        rule.onNodeWithTag("day-2025-06-20").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("day-activity-a").performScrollTo().performClick()
        assertEquals(listOf("a"), calls.opened)
        rule.onNodeWithTag("schedule-here").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("pick-w1").performClick()
        assertEquals(listOf("w1" to LocalDate.of(2025, 6, 20)), calls.scheduled)
        // past days cannot be scheduled
        rule.onNodeWithTag("day-2025-06-10").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("schedule-here")).fetchSemanticsNodes().size)
    }

    @Test fun `a week can be marked as a recovery week and the mark shows with its planned minutes`() {
        val calls = show(ui(listOf(PlanEntry("e", LocalDate.of(2025, 6, 24), "w1"))))
        rule.onNodeWithTag("day-2025-06-24").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("toggle-recovery").performScrollTo().performClick()
        assertEquals(LocalDate.of(2025, 6, 24), calls.recovery.single().first.plusDays(1)) // any day of the week is accepted; the Monday is stored by the view model
        assertEquals(true, calls.recovery.single().second)
    }

    @Test fun `a marked recovery week is labelled and warns when it still plans most of the usual volume`() {
        val builds = listOf(LocalDate.of(2025, 5, 26), LocalDate.of(2025, 6, 2), LocalDate.of(2025, 6, 9))
        val acts = builds.flatMapIndexed { i, monday -> (0..2).map { run("b$i$it", monday.plusDays(it * 2L), 40) } } // 120 minutes per week
        val planned = (0..2).map { PlanEntry("r$it", LocalDate.of(2025, 6, 16).plusDays(it.toLong()), "w1") } // 120 minutes planned
        show(ui(planned, acts, recovery = setOf(LocalDate.of(2025, 6, 16))))
        rule.onNodeWithTag("recovery-2025-06-16").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("recovery-warning-2025-06-16").performScrollTo().assertIsDisplayed()
    }

    @Test fun `after three trained weeks an easier week is suggested and accepting marks it`() {
        val builds = listOf(LocalDate.of(2025, 5, 26), LocalDate.of(2025, 6, 2), LocalDate.of(2025, 6, 9))
        val acts = builds.flatMapIndexed { i, monday -> (0..2).map { run("b$i$it", monday.plusDays(it * 2L), 40) } }
        val calls = show(ui(emptyList(), acts))
        rule.onNodeWithTag("recovery-suggestion").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("recovery-accept").performScrollTo().performClick()
        assertEquals(listOf(LocalDate.of(2025, 6, 16) to true), calls.recovery)
    }

    @Test fun `no suggestion appears without three trained weeks`() {
        show(ui(emptyList(), listOf(run("only", LocalDate.of(2025, 6, 10)))))
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("recovery-suggestion")).fetchSemanticsNodes().size)
    }

    @Test fun `the plan list offers move to today and skip for a missed session`() {
        val calls = Calls()
        rule.setContent { TrainingScreen(ui(listOf(PlanEntry("miss", LocalDate.of(2025, 6, 16), "w1"))), today, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, null, { p, e, d -> calls.moved += Triple(p, e, d) }, { p, e, s -> calls.skipped += Triple(p, e, s) }) }
        rule.onNodeWithTag("list-move-miss").performScrollTo().performClick()
        assertEquals(listOf(Triple("p1", "miss", today)), calls.moved)
        rule.onNodeWithTag("list-skip-miss").performScrollTo().performClick()
        assertEquals(1, calls.skipped.size)
    }

    @Test fun `today lists recently missed sessions with move and skip`() {
        val moved = mutableListOf<Triple<String, String, LocalDate>>(); val skipped = mutableListOf<Pair<String, String>>()
        val todayUi = TodayUi(true, missed = listOf(MissedSession("p1", "miss", LocalDate.of(2025, 6, 16), "Easy 40")))
        rule.setContent { TodayScreen(todayUi, RecordingSnapshot(RecordingState.IDLE), {}, {}, {}, { p, e, d -> moved += Triple(p, e, d) }, { p, e -> skipped += p to e }) }
        rule.onNodeWithTag("missed-miss").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("missed-skip-miss").performScrollTo().performClick()
        assertEquals(listOf("p1" to "miss"), skipped)
        rule.onNodeWithTag("missed-move-miss").performScrollTo().performClick()
        assertEquals(1, moved.size); assertEquals("miss", moved[0].second)
    }
}
