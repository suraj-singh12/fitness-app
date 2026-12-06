package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingCheckpointStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `incremental checkpoint saves state appends samples and restores them in order`() {
        val database = RecoveredFitnessDatabase(context)
        val store = RecordingCheckpointStore(database)
        val initial = RecordingSnapshot(
            state = RecordingState.RECORDING,
            activityType = ActivityType.RUN,
            startedAtMillis = 1_000,
            sessionId = "session-a"
        )
        val withOne = initial.copy(points = listOf(GeoPoint(2_000, 51.5, 0.0)))
        store.save(withOne)
        store.appendSample(withOne, withOne.points.last())
        val withTwo = withOne.copy(points = withOne.points + GeoPoint(3_000, 51.5001, 0.0, altitudeMeters = 100.0))
        store.appendSample(withTwo, withTwo.points.last())
        val restored = store.load()
        assertNotNull(restored)
        assertEquals("session-a", restored!!.sessionId)
        assertEquals(2, restored.points.size)
        assertEquals(100.0, restored.points[1].altitudeMeters!!, 0.001)
        assertEquals(true, restored.interruptionRecoverable)
        database.close()
    }

    @Test
    fun `clear removes only the target recording session`() {
        val database = RecoveredFitnessDatabase(context)
        val store = RecordingCheckpointStore(database)
        val snapshot = RecordingSnapshot(RecordingState.PAUSED, ActivityType.RIDE, 1_000, sessionId = "session-b")
        store.save(snapshot)
        store.clear("session-b")
        assertNull(store.load())
        database.close()
    }
}
