package com.recoveredfitness.app.ui

import com.recoveredfitness.app.data.TrainingJson
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanEditingViewModelTest {
    private val today = LocalDate.of(2025, 6, 18)
    private val zone = ZoneId.of("UTC")
    private val easy = Workout("w1", "Easy 40", ActivityType.RUN, listOf(WorkoutBlock(1, listOf(WorkoutStep(StepKind.STEADY, durationSeconds = 2400)))))
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private val nowMillis = { today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli() }

    private fun seeded(): Pair<AppContainer, TrainingViewModel> {
        val c = UiTestSupport.freshContainer()
        c.training.saveWorkout(easy)
        c.training.savePlan(TrainingPlan("p1", "My plan", listOf(PlanEntry("miss", LocalDate.of(2025, 6, 16), "w1"), PlanEntry("later", LocalDate.of(2025, 6, 24), "w1"))))
        return c to TrainingViewModel(c, { today }, zone, nowMillis)
    }

    @Test fun `skipping and moving change the stored plan and the adherence`() {
        val (c, vm) = seeded()
        vm.refresh(); idle()
        assertEquals(AdherenceStatus.MISSED, vm.state.value.adherence!!.entries.first { it.entry.id == "miss" }.status)
        vm.skip("p1", "miss", true); idle()
        assertTrue(c.training.plans().single().entries.first { it.id == "miss" }.skipped)
        assertEquals(AdherenceStatus.SKIPPED, vm.state.value.adherence!!.entries.first { it.entry.id == "miss" }.status)
        assertEquals("Session skipped", vm.state.value.message)
        vm.reschedule("p1", "miss", LocalDate.of(2025, 6, 19)); idle()
        val moved = c.training.plans().single().entries.first { it.id == "miss" }
        assertEquals(LocalDate.of(2025, 6, 19), moved.date); assertFalse(moved.skipped)
        assertEquals(AdherenceStatus.UPCOMING, vm.state.value.adherence!!.entries.first { it.entry.id == "miss" }.status)
        // the edit is a dirty document for the next sync
        assertTrue(c.training.pending().any { it.kind == "plan" })
    }

    @Test fun `a recovery week is stored on the plan, appears in the ui and can be removed`() {
        val (c, vm) = seeded()
        vm.setRecoveryWeek(LocalDate.of(2025, 6, 26), true); idle()
        assertEquals(setOf(LocalDate.of(2025, 6, 23)), c.training.plans().single().recoveryWeekStarts)
        assertEquals(setOf(LocalDate.of(2025, 6, 23)), vm.state.value.recoveryWeeks)
        vm.setRecoveryWeek(LocalDate.of(2025, 6, 23), false); idle()
        assertTrue(c.training.plans().single().recoveryWeekStarts.isEmpty()); assertTrue(vm.state.value.recoveryWeeks.isEmpty())
    }

    @Test fun `marking a recovery week without any plan creates the default plan`() {
        val c = UiTestSupport.freshContainer(); val vm = TrainingViewModel(c, { today }, zone, nowMillis)
        vm.setRecoveryWeek(today, true); idle()
        val plan = c.training.plans().single()
        assertEquals("My plan", plan.name); assertEquals(setOf(LocalDate.of(2025, 6, 16)), plan.recoveryWeekStarts)
    }

    @Test fun `marking and changing rules in one plan leaves the other intact`() {
        val (c, vm) = seeded()
        val second = TrainingPlan("p2", "Second plan", emptyList())
        c.training.savePlan(second)
        vm.refresh(); idle()
        val rules = com.recoveredfitness.core.domain.RecoveryThresholds(4, 0.65, 0.85, 90)
        vm.setThresholds(rules, "p2"); idle()
        vm.setRecoveryWeek(today, true, "p2"); idle()
        val plans = c.training.plans().associateBy { it.id }
        assertEquals(rules, plans["p2"]?.recoveryThresholds)
        assertEquals(setOf(LocalDate.of(2025, 6, 16)), plans["p2"]?.recoveryWeekStarts)
        assertEquals(null, plans["p1"]?.recoveryThresholds)
        assertTrue(plans["p1"]!!.recoveryWeekStarts.isEmpty())
    }

    @Test fun `today finds the sessions missed in the last week and moving one removes it from the list`() {
        val (c, _) = seeded()
        val vm = TodayViewModel(c, { today }, zone, nowMillis)
        vm.refresh(); idle()
        val missed = vm.state.value.missed.single()
        assertEquals("miss", missed.entryId); assertEquals("p1", missed.planId); assertEquals("Easy 40", missed.workoutName)
        vm.moveMissed("p1", "miss", today); idle()
        assertTrue(vm.state.value.missed.isEmpty()); assertEquals(1, vm.state.value.todayWorkouts.size)
        vm.skipMissed("p1", "later"); idle()
        assertTrue(c.training.plans().single().entries.first { it.id == "later" }.skipped)
    }

    @Test fun `old plan documents read as before and new fields round trip`() {
        val old = JSONObject("""{"startDate":"2025-05-05","entries":[{"id":"e1","date":"2025-05-05","workoutId":"w1"}]}""")
        val plan = TrainingJson.plan("p", "Old", old)
        assertFalse(plan.entries.single().skipped); assertTrue(plan.recoveryWeekStarts.isEmpty())
        val written = TrainingJson.plan(plan)
        assertFalse(written.has("recoveryWeeks")); assertFalse(written.getJSONArray("entries").getJSONObject(0).has("skipped"))
        val rich = plan.copy(entries = listOf(plan.entries.single().copy(skipped = true)), recoveryWeekStarts = setOf(LocalDate.of(2025, 6, 23), LocalDate.of(2025, 5, 26)))
        val back = TrainingJson.plan("p", "Old", JSONObject(TrainingJson.plan(rich).toString()))
        assertEquals(rich, back)
        assertEquals(listOf("2025-05-26", "2025-06-23"), (0 until 2).map { TrainingJson.plan(rich).getJSONArray("recoveryWeeks").getString(it) })
    }
}
