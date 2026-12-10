package com.recoveredfitness.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.recoveredfitness.app.ui.AppActivity
import org.junit.Rule
import org.junit.Test

/** Compiled with the project; it runs only on a device or emulator, and none was available when it was written. */
class ShellInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<AppActivity>()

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
                rule.waitForIdle()
                val directory = instrumentation.targetContext.filesDir.resolve("acceptance").apply { mkdirs() }
                val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                try {
                    directory.resolve("$tab$suffix.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { image.recycle() }
            }
        }
    }
}
