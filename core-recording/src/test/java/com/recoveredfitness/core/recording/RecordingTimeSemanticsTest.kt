package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** State machine and time semantics tests with a synthetic clock. Covers D-006, D-007 and D-008. */
class RecordingTimeSemanticsTest {
    private fun started(boot: String? = "boot-1"): RecordingStateMachine = RecordingStateMachine().also {
        it.transition(RecordingEvent.Start(ActivityType.RUN, atMillis = 1_000_000, monotonicAtMillis = 10_000, bootId = boot))
    }

    @Test
    fun `D-007 elapsed time follows the monotonic clock when the wall clock jumps backwards`() {
        val m = started()
        // Wall clock is set back one hour while 60 s of monotonic time pass.
        assertEquals(60_000L, m.snapshot.elapsedMillisAt(nowMillis = 1_000_000 - 3_600_000, monotonicNowMillis = 70_000))
        assertEquals(60_000L, m.snapshot.elapsedMillisAt(nowMillis = 1_000_000 + 99_999_999, monotonicNowMillis = 70_000))
    }

    @Test
    fun `D-006 segments and typed pause intervals are recorded`() {
        val m = started()
        m.transition(RecordingEvent.Pause(1_020_000, 30_000, PauseType.AUTO))
        m.transition(RecordingEvent.Resume(1_030_000, 40_000))
        m.transition(RecordingEvent.Pause(1_050_000, 60_000))
        m.transition(RecordingEvent.Resume(1_080_000, 90_000))
        m.transition(RecordingEvent.Stop(1_100_000, 110_000))
        val s = m.snapshot
        assertEquals(listOf(PauseType.AUTO, PauseType.MANUAL), s.pauses.map { it.type })
        assertEquals(listOf(10_000L, 30_000L), s.pauses.map { it.durationMillis })
        assertEquals(listOf(20_000L, 20_000L, 20_000L), s.segments.map { it.activeMillis })
        assertEquals(40_000L, s.pausedAccumulatedMillis)
        assertEquals(100_000L, s.elapsedMillisAt(0, 0))
        assertEquals(60_000L, s.activeMillisAt(0))
        assertEquals(setOf(0), s.breakBeforeSourceIndices)
    }

    @Test
    fun `samples while paused are ignored and never become observations`() {
        val m = started()
        m.transition(RecordingEvent.Sample(GeoPoint(1_001_000, 51.5, 0.0)))
        m.transition(RecordingEvent.Pause(1_002_000, 12_000))
        m.transition(RecordingEvent.Sample(GeoPoint(1_003_000, 51.6, 0.0)))
        assertEquals(1, m.snapshot.points.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `stopped recording cannot be paused or resumed`() {
        val m = started()
        m.transition(RecordingEvent.Stop(1_001_000, 11_000))
        m.transition(RecordingEvent.Resume(1_002_000, 12_000))
    }

    @Test
    fun `D-008 process restart on the same boot records a system pause and a discontinuity`() {
        val m = started()
        m.transition(RecordingEvent.Sample(GeoPoint(1_010_000, 51.5, 0.0), monotonicAtMillis = 20_000, receivedAtMillis = 1_010_000))
        val restored = RecordingStateMachine(m.snapshot)
        restored.transition(RecordingEvent.Restore(atMillis = 1_070_000, monotonicAtMillis = 80_000, bootId = "boot-1"))
        val s = restored.snapshot
        assertEquals(DiscontinuityKind.PROCESS_RESTART, s.discontinuities.single().kind)
        assertEquals(60_000L, s.discontinuities.single().gapMillis)
        assertEquals(PauseType.SYSTEM, s.pauses.single().type)
        assertEquals(60_000L, s.pausedAccumulatedMillis)
        assertEquals(10_000L, s.segments.first().activeMillis)
        assertEquals(setOf(1), s.breakBeforeSourceIndices)
        // 10 s before the kill, 60 s gap, 5 s after restart.
        assertEquals(75_000L, s.elapsedMillisAt(0, 85_000))
        assertEquals(15_000L, s.activeMillisAt(85_000))
        assertTrue(s.interruptionRecoverable)
    }

    @Test
    fun `D-008 reboot never compares monotonic values and uses the wall gap clamped at zero`() {
        val m = started()
        m.transition(RecordingEvent.Sample(GeoPoint(1_010_000, 51.5, 0.0), monotonicAtMillis = 20_000, receivedAtMillis = 1_010_000))
        val a = RecordingStateMachine(m.snapshot)
        a.transition(RecordingEvent.Restore(1_130_000, monotonicAtMillis = 5_000, bootId = "boot-2"))
        assertEquals(DiscontinuityKind.REBOOT, a.snapshot.discontinuities.single().kind)
        assertEquals(120_000L, a.snapshot.pausedAccumulatedMillis)
        assertEquals(10_000L, a.snapshot.segments.first().activeMillis)
        val b = RecordingStateMachine(m.snapshot)
        b.transition(RecordingEvent.Restore(900_000, monotonicAtMillis = 5_000, bootId = "boot-2"))
        assertEquals(0L, b.snapshot.pausedAccumulatedMillis)
        val unknownBoot = RecordingStateMachine(m.snapshot.copy(bootId = null))
        unknownBoot.transition(RecordingEvent.Restore(1_130_000, 30_000, "boot-1"))
        assertEquals(DiscontinuityKind.REBOOT, unknownBoot.snapshot.discontinuities.single().kind)
    }

    @Test
    fun `D-008 a manual pause survives a reboot and keeps counting on the new monotonic clock`() {
        val m = started()
        m.transition(RecordingEvent.Pause(1_050_000, 60_000))
        val restored = RecordingStateMachine(m.snapshot)
        restored.transition(RecordingEvent.Restore(1_080_000, monotonicAtMillis = 500, bootId = "boot-2"))
        assertEquals(PauseType.MANUAL, restored.snapshot.pauses.single().type)
        assertEquals(30_000L, restored.snapshot.pausedMillisAt(500))
        restored.transition(RecordingEvent.Resume(1_100_000, 20_500))
        assertEquals(50_000L, restored.snapshot.pausedAccumulatedMillis)
        assertEquals(50_000L + 50_000L, restored.snapshot.elapsedMillisAt(0, 20_500))
    }

    @Test
    fun `restore of an idle or stopped session is rejected`() {
        val m = RecordingStateMachine()
        val result = runCatching { m.transition(RecordingEvent.Restore(1, 1, null)) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `restored distance does not bridge the interruption gap`() {
        val m = started()
        m.transition(RecordingEvent.Sample(GeoPoint(1_010_000, 51.5, 0.0), 20_000, 1_010_000))
        m.transition(RecordingEvent.Sample(GeoPoint(1_020_000, 51.5001, 0.0), 30_000, 1_020_000))
        val restored = RecordingStateMachine(m.snapshot)
        restored.transition(RecordingEvent.Restore(1_620_000, 630_000, "boot-1"))
        restored.transition(RecordingEvent.Sample(GeoPoint(1_630_000, 51.6, 0.0), 640_000, 1_630_000))
        restored.transition(RecordingEvent.Sample(GeoPoint(1_640_000, 51.6001, 0.0), 650_000, 1_640_000))
        val d = restored.liveMetrics().distanceMeters
        assertEquals(2 * 6_371_000.0 * Math.PI / 180.0 * 0.0001, d, 1e-6)
    }
}
