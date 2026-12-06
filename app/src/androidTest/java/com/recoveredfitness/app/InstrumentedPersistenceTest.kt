package com.recoveredfitness.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstrumentedPersistenceTest {
    @Test
    fun incrementalRecordingCheckpointRoundTripsOnAndroidRuntime() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase("recovered-fitness.db")
        val database = RecoveredFitnessDatabase(context)
        val store = RecordingCheckpointStore(database)
        val point = GeoPoint(2_000, 51.5, 0.0)
        val snapshot = RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, points = listOf(point), sessionId = "instrumented-session")
        store.save(snapshot)
        store.appendSample(snapshot, point)
        val restored = store.load()
        assertNotNull(restored)
        assertEquals("instrumented-session", restored!!.sessionId)
        assertEquals(1, restored.points.size)
        database.close()
    }
}
