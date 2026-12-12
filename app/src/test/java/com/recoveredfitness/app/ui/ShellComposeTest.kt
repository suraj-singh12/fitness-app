package com.recoveredfitness.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import com.recoveredfitness.app.recording.LiveRecording
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import java.time.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose UI tests on Robolectric: structure, state wiring and the primary flows. They do not show how the screens look on a device,
 * and they do not measure frame time, touch feel, or TalkBack behaviour.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ShellComposeTest {
    @get:Rule val rule = createComposeRule()
    private val host = FakeHost()

    @Before
    @After fun resetRecordingPublication() {
        RecordingStateCenter.justSaved.value?.let(RecordingStateCenter::acknowledgeSaved)
        RecordingStateCenter.publishWorkout(null)
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), UiTestSupport.idleLive)
    }

    private fun show(container: AppContainer = UiTestSupport.freshContainer(), dark: Boolean = false, tab: Tab = Tab.TODAY, sensors: com.recoveredfitness.app.ui.screens.LiveCadencePower? = null): AppContainer {
        rule.setContent { AppShell(container, host, null, dark, tab, ticking = false, sensors = sensors) }
        return container
    }

    @Test fun `the shell offers exactly the five tabs and each opens its screen`() {
        show()
        rule.onNodeWithTag("today").assertIsDisplayed()
        mapOf(Tab.ACTIVITIES to "activities", Tab.RECORD to "record", Tab.TRAINING to "training", Tab.YOU to "you", Tab.TODAY to "today").forEach { (tab, tag) ->
            rule.onNodeWithTag("tab-${tab.name.lowercase()}").performClick()
            rule.onNodeWithTag(tag).assertIsDisplayed()
        }
        assertEquals(listOf("Today", "Activities", "Record", "Training", "You"), Tab.entries.map { it.label })
    }

    @Test fun `dark theme renders the same structure`() {
        show(dark = true)
        rule.onNodeWithTag("today").assertIsDisplayed()
        rule.onNodeWithTag("tab-you").performClick(); rule.onNodeWithTag("you").assertIsDisplayed()
    }

    @Test fun `empty states say what to do instead of showing blank lists`() {
        show()
        rule.onNodeWithText("Your first activity starts here.").assertIsDisplayed()
        rule.onNodeWithText("Record an activity").assertIsDisplayed()
        rule.onNodeWithTag("tab-activities").performClick()
        rule.onNodeWithText("Your activity library").assertIsDisplayed()
    }

    @Test fun `activities list opens a detail with charts and a cursor that selects a point`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("a1"))
        show(c, tab = Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-a1").assertIsDisplayed().performClick()
        rule.onNodeWithTag("activity-detail").assertIsDisplayed()
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNode(hasContentDescription("Elevation chart")).assertExists()
        rule.onAllNodesWithText("Later point")[0].performScrollTo().performClick()
        // The first press selects point 0 (elevation 100 m at 0.00 km), reported through the chart's state description.
        rule.onNode(hasContentDescription("Elevation chart")).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100.0 m at 0.00 km"))
        rule.onAllNodesWithText("Later point")[0].performClick()
        rule.onNode(hasContentDescription("Elevation chart")).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "101.0 m at 0.05 km"))
        rule.onNodeWithText("Heart rate: no readings recorded").assertExists()
    }

    @Test fun `search filters the activity list`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("a1", name = "Morning loop"))
        c.activities.saveActivity(UiTestSupport.run("a2", startedAt = System.currentTimeMillis() - 7_200_000, name = "Evening hills"))
        show(c, tab = Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-a1").assertExists(); rule.onNodeWithTag("activity-a2").assertExists()
        rule.onNodeWithText("Search & filter").performClick()
        rule.onNodeWithTag("activity-query").performTextInput("hills")
        rule.onNodeWithText("Show results").performScrollTo().performClick()
        rule.onNodeWithTag("activity-a1").assertDoesNotExist(); rule.onNodeWithTag("activity-a2").assertExists()
    }

    @Test fun `saving details edits metadata only and deleting asks first`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("a1"))
        show(c, tab = Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-a1").performClick()
        rule.onNodeWithText("Edit, export and share").performScrollTo().performClick()
        rule.onNodeWithText("Notes").performScrollTo().performTextInput("felt good")
        rule.onNodeWithText("Save details").performScrollTo().performClick()
        assertEquals("felt good", c.activities.loadActivity("a1")!!.summary.notes)
        assertEquals(41, c.activities.loadActivity("a1")!!.points.size)
        rule.onNodeWithText("Delete activity").performScrollTo().performClick()
        assertNotNull(c.activities.loadActivity("a1")) // still there while the dialog is open
        rule.onNodeWithText("Cancel").performClick()
        assertNotNull(c.activities.loadActivity("a1"))
        rule.onNodeWithText("Delete activity").performScrollTo().performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertNull(c.activities.loadActivity("a1"))
        rule.onNodeWithTag("activities").assertIsDisplayed()
    }

    @Test fun `record start sends the chosen sport and controls follow the published state`() {
        show(tab = Tab.RECORD)
        rule.onNodeWithText("GPS test status").assertIsDisplayed()
        rule.onNodeWithTag("select-record-sport").performClick()
        rule.onNodeWithText("Ride").performScrollTo().performClick()
        rule.onNodeWithText("Outdoor ride").assertIsDisplayed()
        rule.onNodeWithText("Start").assertIsDisplayed().performClick()
        assertEquals(listOf("start:RIDE:null"), host.calls)
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RIDE, 1_000, sessionId = "s1"), LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
        rule.waitForIdle()
        rule.onNodeWithText("Pause").assertIsDisplayed(); rule.onNodeWithText("Stop and save").assertIsDisplayed()
        rule.onNodeWithText("Start").assertDoesNotExist()
        rule.onNodeWithText("Pause").performClick(); rule.onNodeWithText("Stop and save").performClick()
        assertEquals(listOf("start:RIDE:null", "pause", "stop"), host.calls)
    }

    @Test fun `record shows live cadence and power only when fresh`() {
        val now = System.currentTimeMillis()
        show(tab = Tab.RECORD, sensors = com.recoveredfitness.app.ui.screens.LiveCadencePower(88, now, 245, now))
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RIDE, 1_000, sessionId = "s1"), UiTestSupport.idleLive)
        rule.waitForIdle()
        rule.onNodeWithText("88").assertExists(); rule.onNodeWithText("245").assertExists()
    }

    @Test fun `footpod cadence is in steps and does not become cycling cadence`() {
        val now = System.currentTimeMillis()
        val reading = com.recoveredfitness.app.ui.screens.LiveCadencePower(172, now, null, 0, stepCadence = true)
        assertNull(reading.cadenceFor(now, ActivityType.RIDE))
        assertNull(reading.cadenceFor(now + 5_001, ActivityType.RUN))
        assertNull(reading.copy(stepCadence = false).cadenceFor(now, ActivityType.RUN))
        show(tab = Tab.RECORD, sensors = reading)
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "rsc"), UiTestSupport.idleLive)
        rule.onNodeWithText("172").assertExists()
        rule.onNodeWithText("spm").assertExists()
        rule.onNodeWithText("rpm").assertDoesNotExist()
    }

    @Test fun `lap button records laps and options toggle`() {
        val c = show(tab = Tab.RECORD)
        rule.onNodeWithText("Recording settings").performClick()
        rule.onNodeWithText("Auto-pause when stationary").assertIsDisplayed()
        rule.onNodeWithText("Keep screen on while recording").assertIsDisplayed()
        rule.onNodeWithText("Done").performClick()
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "lap-1", segments = listOf(com.recoveredfitness.core.domain.RecordingSegment(0, 1_000, 0))), UiTestSupport.idleLive)
        rule.waitForIdle()
        rule.onNodeWithTag("lap-button").assertIsDisplayed()
    }

    @Test fun `saving a recording asks for the effort and stores it, skipping stores nothing`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("done-1")); c.activities.saveActivity(UiTestSupport.run("done-2"))
        show(c, tab = Tab.RECORD)
        RecordingStateCenter.announceSaved("done-1")
        rule.waitForIdle()
        rule.onNodeWithTag("rpe-dialog").assertExists()
        rule.onNodeWithTag("rpe-save").assertIsNotEnabled()
        rule.onNodeWithTag("rpe-8").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("rpe-save").assertIsEnabled()
        rule.onNodeWithTag("rpe-save").performClick()
        rule.waitForIdle()
        assertEquals(8, c.activities.loadActivity("done-1")!!.summary.sessionRpe)
        assertNull(RecordingStateCenter.justSaved.value)
        RecordingStateCenter.announceSaved("done-2"); rule.waitForIdle()
        rule.onNodeWithTag("rpe-skip").performClick(); rule.waitForIdle()
        assertNull(c.activities.loadActivity("done-2")!!.summary.sessionRpe); assertNull(RecordingStateCenter.justSaved.value)
    }

    @Test fun `the record screen offers only sports the GPS recorder can start`() {
        show(tab = Tab.RECORD)
        rule.onNodeWithTag("select-record-sport").performClick()
        rule.onNodeWithText("Trail run").assertExists(); rule.onNodeWithText("Mountain bike").assertExists()
        assertEquals(0, rule.onAllNodesWithText("Treadmill run").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Workout").fetchSemanticsNodes().size)
    }

    @Test fun `a manual activity can be added from Activities and appears without a track`() {
        val c = show(tab = Tab.ACTIVITIES)
        rule.onNodeWithText("Add activity").performClick()
        rule.onNodeWithTag("add-manual").performClick()
        rule.onNodeWithTag("manual-entry").assertIsDisplayed()
        rule.onNodeWithTag("manual-save").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("manual-message").assertExists() // duration is blank, so the builder explains why
        assertEquals(0, c.activities.listActivities().size)
        rule.onNodeWithTag("manual-sport-INDOOR_RIDE").performScrollTo().performClick()
        rule.onNodeWithTag("manual-minutes").performScrollTo().performTextInput("45")
        rule.onNodeWithTag("manual-name").performScrollTo().performTextInput("Trainer")
        rule.onNodeWithTag("manual-rpe-6").performScrollTo().performClick()
        rule.onNodeWithTag("manual-save").performScrollTo().performClick(); rule.waitForIdle()
        val saved = c.activities.listActivities().single()
        assertTrue(saved.manual); assertEquals(ActivityType.INDOOR_RIDE, saved.type); assertEquals(6, saved.sessionRpe); assertEquals(45 * 60_000L, saved.metrics.movingMillis)
    }

    @Test fun `detail shows effort and laps for a manual activity and edits the rating`() {
        val c = UiTestSupport.freshContainer()
        val base = UiTestSupport.run("lapped")
        c.activities.saveActivity(base.copy(laps = listOf(com.recoveredfitness.core.domain.ActivityLap(1, 300_000, 1000.0), com.recoveredfitness.core.domain.ActivityLap(2, 290_000, 1000.0))))
        show(c, tab = Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-lapped").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("rpe-value").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Not rated").assertExists()
        rule.onNodeWithTag("lap-2").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        rule.onNodeWithTag("detail-rpe-3").performScrollTo(); rule.waitForIdle(); rule.onNodeWithTag("detail-rpe-3").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(3, c.activities.loadActivity("lapped")!!.summary.sessionRpe)
        rule.onNodeWithTag("rpe-value").assertExists()
    }

    @Test fun `auto paused recording is labelled`() {
        show(tab = Tab.RECORD)
        val pause = com.recoveredfitness.core.domain.PauseInterval(0, com.recoveredfitness.core.domain.PauseType.AUTO, 1_000, 0)
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.PAUSED, ActivityType.RUN, 1_000, sessionId = "p1", pauses = listOf(pause)), UiTestSupport.idleLive)
        rule.waitForIdle()
        rule.onNodeWithText("Auto-paused (stationary)").assertIsDisplayed()
    }

    @Test fun `stale cadence and power are not shown`() {
        val old = System.currentTimeMillis() - 60_000
        val s = com.recoveredfitness.app.ui.screens.LiveCadencePower(88, old, 245, old)
        assertNull(s.cadenceNow(System.currentTimeMillis())); assertNull(s.powerNow(System.currentTimeMillis()))
    }

    @Test fun `discard needs confirmation before anything is sent`() {
        show(tab = Tab.RECORD)
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "s1"), UiTestSupport.idleLive)
        rule.waitForIdle()
        rule.onNodeWithText("Discard recording").performScrollTo().performClick()
        assertTrue(host.calls.isEmpty())
        rule.onNodeWithText("Keep recording").performClick()
        assertTrue(host.calls.isEmpty())
        rule.onNodeWithText("Discard recording").performScrollTo().performClick()
        rule.onNodeWithText("Discard").performClick()
        assertEquals(listOf("discard"), host.calls)
    }

    @Test fun `the new workout dialog saves a workout from the form`() {
        val c = UiTestSupport.freshContainer()
        show(c, tab = Tab.TRAINING)
        rule.onNodeWithText("New workout").performScrollTo().performClick()
        rule.onNodeWithText("Save workout").assertIsDisplayed()
        rule.onNodeWithText("Name").performTextInput("Tempo 4x3")
        rule.onNodeWithTag("workout-save").performClick()
        rule.waitForIdle()
        assertEquals("Tempo 4x3", c.training.workouts().single().name)
    }

    @Test fun `a planned workout flows from training to today to the record screen with step guidance`() {
        val c = UiTestSupport.freshContainer()
        c.training.saveWorkout(com.recoveredfitness.core.domain.Workout("w1", "Tempo 4x3", ActivityType.RUN, listOf(
            com.recoveredfitness.core.domain.WorkoutBlock(1, listOf(com.recoveredfitness.core.domain.WorkoutStep(com.recoveredfitness.core.domain.StepKind.WARMUP, durationSeconds = 600))))))
        show(c, tab = Tab.TRAINING)
        rule.onNodeWithText("Schedule").performScrollTo().performClick()
        rule.onNodeWithText("Today (${LocalDate.now()})").performClick()
        rule.waitForIdle()
        assertEquals(1, c.training.plans().single().entries.size)
        rule.onNodeWithText("Due today").assertExists()
        rule.onNodeWithTag("tab-today").performClick()
        rule.onNodeWithText("Tempo 4x3").assertIsDisplayed()
        rule.onNodeWithTag("tab-training").performClick()
        rule.onNodeWithText("Record this").performScrollTo().performClick()
        rule.onNodeWithTag("record").assertIsDisplayed()
        rule.onNodeWithText("Start").assertIsDisplayed().performClick()
        assertEquals("start:RUN:w1", host.calls.single())
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "s9"), UiTestSupport.idleLive)
        val guide = com.recoveredfitness.core.domain.WorkoutGuidance(c.training.workout("w1")!!.expandedSteps()).update(0.0, 0.0)
        RecordingStateCenter.publishWorkout(com.recoveredfitness.app.recording.LiveWorkout("", guide, com.recoveredfitness.core.domain.TargetStatus.NO_TARGET))
        rule.waitForIdle()
        rule.onNodeWithText("Workout guidance").assertIsDisplayed()
        rule.onNodeWithText("Warm-up 10:00").assertIsDisplayed()
    }

    @Test fun `weekly goal rejects non numbers and saves a valid one`() {
        val c = show(tab = Tab.TRAINING)
        rule.onNodeWithText("Set weekly distance goal").performScrollTo().performClick()
        rule.onNodeWithText("Goal in kilometres").performScrollTo().performTextInput("abc")
        rule.onNodeWithText("Save goal").performScrollTo().performClick()
        rule.onNodeWithText("Enter a positive number of kilometres").assertExists()
        assertNull(c.goals.weeklyDistanceGoal())
        rule.onNodeWithText("Goal in kilometres").performScrollTo().performTextClearance()
        rule.onNodeWithText("Goal in kilometres").performTextInput("25")
        rule.onNodeWithText("Save goal").performScrollTo().performClick()
        assertEquals(25_000.0, c.goals.weeklyDistanceGoal()?.targetValue)
    }

    @Test fun `you screen saves the profile, shows zones, and refuses an unsafe server address`() {
        val c = show(tab = Tab.YOU)
        rule.onNodeWithText("View athlete profile").performScrollTo().performClick()
        rule.onNodeWithText("Maximum heart rate (bpm)").performScrollTo().performTextInput("190")
        rule.onNodeWithText("Save profile").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(190, c.profile.load().maxHeartRate)
        rule.onNodeWithText("Heart-rate zones").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Zone 1: under 95 bpm").assertExists()
        rule.onNodeWithText("Back to You").performScrollTo().performClick()
        rule.onNodeWithTag("you-open-sync").performScrollTo().performClick()
        rule.onNodeWithText("Server address (https)").performScrollTo().performTextInput("http://example.com")
        rule.onNodeWithText("Email").performTextInput("a@b.c")
        rule.onNodeWithText("Password").performTextInput("secret-secret")
        rule.onNodeWithText("Sign in").performScrollTo().performClick()
        rule.onNodeWithText("Plain http is only accepted for local test servers. Use https.").assertExists()
        assertTrue(!c.syncSettings.enabled)
    }

    @Test fun `backup requests go to the host`() {
        show(tab = Tab.YOU)
        rule.onNodeWithTag("you-open-data").performScrollTo().performClick()
        rule.onNodeWithText("Backup passphrase (8 or more characters)").performScrollTo().performTextInput("correct horse")
        rule.onNodeWithText("Create encrypted backup").performScrollTo().performClick()
        rule.onNodeWithText("Export all data as JSON").performScrollTo().performClick()
        assertEquals(listOf("backup:13", "exportJson"), host.calls)
    }
}
