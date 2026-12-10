package com.recoveredfitness.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.recording.ManualActivityBuilder
import com.recoveredfitness.core.recording.ManualActivityInput
import com.recoveredfitness.core.recording.ManualActivityOutcome
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Insights screens with real stores on Robolectric. They show that the numbers and the insufficiency states reach the screen, not how it looks on a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class InsightsComposeTest {
    @get:Rule val rule = createComposeRule()
    private val host = FakeHost()

    @After fun tearDown() { RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), UiTestSupport.idleLive) }

    private fun show(c: AppContainer, tab: Tab) { rule.setContent { AppShell(c, host, null, false, tab, ticking = false) } }
    private fun openInsights() { rule.onNodeWithTag("open-insights").performScrollTo().performClick(); rule.waitForIdle() }

    @Test fun `an empty history explains each insight instead of showing zeros`() {
        show(UiTestSupport.freshContainer(), Tab.TRAINING)
        openInsights()
        rule.onNodeWithTag("insights").assertIsDisplayed()
        rule.onNodeWithTag("load-acute-insufficient").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-monotony-insufficient").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-method-BANISTER_TRIMP").performScrollTo().performClick()
        rule.onNodeWithTag("load-acute-insufficient").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("phone-only-note").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("pb-empty").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("critical-speed-insufficient").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("critical-speed-caveat").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("Not enough data: no activities in the last 120 days", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `rated activities give load and a trend and unrated ones are listed as missing`() {
        val c = UiTestSupport.freshContainer()
        val day = 24L * 3_600_000
        c.activities.saveActivity(UiTestSupport.run("r1", System.currentTimeMillis() - 3 * day, "Rated run"))
        c.activities.setSessionRpe("r1", 6)
        c.activities.saveActivity(UiTestSupport.run("r2", System.currentTimeMillis() - 1 * day, "Unrated run"))
        show(c, Tab.TRAINING)
        openInsights()
        rule.onNodeWithTag("load-acute").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-chart").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-balance").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("load-missing").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("1 activities have no load").assertExists()
        // a week with unknown days must not produce monotony
        rule.onNodeWithTag("load-monotony-insufficient").performScrollTo().assertIsDisplayed()
    }

    @Test fun `personal bests list the fastest efforts and open the activity`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("pb1", System.currentTimeMillis() - 86_400_000L, "PB run"))
        show(c, Tab.TRAINING)
        openInsights()
        rule.onNodeWithTag("pb-list").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("pb-1000").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("activity-detail").assertIsDisplayed()
    }

    @Test fun `the detail screen shows efforts with a first effort mark and says why drift is missing without heart rate`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("d1", System.currentTimeMillis() - 86_400_000L, "Detail run"))
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-d1").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("efforts").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("effort-1000").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("First effort", substring = true)).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("drift-insufficient").performScrollTo().assertIsDisplayed()
    }

    @Test fun `a second faster run is marked as a personal record`() {
        val c = UiTestSupport.freshContainer()
        val old = UiTestSupport.run("slow", System.currentTimeMillis() - 5 * 86_400_000L, "Slow")
        c.activities.saveActivity(old)
        // faster: same distance in 300 s instead of 400 s
        val fast = UiTestSupport.run("fast", System.currentTimeMillis() - 86_400_000L, "Fast").let { r -> r.copy(points = r.points.map { it.copy(timestampMillis = r.summary.startedAtMillis + (it.timestampMillis - r.summary.startedAtMillis) * 3 / 4) }) }
        c.activities.saveActivity(fast)
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-fast").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick(); rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("effort-1000") > 0 }
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("Personal record", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `heart rate at a steady pace gives drift and decoupling with their quality`() {
        val c = UiTestSupport.freshContainer()
        // 45 minute run: 2400 points at 3 m/s, built directly so the window is long enough for the 10 minute warm-up
        val start = System.currentTimeMillis() - 3 * 3_600_000L
        val pts = (0..2700).map { com.recoveredfitness.core.domain.GeoPoint(start + it * 1000L, 51.0 + it * 3.0 / 111_194.9, 0.0, 100.0, 5f) }
        val m = com.recoveredfitness.core.domain.ActivityMetrics(2_700_000, 2_700_000, 8_100.0, 0.0, 0.0, 3.0, 3.0, 3.0, 2_700_000)
        c.activities.saveActivity(com.recoveredfitness.core.domain.RecordedActivity(com.recoveredfitness.core.domain.ActivitySummary("hr1", ActivityType.RUN, start, start + 2_700_000, m, emptyList(), "HR run"), pts))
        (0..2700 step 2).forEach { s -> c.sensors.saveHeartRate(start + s * 1000L, if (s < 1350) 140 else 147, "hr1") }
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-hr1").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("drift").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("decoupling").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("Confidence", substring = true)).fetchSemanticsNodes().size >= 2)
    }

    @Test fun `a manual activity says it has no track instead of showing analysis`() {
        val c = UiTestSupport.freshContainer()
        val a = (ManualActivityBuilder.build(ManualActivityInput(ActivityType.WORKOUT, System.currentTimeMillis() - 7_200_000L, 3_600_000L, sessionRpe = 5), System.currentTimeMillis(), "man") as ManualActivityOutcome.Ready).activity
        c.activities.saveActivity(a)
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-man").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithTag("decoupling-insufficient").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("efforts-empty").performScrollTo().assertIsDisplayed()
        assertTrue(c.activities.loadActivity("man")!!.points.isEmpty())
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int = onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
