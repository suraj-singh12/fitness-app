package com.recoveredfitness.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.recording.LiveRecording
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sync.SyncScheduler
import com.recoveredfitness.app.ui.screens.RecordActions
import com.recoveredfitness.app.ui.screens.YouHost
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.sync.TokenStore
import kotlinx.coroutines.Dispatchers

class MemoryTokens : TokenStore { override var accessToken: String? = null; override var refreshToken: String? = null }

/** Records what the UI asked the host to do. Nothing here starts a service or opens a picker. */
class FakeHost : ShellHost {
    val calls = mutableListOf<String>()
    override fun exportActivity(id: String): String? { calls += "export:$id"; return "Exported test files" }
    override fun start(type: ActivityType, workoutId: String?) { calls += "start:$type:$workoutId" }
    override fun pause() { calls += "pause" }
    override fun resume() { calls += "resume" }
    override fun stop() { calls += "stop" }
    override fun discardConfirmed() { calls += "discard" }
    override fun gpsStatus() = "GPS test status"
    override fun cue(cue: com.recoveredfitness.core.domain.Cue) { calls += "cue:${cue.kind}" }
    override fun exportJson() { calls += "exportJson" }
    override fun backup(passphrase: CharArray) { calls += "backup:${passphrase.size}" }
    override fun restore(passphrase: CharArray) { calls += "restore:${passphrase.size}" }
    override fun openClassicTools() { calls += "classic" }
}

object UiTestSupport {
    fun freshContainer(tokens: MemoryTokens = MemoryTokens()): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("recovered-fitness.db")
        context.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("privacy", Context.MODE_PRIVATE).edit().clear().commit()
        RecordingStateCenter.publish(RecordingSnapshot(com.recoveredfitness.core.recording.RecordingState.IDLE), idleLive)
        return AppContainer(context, RecoveredFitnessDatabase(context), tokens, SyncScheduler { }, Dispatchers.Unconfined)
    }

    val idleLive = LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0)

    /** A 2 km straight run north with altitude rising 40 m, one point every 10 s (about 3.6 m/s). */
    fun run(id: String, startedAt: Long = System.currentTimeMillis() - 3_600_000, name: String? = "Test run"): RecordedActivity {
        val points = (0..40).map { GeoPoint(startedAt + it * 10_000L, 51.5 + it * 0.00045, -0.1, 100.0 + it, 5f, null) }
        val metrics = ActivityMetrics(400_000, 400_000, 1_800.0, 40.0, 0.0, 4.5, 4.5, 5.0, 400_000)
        return RecordedActivity(ActivitySummary(id, ActivityType.RUN, startedAt, startedAt + 400_000, metrics, emptyList(), name), points)
    }
}
