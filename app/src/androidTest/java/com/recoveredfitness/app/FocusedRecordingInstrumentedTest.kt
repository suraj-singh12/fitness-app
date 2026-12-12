package com.recoveredfitness.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.ui.AppActivity
import com.recoveredfitness.core.recording.RecordingState
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** The hosted runner provides repeatable emulator GPS fixes on a fresh installation. */
class FocusedRecordingInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<AppActivity>()

    @Test fun recordsPausesResumesAndSavesWithOneSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("emulatedLocation") == "true")
        rule.onNodeWithTag("tab-record").performClick()
        rule.onNodeWithTag("select-record-sport").performClick()
        capture("sport-picker")
        rule.onNodeWithText("Ride").performScrollTo().performClick()
        rule.onNodeWithText("Outdoor ride").assertIsDisplayed()
        rule.onNodeWithText("Recording settings").performClick()
        rule.onNodeWithText("Keep screen on while recording").assertIsDisplayed()
        capture("record-preferences")
        rule.onNodeWithText("Done").assertIsDisplayed().performClick()
        rule.onNodeWithTag("record-start").assertIsDisplayed().performClick()
        rule.waitUntil(20_000) { RecordingStateCenter.snapshot.value.state == RecordingState.RECORDING }
        val id = checkNotNull(RecordingStateCenter.snapshot.value.sessionId)
        rule.onNodeWithTag("tab-today").assertDoesNotExist()
        rule.waitUntil(30_000) { RecordingStateCenter.live.value.acceptedCount >= 6 }
        capture("recording")
        rule.onNodeWithText("Map").performClick()
        rule.onNodeWithTag("record-map").assertIsDisplayed()
        capture("recording-map", routeTag = "record-map")
        rule.onNodeWithText("Statistics").performClick()
        rule.onNodeWithTag("lap-button").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.laps.value.isNotEmpty() }
        rule.onNodeWithText("Pause").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.snapshot.value.state == RecordingState.PAUSED }
        capture("paused")
        rule.onNodeWithText("Resume").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.snapshot.value.state == RecordingState.RECORDING }
        check(RecordingStateCenter.snapshot.value.sessionId == id)
        rule.onNodeWithText("Stop and save").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("rpe-skip").fetchSemanticsNodes().isNotEmpty() }
        capture("post-activity-effort")
        rule.onNodeWithTag("rpe-skip").performClick()
        rule.onNodeWithTag("activity-detail").assertIsDisplayed()
        rule.onNodeWithText("Saved on this device").assertIsDisplayed()
        val app = instrumentation.targetContext.applicationContext as RecoveredFitnessApplication
        val activity = checkNotNull(app.container.activities.loadActivity(id))
        check(activity.laps.size == 1)
        val active = activity.timing.segments.sumOf { checkNotNull(it.activeMillis) }
        val elapsed = active + activity.timing.pauses.sumOf { checkNotNull(it.durationMillis) }
        rule.onNodeWithContentDescription("Active time ${com.recoveredfitness.app.ui.Fmt.duration(active)}").assertIsDisplayed()
        rule.onNodeWithContentDescription("Elapsed time ${com.recoveredfitness.app.ui.Fmt.duration(elapsed)}").assertIsDisplayed()
        capture("activity-detail", routeTag = "route-map")
        rule.onNodeWithText("Full analysis").performScrollTo().performClick()
        rule.onNodeWithText("Charts").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Speed chart").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Later point")[0].performScrollTo().performClick()
        rule.onNodeWithText("Show selected point on route").assertExists()
        capture("performance-chart")
        rule.onNodeWithText("Edit, export and share").performScrollTo().performClick()
        rule.onNodeWithTag("export-all").performScrollTo().assertIsDisplayed()
        capture("export-options")
        rule.onNodeWithTag("export-all").performClick()
        val exports = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "exports")
        rule.waitUntil(10_000) { listOf("gpx", "tcx", "fit").all { exports.resolve("activity-$id.$it").length() > 0L } }
        rule.onNodeWithText("Back to activities").performScrollTo().performClick()
        rule.onNodeWithTag("activity-$id").assertIsDisplayed()
        capture("activities-populated")
        rule.onNodeWithText("Search & filter").performClick()
        rule.onNodeWithText("Run").performScrollTo().performClick()
        capture("history-filters")
        rule.onNodeWithText("Show results").performScrollTo().performClick()
        rule.onNodeWithText("No matching activities").assertIsDisplayed()
        capture("filtered-empty")
        rule.onNodeWithText("Clear filters").performClick()
        rule.onNodeWithTag("activity-$id").assertIsDisplayed()
        rule.onNodeWithText("Search & filter").performClick()
        rule.onNodeWithText("Show results").performScrollTo().performClick()
        rule.onNodeWithTag("tab-today").performClick()
        rule.onNodeWithText("Last 7 days").performScrollTo().assertIsDisplayed()
        capture("today-populated")
        rule.onNodeWithTag("tab-activities").performClick()
        rule.onNodeWithText("Add activity").performClick()
        capture("add-activity")
        rule.onNodeWithTag("add-manual").performClick()
        rule.onNodeWithTag("manual-entry").assertIsDisplayed()
        capture("manual-entry")
        rule.onNodeWithTag("manual-minutes").performScrollTo().performTextInput("30")
        rule.onNodeWithTag("manual-save").performScrollTo().performClick()
        rule.waitUntil(10_000) { app.container.activities.listActivities().any { it.manual } }
    }

    @Test fun pauseBeforeProcessStop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("recoveryPhase") == "before")
        rule.onNodeWithTag("tab-record").performClick()
        rule.onNodeWithTag("record-start").performClick()
        rule.waitUntil(30_000) { RecordingStateCenter.live.value.acceptedCount >= 4 }
        // Stop and restore the same activity. Starting a second AppActivity leaves
        // ActivityScenario tracking a different lifecycle during teardown.
        val scenario = rule.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        check(scenario.state == Lifecycle.State.CREATED)
        val countBeforeBackground = RecordingStateCenter.live.value.acceptedCount
        rule.waitUntil(15_000) { RecordingStateCenter.live.value.acceptedCount >= countBeforeBackground + 2 }
        check(scenario.state == Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Pause").assertIsDisplayed()
        rule.onNodeWithTag("lap-button").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.laps.value.size == 1 }
        rule.onNodeWithText("Pause").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.snapshot.value.state == RecordingState.PAUSED }
        val id = checkNotNull(RecordingStateCenter.snapshot.value.sessionId)
        instrumentation.targetContext.filesDir.resolve("interrupted-test-session").writeText("$id\n${android.os.Process.myPid()}")
    }

    @Test fun recoverAfterProcessStop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("recoveryPhase") == "after")
        val (id, previousPid) = instrumentation.targetContext.filesDir.resolve("interrupted-test-session").readLines()
        check(android.os.Process.myPid() != previousPid.toInt())
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Open interrupted recording").fetchSemanticsNodes().isNotEmpty() }
        capture("recovery-today")
        rule.onNodeWithText("Open interrupted recording").performClick()
        rule.onNodeWithText("Recover recording").assertIsDisplayed()
        capture("interrupted-recording")
        rule.onNodeWithText("Recover recording").performClick()
        rule.waitUntil(10_000) { RecordingStateCenter.snapshot.value.interruptionRecoverable }
        val snapshot = RecordingStateCenter.snapshot.value
        check(snapshot.state == RecordingState.PAUSED && snapshot.sessionId == id)
        check(snapshot.pauses.last().type == com.recoveredfitness.core.domain.PauseType.MANUAL)
        check(RecordingStateCenter.laps.value.size == 1)
        rule.onNodeWithText("Resume").assertIsDisplayed()
        capture("recovered-pause")
        rule.onNodeWithText("Resume").performClick()
        rule.waitUntil(5_000) { RecordingStateCenter.snapshot.value.state == RecordingState.RECORDING }
        rule.onNodeWithText("Stop and save").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("rpe-skip").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("rpe-skip").performClick()
        val app = instrumentation.targetContext.applicationContext as RecoveredFitnessApplication
        val saved = checkNotNull(app.container.activities.loadActivity(id))
        check(saved.laps.size == 1 && saved.points.size >= 4)
    }

    private fun capture(name: String, routeTag: String? = null) {
        rule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
        val route = routeTag?.let { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        rule.awaitCaptureFrame(instrumentation)
        // A dismissed platform dialog can still be fading over the composed detail.
        // Read screen pixels after the route is actually painted, retaining the same ink check.
        rule.waitUntil(5_000) {
            val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                val visible = route == null || run {
                    val xStart = (route.left.toInt() + 12).coerceAtLeast(0)
                    val xEnd = (route.right.toInt() - 12).coerceAtMost(image.width)
                    val yStart = (route.top.toInt() + 38).coerceAtLeast(0)
                    val yEnd = (route.bottom.toInt() - 38).coerceAtMost(image.height)
                    (xStart until xEnd step 2).any { x ->
                        (yStart until yEnd step 2).any { y -> image.getPixel(x, y) == Color.rgb(7, 83, 60) }
                    }
                }
                if (visible) directory.resolve("$name.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                visible
            } finally { image.recycle() }
        }
    }
}
