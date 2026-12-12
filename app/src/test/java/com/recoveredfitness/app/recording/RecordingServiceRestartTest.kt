package com.recoveredfitness.app.recording

import android.Manifest
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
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
 * Logic of a sticky restart (null intent) on Robolectric's service shadow. A real process kill and restart by the
 * system is not simulated here and still needs a device (D-014 remains "needs hardware" for that part).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingServiceRestartTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        context.deleteDatabase("recovered-fitness.db")
        RecordingStateCenter.publish(com.recoveredfitness.core.recording.RecordingSnapshot(com.recoveredfitness.core.recording.RecordingState.IDLE))
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(context.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    private fun persistInterruptedRecording() {
        val db = RecoveredFitnessDatabase(context)
        val clock = FakeClock(wall = System.currentTimeMillis() - 30_000, mono = android.os.SystemClock.elapsedRealtime() - 30_000, boot = null)
        val c = RecordingController(RecordingCheckpointStore(db), ActivityStore(db), RecoveryDiagnosticsStore(db), clock, publisher = { _, _ -> }, notifier = {})
        c.start(ActivityType.RUN)
        clock.advance(5_000); c.onSample(GeoPoint(clock.wall, 51.5, 0.0))
        db.close()
    }

    private fun android.app.Service.settle() = (this as RecordingService).awaitIdleForTest { shadowOf(Looper.getMainLooper()).idle() }

    @Test
    fun `null intent with nothing to recover stops the service`() {
        val controller = Robolectric.buildService(RecordingService::class.java).create()
        controller.get().onStartCommand(null, 0, 1)
        controller.get().settle()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `null intent after process death re enters foreground and resumes location updates`() {
        persistInterruptedRecording()
        val controller = Robolectric.buildService(RecordingService::class.java).create()
        val service = controller.get()
        val result = service.onStartCommand(null, 0, 1)
        service.settle()
        assertEquals(android.app.Service.START_STICKY, result)
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertNotNull("foreground notification shown", shadowOf(service).lastForegroundNotification)
        val lm = shadowOf(context.getSystemService(LocationManager::class.java))
        assertTrue("location updates requested", lm.getLocationUpdateListeners().isNotEmpty())
        assertEquals(1, RecordingStateCenter.snapshot.value.discontinuities.size)
    }

    @Test
    fun `starting a scoped workout publishes service guidance and stopping clears it`() {
        val workout = com.recoveredfitness.core.domain.Workout("test-workout", "Easy start", ActivityType.RUN, listOf(
            com.recoveredfitness.core.domain.WorkoutBlock(1, listOf(
                com.recoveredfitness.core.domain.WorkoutStep(com.recoveredfitness.core.domain.StepKind.WARMUP, durationSeconds = 600)))))
        RecoveredFitnessDatabase(context).use { com.recoveredfitness.app.data.TrainingStore(it).saveWorkout(workout) }
        val controller = Robolectric.buildService(RecordingService::class.java).create()
        val service = controller.get()
        service.onStartCommand(android.content.Intent(RecordingService.ACTION_START)
            .putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, "RUN")
            .putExtra(RecordingService.EXTRA_WORKOUT_ID, workout.id)
            .putExtra(RecordingService.EXTRA_WORKOUT_OWNER, ""), 0, 1)
        service.settle()
        assertEquals(workout.expandedSteps().first(), RecordingStateCenter.workout.value?.guidance?.step)
        controller.destroy()
        assertEquals(null, RecordingStateCenter.workout.value)
    }

    @Test
    fun `sticky and explicit restart end an auto pause but leave manual pause in place`() {
        val prefs = RecordingPrefs(context)
        prefs.autoPause = true
        try {
            val wall = System.currentTimeMillis()
            val auto = com.recoveredfitness.core.domain.PauseType.AUTO
            val manual = com.recoveredfitness.core.domain.PauseType.MANUAL
            for ((type, action) in listOf(auto to null, manual to null, auto to RecordingService.ACTION_START)) {
                RecoveredFitnessDatabase(context).use { db ->
                    val clock = FakeClock(wall - 5_000, 1_000)
                    val recording = RecordingController(RecordingCheckpointStore(db), ActivityStore(db), RecoveryDiagnosticsStore(db), clock)
                    recording.start(ActivityType.RUN)
                    clock.advance(1_000)
                    recording.pause(type)
                }
                val service = Robolectric.buildService(RecordingService::class.java).create()
                try {
                    service.get().onStartCommand(action?.let { android.content.Intent(it) }, 0, 1)
                    service.get().settle()
                    assertTrue(RecordingStateCenter.snapshot.value.state == com.recoveredfitness.core.recording.RecordingState.PAUSED)
                    if (type == auto) {
                        service.get().onStartCommand(android.content.Intent(RecordingService.ACTION_RESUME), 0, 2)
                        service.get().settle()
                        assertEquals(com.recoveredfitness.core.recording.RecordingState.PAUSED, RecordingStateCenter.snapshot.value.state)
                        if (action != null) prefs.autoPause = false
                    }
                    val manager = shadowOf(context.getSystemService(LocationManager::class.java))
                    if (type == com.recoveredfitness.core.domain.PauseType.AUTO) assertTrue(manager.locationUpdateListeners.isNotEmpty())
                    for (secondsAgo in 2 downTo 0) {
                        service.get().onLocationChanged(android.location.Location("gps").apply {
                            latitude = 51.5; longitude = 0.0; time = wall - secondsAgo * 1_000L
                            accuracy = 5f; speed = 2f
                        })
                        service.get().settle()
                    }
                    val expected = if (type == com.recoveredfitness.core.domain.PauseType.AUTO)
                        com.recoveredfitness.core.recording.RecordingState.RECORDING else com.recoveredfitness.core.recording.RecordingState.PAUSED
                    assertEquals(expected, RecordingStateCenter.snapshot.value.state)
                    service.get().onStartCommand(android.content.Intent(RecordingService.ACTION_DISCARD)
                        .putExtra(RecordingService.EXTRA_CONFIRMED, true), 0, 2)
                    service.get().settle()
                } finally { service.destroy() }
            }
        } finally { prefs.autoPause = false }
    }

    @Test
    fun `location callbacks while paused do not persist samples`() {
        persistInterruptedRecording()
        val controller = Robolectric.buildService(RecordingService::class.java).create()
        val service = controller.get()
        service.onStartCommand(null, 0, 1)
        service.settle()
        service.onStartCommand(android.content.Intent(RecordingService.ACTION_PAUSE), 0, 2)
        service.settle()
        val before = RecordingStateCenter.snapshot.value.points.size
        service.onLocationChanged(android.location.Location("gps").apply { latitude = 51.6; longitude = 0.0; time = System.currentTimeMillis(); accuracy = 5f })
        service.settle()
        assertEquals(before, RecordingStateCenter.snapshot.value.points.size)
        val db = RecoveredFitnessDatabase(context)
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM recording_samples", null).use { it.moveToFirst(); assertEquals(before, it.getInt(0)) }
        db.close()
    }

    @Test
    fun `discard intent without confirmation is ignored`() {
        persistInterruptedRecording()
        val service = Robolectric.buildService(RecordingService::class.java).create().get()
        service.onStartCommand(null, 0, 1)
        service.settle()
        service.onStartCommand(android.content.Intent(RecordingService.ACTION_DISCARD), 0, 2)
        service.settle()
        assertTrue(RecordingStateCenter.snapshot.value.state == com.recoveredfitness.core.recording.RecordingState.RECORDING)
        assertFalse(RecordingStateCenter.consumeNotices().isEmpty())
    }
}
