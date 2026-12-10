package com.recoveredfitness.app.recording

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.app.data.RecoveryFailedException
import com.recoveredfitness.app.data.RecoveryResult
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.recording.RecordingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class FakeClock(var wall: Long = 1_700_000_000_000, var mono: Long = 50_000, var boot: String? = "boot-1") : RecordingClock {
    override fun wallMillis() = wall
    override fun monotonicMillis() = mono
    override fun bootId() = boot
    fun advance(ms: Long) { wall += ms; mono += ms }
}

/** Recovery and finalization lifecycle with a synthetic clock. A new controller instance models a process restart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingLifecycleTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val notices = mutableListOf<String>()
    private lateinit var db: RecoveredFitnessDatabase
    private lateinit var clock: FakeClock

    @Before
    fun setUp() {
        context.deleteDatabase("recovered-fitness.db")
        db = RecoveredFitnessDatabase(context)
        clock = FakeClock()
        notices.clear()
    }

    private fun controller(fault: () -> Unit = {}) = RecordingController(
        RecordingCheckpointStore(db, { clock.wall }), ActivityStore(db), RecoveryDiagnosticsStore(db), clock,
        publisher = { _, _ -> }, notifier = { notices += it }, beforeFinalizeCommit = fault
    )

    private fun fix(i: Int, lat: Double = 51.5 + i * 0.0001) = GeoPoint(clock.wall, lat, 0.0, horizontalAccuracyMeters = 5f)
    private fun count(table: String, where: String = "1=1") = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table WHERE $where", null).use { it.moveToFirst(); it.getInt(0) }

    private fun recordSomeSamples(c: RecordingController, n: Int = 5) {
        for (i in 0 until n) { clock.advance(10_000); assertTrue(c.onSample(fix(i))) }
    }

    @Test
    fun `D-015 location callbacks while paused do not touch the sample table`() {
        val c = controller()
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 3)
        val rows = count("recording_samples")
        assertTrue(c.pause())
        clock.advance(5_000)
        assertFalse(c.onSample(fix(9)))
        assertEquals(rows, count("recording_samples"))
        assertEquals(3, c.snapshot.points.size)
        assertTrue(c.resume())
        clock.advance(5_000)
        assertTrue(c.onSample(fix(10)))
        assertEquals(rows + 1, count("recording_samples"))
    }

    @Test
    fun `D-015 idle controller drops samples`() {
        assertFalse(controller().onSample(fix(0)))
        assertEquals(0, count("recording_samples"))
    }

    @Test
    fun `D-008 and D-014 recovery after process restart on the same boot marks a discontinuity and keeps going`() {
        val first = controller()
        first.start(ActivityType.RUN)
        recordSomeSamples(first, 4)
        val sessionId = first.snapshot.sessionId
        // Process dies. 90 seconds later the sticky service restarts in a new process with a new controller.
        clock.advance(90_000)
        val second = controller()
        val result = second.recover()
        assertTrue(result is RecoveryResult.Recovered)
        assertEquals(sessionId, second.snapshot.sessionId)
        assertEquals(RecordingState.RECORDING, second.snapshot.state)
        assertEquals(DiscontinuityKind.PROCESS_RESTART, second.snapshot.discontinuities.single().kind)
        assertEquals(90_000L, second.snapshot.pausedAccumulatedMillis)
        assertEquals(PauseType.SYSTEM, second.snapshot.pauses.single().type)
        // The marker is durable: a third restart sees both interruptions.
        clock.advance(1_000)
        val third = controller(); third.recover()
        assertEquals(2, third.snapshot.discontinuities.size)
        // Distance is not bridged across the gap.
        clock.advance(10_000); assertTrue(third.onSample(fix(50, lat = 51.9)))
        clock.advance(10_000); assertTrue(third.onSample(fix(51, lat = 51.9001)))
        assertTrue(third.snapshot.breakBeforeSourceIndices.isNotEmpty())
        assertTrue(third.snapshot.elapsedMillisAt(clock.wall, clock.mono) >= 4 * 10_000L + 90_000L)
    }

    @Test
    fun `D-008 recovery after reboot uses the wall gap and never trusts the old monotonic clock`() {
        val first = controller()
        first.start(ActivityType.RUN)
        recordSomeSamples(first, 3)
        clock.wall += 200_000; clock.mono = 3_000; clock.boot = "boot-2"
        val second = controller()
        second.recover()
        assertEquals(DiscontinuityKind.REBOOT, second.snapshot.discontinuities.single().kind)
        assertEquals(200_000L, second.snapshot.discontinuities.single().gapMillis)
        assertTrue(second.snapshot.activeMillisAt(clock.mono) < 60_000)
    }

    @Test
    fun `recovery of a paused recording keeps it paused and counts the pause across a reboot`() {
        val first = controller()
        first.start(ActivityType.RIDE)
        recordSomeSamples(first, 3)
        first.pause()
        clock.wall += 60_000; clock.mono = 1_000; clock.boot = "boot-9"
        val second = controller()
        second.recover()
        assertEquals(RecordingState.PAUSED, second.snapshot.state)
        clock.advance(40_000)
        assertTrue(second.resume())
        assertEquals(100_000L, second.snapshot.pausedAccumulatedMillis)
    }

    @Test
    fun `D-012 stopping with fewer than two samples tells the user and records a diagnostic`() {
        val c = controller()
        c.start(ActivityType.WALK)
        clock.advance(10_000); c.onSample(fix(0))
        clock.advance(10_000)
        val outcome = c.stop()
        assertTrue(outcome is StopOutcome.NotSaved)
        assertTrue(notices.single().contains("not saved"))
        assertEquals(0, count("activities"))
        assertEquals(0, count("recording_sessions"))
        assertTrue(RecoveryDiagnosticsStore(db).list().any { it.source == "finalize" })
    }

    @Test
    fun `safe stop preserves a session until it has enough locations`() {
        val recording = controller()
        recording.start(ActivityType.RUN)
        recordSomeSamples(recording, 1)
        val id = recording.snapshot.sessionId
        assertTrue(recording.stop(keepWithoutEnoughLocations = true) is StopOutcome.NeedsLocations)
        assertEquals(id, recording.snapshot.sessionId)
        assertEquals(RecordingState.RECORDING, recording.snapshot.state)
        assertEquals(1, count("recording_sessions"))
        assertEquals(0, count("activities"))
        clock.advance(10_000)
        assertTrue(recording.onSample(fix(1)))
        assertTrue(recording.stop(keepWithoutEnoughLocations = true) is StopOutcome.Saved)
        assertEquals(1, count("activities"))
    }

    @Test
    fun `manual lap survives recovery and finalization exactly once`() {
        val first = controller()
        first.start(ActivityType.RUN)
        recordSomeSamples(first, 3)
        assertTrue(first.markLap())
        val id = requireNotNull(first.snapshot.sessionId)
        val original = ActivityStore(db).loadRecordingLaps(id).single()
        clock.advance(60_000)
        val recovered = controller()
        assertTrue(recovered.recover() is RecoveryResult.Recovered)
        recordSomeSamples(recovered, 3)
        assertTrue(recovered.markLap())
        assertTrue(recovered.stop(keepWithoutEnoughLocations = true) is StopOutcome.Saved)
        val saved = requireNotNull(ActivityStore(db).loadActivity(id))
        assertEquals(listOf(1, 2), saved.laps.map { it.index })
        assertEquals(original.activeMillis, saved.laps.first().activeMillis)
    }

    @Test
    fun `stop with no samples at all does not throw`() {
        val c = controller()
        c.start(ActivityType.RUN)
        assertTrue(c.stop() is StopOutcome.NotSaved)
    }

    @Test
    fun `stop saves one idempotent activity with the session id splits timing and provenance and clears the checkpoint`() {
        val c = controller()
        c.start(ActivityType.RUN)
        val id = c.snapshot.sessionId!!
        recordSomeSamples(c, 30)
        c.pause(); clock.advance(30_000); c.resume()
        recordSomeSamples(c, 5)
        val outcome = c.stop() as StopOutcome.Saved
        assertEquals(id, outcome.activityId)
        val saved = ActivityStore(db).loadActivity(id)!!
        assertTrue(saved.summary.splits.isNotEmpty())
        assertEquals(2, saved.timing.segments.size)
        assertEquals(PauseType.MANUAL, saved.timing.pauses.single().type)
        assertNotNull(saved.provenance)
        assertEquals(0, count("recording_sessions"))
        assertEquals(0, count("recording_samples"))
        assertEquals(35, saved.points.size)
    }

    @Test
    fun `D-017 failed finalization keeps the recording active and a retry saves it exactly once`() {
        var fail = true
        val c = controller { if (fail) throw IllegalStateException("disk full") }
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 6)
        assertTrue(c.stop() is StopOutcome.Failed)
        assertTrue(c.isActive)
        assertEquals(1, count("recording_sessions"))
        assertEquals(0, count("activities"))
        assertTrue(notices.single().contains("kept"))
        fail = false
        assertTrue(c.stop() is StopOutcome.Saved)
        assertEquals(1, count("activities"))
        assertEquals(0, count("recording_sessions"))
    }

    @Test
    fun `D-018 discard needs explicit confirmation and then removes the session and its heart-rate samples`() {
        val c = controller()
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 3)
        val id = c.snapshot.sessionId!!
        SensorSampleStore(db).saveHeartRate(clock.wall, 130, id)
        assertFalse(c.discard(confirmed = false))
        assertTrue(c.isActive)
        assertEquals(1, count("recording_sessions"))
        assertTrue(notices.single().contains("confirmation"))
        assertTrue(c.discard(confirmed = true))
        assertEquals(0, count("recording_sessions"))
        assertEquals(0, count("recording_samples"))
        assertEquals(0, count("sensor_samples", "recording_session_id='$id'"))
    }

    @Test
    fun `D-016 an unreadable checkpoint is reported and quarantined instead of silently ignored`() {
        val first = controller()
        first.start(ActivityType.RUN)
        recordSomeSamples(first, 3)
        db.writableDatabase.execSQL("UPDATE recording_sessions SET break_indices='not json'")
        val second = controller()
        val result = second.recover()
        assertTrue(result is RecoveryResult.Failed)
        assertTrue(notices.single().contains("could not be restored"))
        assertTrue(RecoveryDiagnosticsStore(db).list().any { it.source == "recording-recovery" })
        assertEquals(1, count("recording_sessions", "state='QUARANTINED'"))
        assertEquals(3, count("recording_samples"))
        assertTrue(controller().recover() is RecoveryResult.None)
    }

    @Test
    fun `D-016 load throws on corrupt state while returning null only when there is nothing`() {
        val store = RecordingCheckpointStore(db)
        assertNull(store.load())
        val c = controller(); c.start(ActivityType.RUN); recordSomeSamples(c, 2)
        db.writableDatabase.execSQL("UPDATE recording_sessions SET type='NOT_A_SPORT'")
        try { store.load(); org.junit.Assert.fail("expected failure") } catch (e: RecoveryFailedException) { assertTrue(e.message!!.contains("could not be recovered")) }
    }

    @Test
    fun `append only samples are never overwritten`() {
        val c = controller()
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 2)
        val store = RecordingCheckpointStore(db)
        val s = c.snapshot
        assertTrue(store.appendSample(s, s.points.last().copy(latitudeDegrees = 1.0)))
        val restored = store.load()!!
        assertEquals(51.5001, restored.points.last().latitudeDegrees, 1e-9)
    }

    @Test
    fun `D-021 heart rate belongs to a session only while recording`() {
        val c = controller()
        assertNull(HeartRateSessionBinding.sessionIdFor(c.snapshot))
        c.start(ActivityType.RUN)
        assertEquals(c.snapshot.sessionId, HeartRateSessionBinding.sessionIdFor(c.snapshot))
        c.pause()
        assertNull(HeartRateSessionBinding.sessionIdFor(c.snapshot))
        c.resume(); recordSomeSamples(c, 3); c.stop()
        assertNull(HeartRateSessionBinding.sessionIdFor(c.snapshot))
    }

    @Test
    fun `live metrics published by the controller equal the finalized metrics`() {
        var lastLive: LiveRecording? = null
        val c = RecordingController(RecordingCheckpointStore(db), ActivityStore(db), RecoveryDiagnosticsStore(db), clock, publisher = { _, l -> lastLive = l }, notifier = {})
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 20)
        val live = lastLive!!.metrics
        val saved = ActivityStore(db).loadActivity((c.stop() as StopOutcome.Saved).activityId)!!
        assertEquals(live.distanceMeters, saved.summary.metrics.distanceMeters, 1e-9)
        assertEquals(live.movingMillis, saved.summary.metrics.movingMillis)
    }

    @Test
    fun `a sample that arrives on another thread while stop is finalizing waits and is then dropped, not half saved`() {
        var lateResult: Boolean? = null
        var worker: Thread? = null
        val c = controller(fault = {
            // Runs inside stop(), after the snapshot to finalize was taken. A competing sample must not be accepted into the recording now.
            worker = Thread { lateResult = c0!!.onSample(fix(99)) }.also { it.start() }
            worker!!.join(300)
        })
        c0 = c
        c.start(ActivityType.RUN)
        recordSomeSamples(c, 5)
        val outcome = c.stop()
        worker?.join(5_000)
        assertTrue(outcome is StopOutcome.Saved)
        assertEquals("the late sample was refused", false, lateResult)
        val saved = ActivityStore(db).loadActivity((outcome as StopOutcome.Saved).activityId)!!
        assertEquals(5, saved.points.size)
        assertEquals(0, count("recording_samples"))
    }
    private var c0: RecordingController? = null
}
