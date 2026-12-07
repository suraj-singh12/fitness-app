package com.recoveredfitness.app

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
        listOf("activities", "record", "training", "you", "today").forEach { tab ->
            rule.onNodeWithTag("tab-$tab").performClick()
            rule.onNodeWithTag(tab).assertIsDisplayed()
        }
    }
}
