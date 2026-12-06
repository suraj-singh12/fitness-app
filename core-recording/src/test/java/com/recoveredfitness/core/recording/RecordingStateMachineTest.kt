package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingStateMachineTest {
    @Test
    fun `start pause resume stop transitions are enforced`() {
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 1_000))
        machine.transition(RecordingEvent.Sample(GeoPoint(2_000, 51.5, 0.0)))
        machine.transition(RecordingEvent.Pause(3_000))
        machine.transition(RecordingEvent.Sample(GeoPoint(4_000, 51.5, 0.0)))
        machine.transition(RecordingEvent.Resume(8_000))
        machine.transition(RecordingEvent.Stop(10_000))
        val snapshot = machine.snapshot
        assertEquals(RecordingState.STOPPED, snapshot.state)
        assertEquals(1, snapshot.points.size)
        assertEquals(5_000, snapshot.pausedAccumulatedMillis)
        assertFalse(snapshot.interruptionRecoverable)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `pause without active recording is rejected`() {
        RecordingStateMachine().transition(RecordingEvent.Pause(1_000))
    }

    @Test
    fun `interrupted active recording can be marked recoverable`() {
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RIDE, 1_000))
        machine.transition(RecordingEvent.RestoreInterrupted)
        assertTrue(machine.snapshot.interruptionRecoverable)
    }
    @Test
    fun `resume records next sample index as pause calculation boundary`() {
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 1_000))
        machine.transition(RecordingEvent.Sample(GeoPoint(2_000, 51.5, 0.0)))
        machine.transition(RecordingEvent.Pause(3_000))
        machine.transition(RecordingEvent.Resume(8_000))
        assertEquals(setOf(1), machine.snapshot.breakBeforeSourceIndices)
    }

}

class RecordingClockRegressionTest {
    @org.junit.Test
    fun `wall clock regression does not corrupt pause duration when monotonic time is supplied`() {
        val machine = RecordingStateMachine()
        machine.transition(RecordingEvent.Start(ActivityType.RUN, 10_000))
        machine.transition(RecordingEvent.Pause(atMillis = 20_000, monotonicAtMillis = 100_000))
        machine.transition(RecordingEvent.Resume(atMillis = 5_000, monotonicAtMillis = 130_000))
        org.junit.Assert.assertEquals(30_000L, machine.snapshot.pausedAccumulatedMillis)
    }
}
