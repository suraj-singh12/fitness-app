package com.recoveredfitness.app.recording

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.app.data.RecoveryResult
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ordering under concurrency and fault injection for the controller driven the way the service drives it: only from the persistence worker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingPersistenceFaultTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var db: RecoveredFitnessDatabase
    private lateinit var clock: FakeClock
    private val notices = CopyOnWriteArrayList<String>()
    private val worker = RecordingWorker(maxPendingSamples = 100_000)

    @Before fun setUp() {
        context.deleteDatabase("recovered-fitness.db")
        db = RecoveredFitnessDatabase(context)
        clock = FakeClock()
        notices.clear()
    }

    private fun controller(fault: () -> Unit = {}) = RecordingController(
        RecordingCheckpointStore(db, { clock.wall }), ActivityStore(db), RecoveryDiagnosticsStore(db), clock,
        publisher = { _, _ -> }, notifier = { notices += it }, beforeFinalizeCommit = fault, savedAnnouncer = {}
    )

    private fun point(i: Int) = GeoPoint(1_700_000_000_000 + i * 2_000L, 51.5 + i * 0.00002, 0.0, horizontalAccuracyMeters = 5f)
    private fun count(table: String) = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun `stop in the middle of a concurrent sample burst saves exactly the samples queued before it`() {
        val c = controller()
        worker.call { c.start(ActivityType.RUN) }
        val accepted = AtomicInteger()
        var outcome: StopOutcome? = null
        val firstHalfQueued = java.util.concurrent.CountDownLatch(1)
        val stopQueued = java.util.concurrent.CountDownLatch(1)
        val producer = Thread {
            for (i in 0 until 200) worker.sample { clock.advance(1_000); if (c.onSample(point(i))) accepted.incrementAndGet() }
            firstHalfQueued.countDown()
            stopQueued.await()
            for (i in 200 until 400) worker.sample { clock.advance(1_000); if (c.onSample(point(i))) accepted.incrementAndGet() }
        }
        producer.start()
        // The stop command is queued from a different thread than the producer, between the two halves of the burst.
        firstHalfQueued.await()
        worker.command { outcome = c.stop() }
        stopQueued.countDown()
        producer.join()
        assertTrue(worker.awaitIdle())
        val saved = outcome as StopOutcome.Saved
        val activityPoints = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM activity_points WHERE activity_id=?", arrayOf(saved.activityId)).use { it.moveToFirst(); it.getInt(0) }
        assertEquals("the 200 samples queued before stop were accepted and the 200 after it were dropped", 200, accepted.get())
        assertTrue("saved track holds every sample accepted before stop (some may be filtered by quality rules): $activityPoints vs ${accepted.get()}", activityPoints <= accepted.get() && activityPoints > 0)
        assertEquals("checkpoint rows were removed with the session", 0, count("recording_samples"))
        assertEquals(0, count("recording_sessions"))
        assertEquals(1, count("activities"))
        assertEquals(RecordingState.STOPPED, c.snapshot.state)
    }

    @Test
    fun `samples reach the checkpoint in submission order with contiguous sequences`() {
        val c = controller()
        worker.call { c.start(ActivityType.RUN) }
        val producers = (0 until 4).map { p -> Thread { for (i in 0 until 100) worker.sample { clock.advance(10); c.onSample(point(p * 1000 + i)) } } }
        producers.forEach { it.start() }; producers.forEach { it.join() }
        assertTrue(worker.awaitIdle())
        val rows = db.readableDatabase.rawQuery("SELECT sequence, latitude FROM recording_samples ORDER BY sequence", null).use { c2 ->
            generateSequence { if (c2.moveToNext()) c2.getInt(0) to c2.getDouble(1) else null }.toList()
        }
        assertEquals((0 until 400).toList(), rows.map { it.first })
        // The in-memory track and the durable track hold the same samples in the same order.
        assertEquals(c.snapshot.points.map { it.latitudeDegrees }, rows.map { it.second })
    }

    @Test
    fun `crash between checkpoint and finalize loses nothing and recovery then finalizes once`() {
        val first = controller(fault = { throw ProcessDeath() })
        worker.call { first.start(ActivityType.RUN) }
        for (i in 0 until 20) worker.sample { clock.advance(2_000); first.onSample(point(i)) }
        // The finalization transaction dies after the activity rows were written but before commit (an Error is not caught by stop()).
        worker.command { first.stop() }
        assertTrue(worker.awaitIdle())
        assertEquals("the uncommitted activity was rolled back", 0, count("activities"))
        assertEquals(20, count("recording_samples"))
        assertEquals(1, count("recording_sessions"))
        // New process: a new controller and worker recover the recording and finish it.
        val secondWorker = RecordingWorker()
        clock.advance(30_000)
        val second = controller()
        val result = secondWorker.call { second.recover() }
        assertTrue(result is RecoveryResult.Recovered)
        assertEquals(20, second.snapshot.points.size)
        assertEquals(1, second.snapshot.discontinuities.size)
        val outcome = secondWorker.call { second.stop() }
        assertTrue(outcome is StopOutcome.Saved)
        assertEquals(1, count("activities"))
        assertEquals(0, count("recording_sessions"))
        assertEquals(0, count("recording_samples"))
    }

    @Test
    fun `finalization failure keeps the recording usable and a retry is idempotent`() {
        var fail = true
        val c = controller(fault = { if (fail) throw java.io.IOException("disk full") })
        worker.call { c.start(ActivityType.RUN) }
        for (i in 0 until 10) worker.sample { clock.advance(2_000); c.onSample(point(i)) }
        val failed = worker.call { c.stop() }
        assertTrue(failed is StopOutcome.Failed)
        assertEquals(0, count("activities"))
        assertTrue(c.isActive)
        // Samples keep flowing after the failed stop and keep their order.
        worker.sample { clock.advance(2_000); c.onSample(point(10)) }
        assertTrue(worker.awaitIdle())
        assertEquals(11, count("recording_samples"))
        fail = false
        val saved = worker.call { c.stop() }
        assertTrue(saved is StopOutcome.Saved)
        val again = worker.call { c.stop() }
        assertTrue("a second stop does nothing", again is StopOutcome.NotSaved)
        assertEquals(1, count("activities"))
    }

    @Test
    fun `a failed sample write is reported, keeps its place in memory and does not block later samples`() {
        val c = controller()
        worker.call { c.start(ActivityType.RUN) }
        db.writableDatabase.execSQL("CREATE TRIGGER fail_seq2 BEFORE INSERT ON recording_samples WHEN NEW.sequence = 2 BEGIN SELECT RAISE(ABORT, 'disk full'); END")
        val results = CopyOnWriteArrayList<Boolean>()
        for (i in 0 until 5) worker.sample { clock.advance(2_000); results += c.onSample(point(i)) }
        assertTrue(worker.awaitIdle())
        assertEquals(listOf(true, true, false, true, true), results.toList())
        assertEquals(1, notices.count { it.contains("could not be saved") })
        assertEquals(5, c.snapshot.points.size)
        assertEquals(listOf(0, 1, 3, 4), db.readableDatabase.rawQuery("SELECT sequence FROM recording_samples ORDER BY sequence", null).use { q -> generateSequence { if (q.moveToNext()) q.getInt(0) else null }.toList() })
    }

    @Test
    fun `discard on the worker removes the checkpoint and later samples are dropped`() {
        val c = controller()
        worker.call { c.start(ActivityType.RUN) }
        for (i in 0 until 3) worker.sample { clock.advance(2_000); c.onSample(point(i)) }
        worker.command { c.discard(confirmed = true) }
        val late = CopyOnWriteArrayList<Boolean>()
        worker.sample { late += c.onSample(point(9)) }
        assertTrue(worker.awaitIdle())
        assertEquals(listOf(false), late.toList())
        assertEquals(0, count("recording_samples"))
        assertFalse(c.isActive)
    }

    private class ProcessDeath : Error("simulated process death during finalization")
}
