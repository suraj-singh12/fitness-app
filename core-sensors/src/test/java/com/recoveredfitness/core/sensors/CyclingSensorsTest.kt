package com.recoveredfitness.core.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CyclingSensorsTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun `csc parser reads wheel and crank fields`() {
        // flags=3, wheel revs=0x00010002 (65538), wheel time=0x0400, crank revs=0x0010, crank time=0x0800
        val m = CscMeasurementParser.parse(b(0x03, 0x02, 0x00, 0x01, 0x00, 0x00, 0x04, 0x10, 0x00, 0x00, 0x08))
        assertEquals(65538L, m.cumulativeWheelRevolutions); assertEquals(1024, m.lastWheelEventTime1024)
        assertEquals(16, m.cumulativeCrankRevolutions); assertEquals(2048, m.lastCrankEventTime1024)
    }

    @Test fun `csc parser reads crank only and rejects truncated or empty payloads`() {
        val m = CscMeasurementParser.parse(b(0x02, 0x05, 0x00, 0x00, 0x04))
        assertNull(m.cumulativeWheelRevolutions); assertEquals(5, m.cumulativeCrankRevolutions)
        assertThrows(IllegalArgumentException::class.java) { CscMeasurementParser.parse(b(0x03, 0x01)) }
        assertThrows(IllegalArgumentException::class.java) { CscMeasurementParser.parse(ByteArray(0)) }
        assertThrows(IllegalArgumentException::class.java) { CscMeasurementParser.parse(b(0x00)) }
    }

    @Test fun `tracker computes speed and cadence from deltas`() {
        val t = CscTracker(wheelCircumferenceMeters = 2.0)
        t.update(0, 100, 0, 50, 0)
        // 1024 ticks = 1 s: 5 wheel revs at 2 m = 10 m/s, 2 crank revs in 1 s = 120 rpm
        val r = t.update(1000, 105, 1024, 52, 1024)
        assertEquals(10.0, r.speedMetersPerSecond!!, 1e-9); assertEquals(120.0, r.cadenceRpm!!, 1e-9)
    }

    @Test fun `tracker handles uint16 time and counter rollover and uint32 wheel rollover`() {
        val t = CscTracker(wheelCircumferenceMeters = 2.0)
        t.update(0, 0xfffffffeL, 65_024, 65_535, 65_024)
        // dt = (512 - 65024) & 0xffff = 1024 ticks, wheel delta = 3 (rollover), crank delta = 2 (rollover)
        val r = t.update(1000, 1, 512, 1, 512)
        assertEquals(6.0, r.speedMetersPerSecond!!, 1e-9); assertEquals(120.0, r.cadenceRpm!!, 1e-9)
    }

    @Test fun `repeated event time keeps rate then goes to zero when stale`() {
        val t = CscTracker(wheelCircumferenceMeters = 2.0, staleAfterMillis = 3000)
        t.update(0, 0, 0, 0, 0)
        t.update(1000, 2, 1024, 1, 1024)
        assertEquals(4.0, t.update(2000, 2, 1024, 1, 1024).speedMetersPerSecond!!, 1e-9)
        val stale = t.update(5000, 2, 1024, 1, 1024)
        assertEquals(0.0, stale.speedMetersPerSecond!!, 0.0); assertEquals(0.0, stale.cadenceRpm!!, 0.0)
    }

    @Test fun `first measurement gives no rate`() {
        val r = CscTracker().update(0, 10, 100, 10, 100)
        assertNull(r.speedMetersPerSecond); assertNull(r.cadenceRpm)
    }

    @Test fun `power parser reads signed power balance and crank data`() {
        // flags=0x0021 (balance + crank data), power=-5 (0xfffb), balance=0x64 (50%), crank revs=7, crank time=2048
        val m = CyclingPowerMeasurementParser.parse(b(0x21, 0x00, 0xfb, 0xff, 0x64, 0x07, 0x00, 0x00, 0x08))
        assertEquals(-5, m.instantaneousPowerWatts); assertEquals(50, m.pedalPowerBalancePercent)
        assertEquals(7, m.cumulativeCrankRevolutions); assertEquals(2048, m.lastCrankEventTime1024)
    }

    @Test fun `power parser skips torque and wheel data before crank data`() {
        // flags = torque(0x04) + wheel(0x10) + crank(0x20) = 0x34; power=250
        val m = CyclingPowerMeasurementParser.parse(b(0x34, 0x00, 0xfa, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x02, 0x00, 0x09, 0x00, 0x00, 0x04))
        assertEquals(250, m.instantaneousPowerWatts); assertNull(m.pedalPowerBalancePercent)
        assertEquals(9, m.cumulativeCrankRevolutions); assertEquals(1024, m.lastCrankEventTime1024)
    }

    @Test fun `power parser rejects truncated flag-promised data`() {
        assertThrows(IllegalArgumentException::class.java) { CyclingPowerMeasurementParser.parse(b(0x20, 0x00, 0x10, 0x00, 0x01)) }
        assertThrows(IllegalArgumentException::class.java) { CyclingPowerMeasurementParser.parse(b(0x00, 0x00)) }
    }

    @Test fun `rsc parser reads speed cadence stride and distance`() {
        // flags=0x07, speed=0x0300 (3.0 m/s), cadence=170, stride=0x0064 (1.00 m), distance=100 (10.0 m)
        val m = RunningSpeedCadenceParser.parse(b(0x07, 0x00, 0x03, 170, 0x64, 0x00, 0x64, 0x00, 0x00, 0x00))
        assertEquals(3.0, m.speedMetersPerSecond, 1e-9); assertEquals(170, m.cadenceStepsPerMinute)
        assertEquals(1.0, m.strideLengthMeters!!, 1e-9); assertEquals(10.0, m.totalDistanceMeters!!, 1e-9); assertTrue(m.running)
        assertThrows(IllegalArgumentException::class.java) { RunningSpeedCadenceParser.parse(b(0x01, 0x00, 0x03, 170)) }
    }
}
