package com.recoveredfitness.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.recoveredfitness.app.ui.AppActivity
import org.junit.Rule
import org.junit.Test

/** Exercises the installed Android app at each configured screen size. */
class ShellInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<AppActivity>()

    @Test fun locationUnavailable() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val reason = InstrumentationRegistry.getArguments().getString("locationCase")
        org.junit.Assume.assumeTrue(reason in listOf("permission", "provider"))
        rule.onNodeWithTag("tab-record").performClick()
        rule.onNodeWithText("Location needed").assertIsDisplayed()
        val message = if (reason == "permission") "Allow precise location to record a route." else "Turn on location to record outdoors."
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithTag("record-start").assertIsDisplayed()
        rule.awaitCaptureFrame(instrumentation)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
        try {
            directory.resolve("location-$reason.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
    }

    @Test fun fiveTabsOpen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val options = InstrumentationRegistry.getArguments()
        val capture = options.getString("captureAcceptance") == "true"
        val suffix = options.getString("captureSuffix").orEmpty()
        listOf("today", "activities", "record", "training", "you").forEach { tab ->
            rule.onNodeWithTag("tab-$tab").performClick()
            rule.onNodeWithTag(tab).assertIsDisplayed()
            if (tab == "record") rule.onNodeWithTag("record-start").assertIsDisplayed()
            if (capture) {
                rule.awaitCaptureFrame(instrumentation)
                val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
                val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                try {
                    directory.resolve("$tab$suffix.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { image.recycle() }
            }
        }
    }
}
