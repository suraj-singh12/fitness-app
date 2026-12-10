package com.recoveredfitness.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        rule.onNodeWithTag("record-start").assertIsDisplayed().performClick()
        rule.waitUntil(20_000) { RecordingStateCenter.snapshot.value.state == RecordingState.RECORDING }
        val id = checkNotNull(RecordingStateCenter.snapshot.value.sessionId)
        rule.onNodeWithTag("tab-today").assertDoesNotExist()
        rule.waitUntil(30_000) { RecordingStateCenter.live.value.acceptedCount >= 3 }
        capture("recording")
        rule.onNodeWithText("Map").performClick()
        rule.onNodeWithTag("record-map").assertIsDisplayed()
        capture("recording-map")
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
        rule.onNodeWithTag("rpe-skip").performClick()
        rule.onNodeWithTag("activity-detail").assertIsDisplayed()
        rule.onNodeWithText("Saved on this device").assertIsDisplayed()
        capture("activity-detail")
        val app = instrumentation.targetContext.applicationContext as RecoveredFitnessApplication
        check(app.container.activities.loadActivity(id)?.laps?.size == 1)
    }

    private fun capture(name: String) {
        rule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            directory.resolve("$name.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
    }
}
