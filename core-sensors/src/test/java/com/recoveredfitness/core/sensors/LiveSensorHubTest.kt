package com.recoveredfitness.core.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveSensorHubTest {
    private fun csc(crank: Int, time: Int) = byteArrayOf(0x02, (crank and 0xff).toByte(), (crank shr 8).toByte(), (time and 0xff).toByte(), (time shr 8).toByte())
    private fun power(w: Int) = byteArrayOf(0, 0, (w and 0xff).toByte(), (w shr 8).toByte())

    @Test fun cscCadenceFromTwoEvents() {
        val hub = LiveSensorHub()
        hub.onCsc(0, csc(10, 1024))
        val r = hub.onCsc(1000, csc(11, 2048))!!
        assertEquals(60.0, r.cadence!!, 0.01)
    }

    @Test fun powerIsReadAndGoesStale() {
        val hub = LiveSensorHub()
        assertEquals(250, hub.onPower(1000, power(250))!!.powerWatts)
        assertEquals(250, hub.currentPower(5000))
        assertNull(hub.currentPower(7000))
    }

    @Test fun malformedPayloadsAreRejected() {
        val hub = LiveSensorHub()
        assertNull(hub.onCsc(0, byteArrayOf()))
        assertNull(hub.onPower(0, byteArrayOf(1, 2)))
        assertNull(hub.onRunning(0, byteArrayOf(1)))
        assertNull(hub.onPower(0, power(-5)))
    }

    @Test fun runningCadenceAndSpeed() {
        val hub = LiveSensorHub()
        val r = hub.onRunning(0, byteArrayOf(0x00, 0x00, 0x03, 90.toByte()))
        assertNotNull(r)
        assertEquals(90.0, r!!.cadence!!, 0.0)
        assertEquals(3.0, r.speedMetersPerSecond!!, 0.01) // 0x0300/256
    }

    @Test fun powerMeterCadenceUsedOnlyWithoutCsc() {
        val hub = LiveSensorHub()
        fun pm(w: Int, crank: Int, t: Int) = byteArrayOf(0x20, 0, (w and 0xff).toByte(), (w shr 8).toByte(), (crank and 0xff).toByte(), (crank shr 8).toByte(), (t and 0xff).toByte(), (t shr 8).toByte())
        hub.onPower(0, pm(200, 0, 0))
        assertEquals(60.0, hub.onPower(1000, pm(200, 1, 1024))!!.cadence!!, 0.01)
        hub.onCsc(2000, csc(5, 0)); hub.onCsc(2500, csc(6, 1024))
        assertNull(hub.onPower(3000, pm(200, 2, 2048))!!.cadence)
    }
}
