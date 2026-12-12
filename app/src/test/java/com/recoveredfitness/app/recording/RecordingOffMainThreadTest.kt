package com.recoveredfitness.app.recording

import android.Manifest
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.app.data.RecoveryResult
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * OI-148. The Robolectric main thread is the test thread. [RecoveredFitnessDatabase.accessObserver] records every database handle request made
 * on it, so these tests fail if a checkpoint, pause row, finalization or recovery runs on the main thread again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingOffMainThreadTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val mainAccesses = CopyOnWriteArrayList<String>()
    private lateinit var clock: FakeClock

    private fun onMain() = Thread.currentThread() === Looper.getMainLooper().thread

    @Before fun setUp() {
        context.deleteDatabase("recovered-fitness.db")
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE))
        RecordingStateCenter.consumeNotices()
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(context.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        clock = FakeClock()
        mainAccesses.clear()
        RecoveredFitnessDatabase.accessObserver = { write -> if (onMain()) mainAccesses += (if (write) "write" else "read") + " on " + Thread.currentThread().name }
    }

    @After fun tearDown() { RecoveredFitnessDatabase.accessObserver = null }

    private fun RecordingService.settle() = awaitIdleForTest { shadowOf(Looper.getMainLooper()).idle() }

    private fun fix(i: Int, now: Long) = Location("gps").apply {
        latitude = 51.5 + i * 0.00001; longitude = 0.0; time = now - (12 - i) * 500L; accuracy = 5f; speed = 3f
    }

    private fun countRows(table: String): Int {
        val saved = RecoveredFitnessDatabase.accessObserver
        RecoveredFitnessDatabase.accessObserver = null
        try {
            val db = RecoveredFitnessDatabase(context)
            return db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }.also { db.close() }
        } finally { RecoveredFitnessDatabase.accessObserver = saved }
    }

    @Test
    fun `start, samples, pause, resume and stop never touch the database on the main thread`() {
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(Intent(RecordingService.ACTION_START).putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, "RUN"), 0, 1)
        service.settle()
        assertEquals(RecordingState.RECORDING, RecordingStateCenter.snapshot.value.state)
        val now = System.currentTimeMillis()
        for (i in 0 until 12) service.onLocationChanged(fix(i, now))
        service.onStartCommand(Intent(RecordingService.ACTION_PAUSE), 0, 2); service.settle()
        service.onStartCommand(Intent(RecordingService.ACTION_RESUME), 0, 3); service.settle()
        service.settle()
        assertEquals(12, RecordingStateCenter.snapshot.value.points.size)
        assertEquals(12, countRows("recording_samples"))
        service.onStartCommand(Intent(RecordingService.ACTION_STOP), 0, 4)
        service.settle()
        assertEquals("no database handle was requested on the main thread", emptyList<String>(), mainAccesses.toList())
        assertEquals("the activity was saved by the worker", 1, countRows("activities"))
        assertEquals("finalization removed the checkpoint", 0, countRows("recording_sessions"))
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNotNull(RecordingStateCenter.justSaved.value)
    }

    @Test
    fun `onLocationChanged returns before the sample is written`() {
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(Intent(RecordingService.ACTION_START), 0, 1); service.settle()
        val gate = CountDownLatch(1)
        // Block the worker: a main-thread write would never get here, a worker write waits behind the gate.
        val field = RecordingService::class.java.getDeclaredField("worker").apply { isAccessible = true }
        val worker = field.get(service) as RecordingWorker
        worker.command { gate.await(10, TimeUnit.SECONDS) }
        val before = countRows("recording_samples")
        service.onLocationChanged(fix(0, System.currentTimeMillis()))
        assertEquals("the callback returned and nothing is persisted yet", before, countRows("recording_samples"))
        gate.countDown()
        service.settle()
        assertEquals(before + 1, countRows("recording_samples"))
        assertEquals(emptyList<String>(), mainAccesses.toList())
    }

    @Test
    fun `stop keeps the service foreground until finalization has finished`() {
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(Intent(RecordingService.ACTION_START), 0, 1); service.settle()
        val now = System.currentTimeMillis()
        for (i in 0 until 12) service.onLocationChanged(fix(i, now))
        service.settle()
        val worker = RecordingService::class.java.getDeclaredField("worker").apply { isAccessible = true }.get(service) as RecordingWorker
        val gate = CountDownLatch(1)
        worker.command { gate.await(10, TimeUnit.SECONDS) }
        service.onStartCommand(Intent(RecordingService.ACTION_STOP), 0, 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("finalization has not run, so the service has not stopped", shadowOf(service).isStoppedBySelf)
        assertEquals(0, countRows("activities"))
        gate.countDown()
        service.settle()
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(1, countRows("activities"))
    }

    @Test
    fun `a stalled disk never blocks the main thread and the sample backlog is bounded`() {
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(Intent(RecordingService.ACTION_START), 0, 1); service.settle()
        val worker = RecordingService::class.java.getDeclaredField("worker").apply { isAccessible = true }.get(service) as RecordingWorker
        val gate = CountDownLatch(1)
        worker.command { gate.await(30, TimeUnit.SECONDS) }
        val start = System.nanoTime()
        val receivedAt = System.currentTimeMillis()
        repeat(RecordingWorker.DEFAULT_MAX_PENDING_SAMPLES + 100) { index ->
            service.onLocationChanged(fix(0, receivedAt + index))
        }
        service.onStartCommand(Intent(RecordingService.ACTION_STOP), 0, 2)
        val mainMillis = (System.nanoTime() - start) / 1_000_000
        assertTrue("main thread spent ${mainMillis}ms with the disk stalled", mainMillis < 5_000)
        assertEquals(RecordingWorker.DEFAULT_MAX_PENDING_SAMPLES, worker.pendingSampleCount)
        assertEquals("the user is told once that samples were skipped", 1, RecordingStateCenter.consumeNotices().count { it.contains("too slow") })
        gate.countDown()
        service.settle()
        assertEquals(emptyList<String>(), mainAccesses.toList())
        assertEquals("only the bounded number of samples reached the recording before stop", RecordingWorker.DEFAULT_MAX_PENDING_SAMPLES, RecordingStateCenter.snapshot.value.points.size)
    }

    @Test
    fun `recovery after a restart reads and writes on the worker`() {
        RecoveredFitnessDatabase.accessObserver = null
        val db = RecoveredFitnessDatabase(context)
        val c = RecordingController(RecordingCheckpointStore(db), ActivityStore(db), RecoveryDiagnosticsStore(db), SystemRecordingClock(context), publisher = { _, _ -> }, notifier = {})
        c.start(ActivityType.RUN); c.onSample(GeoPoint(System.currentTimeMillis(), 51.5, 0.0, horizontalAccuracyMeters = 5f)); db.close()
        RecoveredFitnessDatabase.accessObserver = { write -> if (onMain()) mainAccesses += (if (write) "write" else "read") }
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(null, 0, 1); service.settle()
        assertEquals(emptyList<String>(), mainAccesses.toList())
        assertEquals(RecordingState.RECORDING, RecordingStateCenter.snapshot.value.state)
        assertEquals(1, RecordingStateCenter.snapshot.value.discontinuities.size)
    }
}
