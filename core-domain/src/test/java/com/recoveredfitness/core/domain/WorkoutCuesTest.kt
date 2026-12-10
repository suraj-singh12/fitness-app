package com.recoveredfitness.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutCuesTest {
    private val hr = WorkoutStep(StepKind.WORK, durationSeconds = 60, targetKind = TargetKind.HEART_RATE_BPM, targetLow = 150.0, targetHigh = 165.0)
    private val pace = WorkoutStep(StepKind.WORK, distanceMeters = 1000.0, targetKind = TargetKind.PACE_SECONDS_PER_KM, targetLow = 270.0, targetHigh = 300.0)
    private val none = LiveValues(null, null, null)

    @Test fun heartRateAndPowerStatus() {
        assertEquals(TargetStatus.BELOW, WorkoutTargetCheck.evaluate(hr, none.copy(heartRateBpm = 140)))
        assertEquals(TargetStatus.IN_RANGE, WorkoutTargetCheck.evaluate(hr, none.copy(heartRateBpm = 160)))
        assertEquals(TargetStatus.ABOVE, WorkoutTargetCheck.evaluate(hr, none.copy(heartRateBpm = 170)))
        assertEquals(TargetStatus.NO_DATA, WorkoutTargetCheck.evaluate(hr, none))
        assertEquals(TargetStatus.NO_TARGET, WorkoutTargetCheck.evaluate(WorkoutStep(StepKind.WARMUP, durationSeconds = 60), none))
        assertEquals(TargetStatus.NO_TARGET, WorkoutTargetCheck.evaluate(null, none))
    }

    @Test fun slowPaceIsBelowTarget() {
        assertEquals(TargetStatus.BELOW, WorkoutTargetCheck.evaluate(pace, none.copy(paceSecondsPerKm = 330.0)))
        assertEquals(TargetStatus.ABOVE, WorkoutTargetCheck.evaluate(pace, none.copy(paceSecondsPerKm = 250.0)))
        assertEquals(TargetStatus.IN_RANGE, WorkoutTargetCheck.evaluate(pace, none.copy(paceSecondsPerKm = 285.0)))
    }

    private fun g(i: Int, finished: Boolean = false) = GuidanceState(i, hr, null, 30, null, finished)

    @Test fun stepChangeAndCompletionCueOnce() {
        val e = WorkoutCueEngine()
        assertNull(e.onUpdate(g(0), TargetStatus.IN_RANGE, 0.0))
        assertEquals(CueKind.STEP_CHANGED, e.onUpdate(g(1), TargetStatus.IN_RANGE, 60.0)!!.kind)
        assertNull(e.onUpdate(g(1), TargetStatus.IN_RANGE, 61.0))
        assertEquals(CueKind.WORKOUT_COMPLETE, e.onUpdate(g(2, true), TargetStatus.NO_TARGET, 120.0)!!.kind)
        assertNull(e.onUpdate(g(2, true), TargetStatus.NO_TARGET, 121.0))
    }

    @Test fun targetWarningWaitsThenFiresOnceAndRearms() {
        val e = WorkoutCueEngine(warnAfterSeconds = 10)
        e.onUpdate(g(0), TargetStatus.BELOW, 0.0)
        assertNull(e.onUpdate(g(0), TargetStatus.BELOW, 9.0))
        assertEquals(CueKind.TARGET_LOW, e.onUpdate(g(0), TargetStatus.BELOW, 10.0)!!.kind)
        assertNull(e.onUpdate(g(0), TargetStatus.BELOW, 30.0))
        e.onUpdate(g(0), TargetStatus.IN_RANGE, 31.0)
        e.onUpdate(g(0), TargetStatus.ABOVE, 32.0)
        assertEquals(CueKind.TARGET_HIGH, e.onUpdate(g(0), TargetStatus.ABOVE, 43.0)!!.kind)
    }
}
