package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingEvent
import com.recoveredfitness.core.recording.RecordingStateMachine
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingPersistenceBenchmarkTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `incremental persistence benchmark appends one thousand samples`() {
        val database = RecoveredFitnessDatabase(context)
        val store = RecordingCheckpointStore(database)
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 0))
        val elapsed = measureTimeMillis {
            repeat(1_000) { i ->
                val point = GeoPoint(i * 1_000L, 51.5 + i * 0.000001, 0.0)
                machine.transition(RecordingEvent.Sample(point))
                store.appendSample(machine.snapshot, point)
            }
        }
        val restored = store.load()
        assertEquals(1_000, restored!!.points.size)
        println("benchmark=incremental-persistence samples=1000 elapsedMs=$elapsed restored=1000")
        database.close()
    }
}
