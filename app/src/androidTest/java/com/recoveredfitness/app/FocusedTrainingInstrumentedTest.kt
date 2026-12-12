package com.recoveredfitness.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.recoveredfitness.app.ui.AppActivity
import org.junit.Rule
import org.junit.Test

class FocusedTrainingInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<AppActivity>()

    @Test fun createsAndSchedulesWorkoutAndOpensTrainingAndYouTools() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as RecoveredFitnessApplication
        rule.onNodeWithTag("tab-training").performClick()
        rule.onNodeWithText("New workout").performScrollTo().performClick()
        rule.onNodeWithText("Name").performTextInput("Interval practice")
        capture("workout-editor")
        rule.onNodeWithTag("workout-save").performClick()
        rule.waitUntil(10_000) { app.container.training.workouts().any { it.name == "Interval practice" } }
        rule.onNodeWithText("Schedule").performScrollTo().performClick()
        rule.onNodeWithText("Today (${java.time.LocalDate.now()})").performClick()
        rule.waitUntil(10_000) { app.container.training.plans().any { it.entries.isNotEmpty() } }
        rule.onNodeWithTag("tab-today").performClick()
        rule.onNodeWithText("View workout").performScrollTo().performClick()
        rule.onNodeWithText("Repeat 4 times").assertIsDisplayed()
        capture("workout-preview")
        rule.onNodeWithText("Start workout").performClick()
        rule.onNodeWithTag("record-start").assertIsDisplayed()
        capture("record-workout-ready")
        rule.onNodeWithTag("tab-training").performClick()
        rule.onNodeWithTag("plan-month-toggle").performScrollTo().performClick()
        capture("training-calendar")
        rule.onNodeWithTag("open-insights").performScrollTo().performClick()
        rule.onNodeWithTag("insights").assertIsDisplayed()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("totals").fetchSemanticsNodes().isNotEmpty() }
        capture("insights")
        rule.onNodeWithText("Back to training").performClick()
        rule.onNodeWithTag("tab-you").performClick()
        rule.onNodeWithText("View athlete profile").performScrollTo().performClick()
        capture("athlete-profile")
        rule.onNodeWithText("Back to You").performClick()
        rule.onNodeWithTag("you-open-connections").performScrollTo().performClick()
        capture("devices-routes")
        rule.onNodeWithTag("tool-sensors").performScrollTo().performClick()
        rule.onNodeWithTag("sensors").assertIsDisplayed()
        capture("sensors")
        rule.onNodeWithText("Back to You").performClick()
        rule.onNodeWithText("Back to You").performClick()
        rule.onNodeWithTag("you-open-privacy").performScrollTo().performClick()
        capture("privacy")
        rule.onNodeWithText("Back to You").performClick()
        rule.onNodeWithTag("you-open-sync").performScrollTo().performClick()
        capture("account-sync")
        rule.onNodeWithText("Back to You").performClick()
        rule.onNodeWithTag("you-open-data").performScrollTo().performClick()
        capture("files-backups")
        rule.onNodeWithTag("tool-import").performScrollTo().performClick()
        rule.onNodeWithTag("import").assertIsDisplayed()
        capture("import")
    }

    private fun capture(name: String) {
        rule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
        rule.awaitCaptureFrame(instrumentation)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            directory.resolve("$name.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
    }
}
