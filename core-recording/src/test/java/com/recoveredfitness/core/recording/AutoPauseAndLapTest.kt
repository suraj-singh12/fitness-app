package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPauseAndLapTest {
    private val cfg = AutoPauseConfig.forActivity(ActivityType.RUN)

    @Test fun sustainedStandstillPausesAfterTheDelayOnly() {
        val d = AutoPauseDetector(cfg)
        assertEquals(AutoPauseDecision.NONE, d.onSample(0, 0.1, 5f, true))
        for (second in 1..7) assertEquals(AutoPauseDecision.NONE, d.onSample(second * 1_000L, 0.1, 5f, true))
        assertEquals(AutoPauseDecision.PAUSE, d.onSample(8_000, 0.1, 5f, true))
        assertTrue(d.isAutoPaused)
    }

    @Test fun oneMovingSampleResetsTheStandstillTimer() {
        val d = AutoPauseDetector(cfg)
        d.onSample(0, 0.1, 5f, true); d.onSample(5_000, 3.0, 5f, true)
        assertEquals(AutoPauseDecision.NONE, d.onSample(9_000, 0.1, 5f, true))
        for (second in 10..16) assertEquals(AutoPauseDecision.NONE, d.onSample(second * 1_000L, 0.1, 5f, true))
        assertEquals(AutoPauseDecision.PAUSE, d.onSample(17_000, 0.1, 5f, true))
    }

    @Test fun poorAccuracyAndMissingSpeedNeverDecide() {
        val d = AutoPauseDetector(cfg)
        d.onSample(0, 0.0, 5f, true)
        assertEquals(AutoPauseDecision.NONE, d.onSample(20_000, 0.0, 80f, true))
        assertEquals(AutoPauseDecision.NONE, d.onSample(20_000, null, 5f, true))
        assertFalse(d.isAutoPaused)
    }

    @Test fun resumesOnlyAfterSustainedMovementAndOnlyAnAutoPause() {
        val d = AutoPauseDetector(cfg)
        for (second in 0..8) d.onSample(second * 1_000L, 0.0, 5f, true)
        assertEquals(AutoPauseDecision.NONE, d.onSample(9_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.NONE, d.onSample(9_500, 0.2, 5f, false)) // jitter resets
        assertEquals(AutoPauseDecision.NONE, d.onSample(10_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.RESUME, d.onSample(12_000, 2.0, 5f, false))
        assertFalse(d.isAutoPaused)
        val manual = AutoPauseDetector(cfg)
        assertEquals(AutoPauseDecision.NONE, manual.onSample(0, 3.0, 5f, false))
        assertEquals(AutoPauseDecision.NONE, manual.onSample(5_000, 3.0, 5f, false))
    }

    @Test fun manualStateChangeClearsTheAutoFlag() {
        val d = AutoPauseDetector(cfg)
        for (second in 0..8) d.onSample(second * 1_000L, 0.0, 5f, true)
        d.onManualStateChange()
        assertFalse(d.isAutoPaused)
    }

    @Test fun restoredAutoPauseRequiresFreshOrderedMovement() {
        val detector = AutoPauseDetector(cfg, initiallyAutoPaused = true)
        assertEquals(AutoPauseDecision.NONE, detector.onSample(10_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.NONE, detector.onSample(9_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.NONE, detector.onSample(11_000, 2.0, 100f, false))
        assertEquals(AutoPauseDecision.NONE, detector.onSample(12_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.NONE, detector.onSample(17_000, 2.0, 5f, false))
        assertEquals(AutoPauseDecision.RESUME, detector.onSample(19_000, 2.0, 5f, false))
    }

    @Test fun lapsUseActiveTimeAndDistanceAndIgnoreDoubleTaps() {
        val r = LapRecorder()
        val l1 = r.mark(300_000, 1000.0)!!
        assertEquals(1, l1.index); assertEquals(1000.0, l1.distanceMeters, 0.0); assertEquals(300.0, l1.averagePaceSecondsPerKilometer!!, 0.01)
        assertNull(r.mark(300_500, 1001.0))
        val l2 = r.mark(540_000, 1800.0)!!
        assertEquals(240_000, l2.activeMillis); assertEquals(800.0, l2.distanceMeters, 0.0)
        assertEquals(2, r.laps.size)
        assertEquals(600_000, r.current(780_000, 2200.0)!!.startActiveMillis + 60_000)
        r.reset(); assertTrue(r.laps.isEmpty())
    }

    @Test fun autoPauseConfigRejectsInvertedThresholds() {
        val e = runCatching { AutoPauseConfig(2.0, 1.0) }
        assertTrue(e.isFailure)
    }
}
