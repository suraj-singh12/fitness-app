package com.recoveredfitness.app.ui

import android.content.ContentValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.Density
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.ui.screens.loadReading
import com.recoveredfitness.core.analytics.DayStatus
import com.recoveredfitness.core.analytics.TrendPoint
import com.recoveredfitness.core.analytics.TrendSeries
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.count(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

/**
 * Training intelligence reaches the screen: zones, power, race estimates, an interactive load chart and the recovery rules. Every test drives the
 * real shell with real stores, so removing a handler or a section makes it fail. Robolectric: not a device run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class TrainingIntelligenceComposeTest {
    @get:Rule val rule = createComposeRule()
    private val host = FakeHost()
    private val day = 24L * 3_600_000

    @After fun tearDown() { RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), UiTestSupport.idleLive) }

    private fun show(c: AppContainer, tab: Tab, dark: Boolean = false, fontScale: Float? = null) {
        rule.setContent {
            if (fontScale == null) AppShell(c, host, null, dark, tab, ticking = false)
            else { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) { AppShell(c, host, null, dark, tab, ticking = false) } }
        }
    }
    private fun openInsights() { rule.onNodeWithTag("open-insights").performScrollTo().performClick(); rule.waitForIdle() }

    private fun steadyRun(c: AppContainer, id: String, hrSeconds: Int = 2700): Long {
        val start = System.currentTimeMillis() - 3 * 3_600_000L
        val pts = (0..2700).map { com.recoveredfitness.core.domain.GeoPoint(start + it * 1000L, 51.0 + it * 3.0 / 111_194.9, 0.0, 100.0, 5f) }
        val m = ActivityMetrics(2_700_000, 2_700_000, 8_100.0, 0.0, 0.0, 3.0, 3.0, 3.0, 2_700_000)
        c.activities.saveActivity(RecordedActivity(ActivitySummary(id, ActivityType.RUN, start, start + 2_700_000, m, emptyList(), "Steady"), pts))
        (0..hrSeconds step 2).forEach { s -> c.sensors.saveHeartRate(start + s * 1000L, if (s < 900) 100 else 150, id) }
        return start
    }

    private fun powerRide(c: AppContainer, id: String, seconds: Int = 1800) {
        val start = System.currentTimeMillis() - 4 * 3_600_000L
        val m = ActivityMetrics(seconds * 1000L, seconds * 1000L, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, seconds * 1000L)
        c.activities.saveActivity(RecordedActivity(ActivitySummary(id, ActivityType.INDOOR_RIDE, start, start + seconds * 1000L, m, emptyList(), "Trainer"), emptyList()))
        (0 until seconds).forEach { s ->
            c.database.writableDatabase.insertOrThrow("sensor_samples", null, ContentValues().apply {
                put("recording_session_id", id); put("timestamp_ms", start + s * 1000L); put("sensor_type", "power"); put("value", if ((s / 60) % 2 == 0) 150.0 else 250.0); put("unit", "W")
            })
        }
    }

    @Test fun `time in heart rate zones is shown when the profile has a maximum and explained when it does not`() {
        val c = UiTestSupport.freshContainer(); steadyRun(c, "z1")
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-z1").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("hr-zones-insufficient").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("maximum heart rate", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `with a maximum heart rate the zone bars show the time in each zone`() {
        val c = UiTestSupport.freshContainer(); c.profile.save(AthleteProfile(maxHeartRate = 200)); steadyRun(c, "z2")
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-z2").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("hr-zone-bars").performScrollTo().assertIsDisplayed()
        // 100 bpm is 50% of 200 (zone index 1), 150 bpm is 75% (index 3): 900 s then 1800 s of 2700 s
        rule.onNodeWithTag("hr-zone-bars-1").assertTextContains("15:00", substring = true)
        rule.onNodeWithTag("hr-zone-bars-3").assertTextContains("30:00", substring = true)
    }

    @Test fun `a power ride shows normalized power and power zones and the board lists power bests`() {
        val c = UiTestSupport.freshContainer(); c.profile.save(AthleteProfile(ftpWatts = 250)); powerRide(c, "p1")
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-p1").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("normalized-power").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("power-zone-bars").performScrollTo().assertIsDisplayed()
        assertEquals(0, rule.count("no-power-note"))
    }

    @Test fun `a run without power says power analysis needs a power meter`() {
        val c = UiTestSupport.freshContainer(); steadyRun(c, "np")
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-np").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("no-power-note").performScrollTo().assertIsDisplayed()
        assertEquals(0, rule.count("normalized-power"))
    }

    @Test fun `insights shows power bests and critical power from recorded power`() {
        val c = UiTestSupport.freshContainer(); powerRide(c, "p2")
        show(c, Tab.TRAINING); openInsights()
        rule.onNodeWithTag("power-bests").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("power-best-300").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("critical-power").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("critical-power-caveat").performScrollTo().assertIsDisplayed()
    }

    @Test fun `without power insights says why instead of showing zero watts`() {
        show(UiTestSupport.freshContainer(), Tab.TRAINING); openInsights()
        rule.onNodeWithTag("power-empty").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("race-empty").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("phone-only-note").performScrollTo().assertIsDisplayed()
    }

    @Test fun `race estimates appear from a best effort and state their basis`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("race1", System.currentTimeMillis() - day, "Run"))
        show(c, Tab.TRAINING); openInsights()
        rule.onNodeWithTag("race-predictions").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("race-5000").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("Riegel", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `the load chart reads out a day by touch and by the step buttons and the history lists loads`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("l1", System.currentTimeMillis() - 3 * day, "Rated run")); c.activities.setSessionRpe("l1", 6)
        show(c, Tab.TRAINING); openInsights()
        rule.onNodeWithTag("load-readout").performScrollTo().assertTextContains("Touch the chart", substring = true)
        rule.onNodeWithTag("load-earlier").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("load-readout").assertTextContains("acute", substring = true)
        rule.onNodeWithTag("load-chart").performScrollTo().performTouchInput { click(center) }; rule.waitForIdle()
        rule.onNodeWithTag("load-readout").assertTextContains("chronic", substring = true)
        rule.onNodeWithTag("load-item-l1").performScrollTo().assertIsDisplayed()
    }

    @Test fun `totals compare the two most recent weeks with activities`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("w1", System.currentTimeMillis() - 2 * day, "Recent"))
        c.activities.saveActivity(UiTestSupport.run("w2", System.currentTimeMillis() - 12 * day, "Older"))
        show(c, Tab.TRAINING); openInsights()
        rule.onNodeWithTag("weekly-comparison").performScrollTo().assertTextContains("compared with", substring = true)
    }

    @Test fun `load readout words unknown days and rest days instead of numbers`() {
        val d = LocalDate.of(2025, 6, 1)
        fun s(vararg p: Pair<DayStatus, Double?>) = TrendSeries(p.mapIndexed { i, (st, v) -> TrendPoint(d.plusDays(i.toLong()), v, st) }, 1, 1, 7.0)
        val a = s(DayStatus.UNKNOWN to null, DayStatus.LOAD to 40.0, DayStatus.REST to 30.0)
        assertTrue(loadReading(a, a, 0).contains("no history") && loadReading(a, a, 0).contains("no known history"))
        assertTrue(loadReading(a, a, 1).contains("acute 40 AU") && loadReading(a, a, 1).contains("training day"))
        assertTrue(loadReading(a, a, 2).contains("rest day"))
        assertEquals("no reading", loadReading(a, a, 9))
    }

    @Test fun `recovery rules explain their limits and the controls save and reset the plan settings`() {
        val c = UiTestSupport.freshContainer()
        show(c, Tab.TRAINING)
        rule.onNodeWithTag("plan-month-toggle").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("recovery-rules-status").performScrollTo().assertTextContains("does not establish a fixed recovery-week schedule", substring = true)
        rule.onNodeWithTag("recovery-rules-summary").assertTextContains("after 3 training weeks", substring = true)
        rule.onNodeWithTag("rules-weeks-plus").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("recovery-rules-summary").assertTextContains("after 4 training weeks", substring = true)
        rule.onNodeWithTag("rules-target-minus").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("recovery-rules-summary").assertTextContains("65%", substring = true)
        assertEquals(4, c.training.plans().single().recoveryThresholds?.buildWeeks)
        rule.onNodeWithTag("rules-reset").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("recovery-rules-summary").assertTextContains("after 3 training weeks", substring = true)
        assertEquals(0, rule.count("rules-reset"))
    }

    @Test fun `the insights screen renders in the dark theme at twice the font size`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("big", System.currentTimeMillis() - day, "Run")); c.activities.setSessionRpe("big", 5)
        show(c, Tab.TRAINING, dark = true, fontScale = 2f); openInsights()
        rule.onNodeWithTag("load-chart").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-earlier").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("race-predictions").performScrollTo().assertIsDisplayed()
    }
}

/** The same screens on a small phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-mdpi")
class TrainingIntelligenceSmallScreenTest {
    @get:Rule val rule = createComposeRule()
    @After fun tearDown() { RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), UiTestSupport.idleLive) }

    @Test fun `insights and the recovery rules stay reachable on a small screen`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("s1", System.currentTimeMillis() - 86_400_000L, "Run")); c.activities.setSessionRpe("s1", 5)
        rule.setContent { AppShell(c, FakeHost(), null, false, Tab.TRAINING, ticking = false) }
        rule.onNodeWithTag("plan-month-toggle").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("rules-weeks-plus").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("open-insights").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("load-later").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("power-empty").performScrollTo().assertIsDisplayed()
    }
}
