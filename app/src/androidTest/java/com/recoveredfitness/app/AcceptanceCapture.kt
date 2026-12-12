package com.recoveredfitness.app

import android.app.Instrumentation
import android.os.SystemClock
import androidx.compose.ui.test.junit4.ComposeTestRule

/** Compose can report idle while Android is still presenting a dialog or the previous surface. */
internal fun ComposeTestRule.awaitCaptureFrame(instrumentation: Instrumentation) {
    waitForIdle()
    instrumentation.waitForIdleSync()
    // Give the system compositor time to finish its cross-fade. Only evidence
    // capture is paced here. Test assertions still use the actual UI state.
    SystemClock.sleep(650)
    waitForIdle()
    instrumentation.waitForIdleSync()
}
