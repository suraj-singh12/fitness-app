package com.recoveredfitness.core.sensors

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorProcessingTest {
    @Test
    fun `heart rate uint8 format parses`() {
        val parsed = HeartRateMeasurementParser.parse(byteArrayOf(0x00, 72))
        assertEquals(72, parsed.heartRateBpm)
    }

    @Test
    fun `heart rate uint16 energy and rr intervals parse`() {
        val flags = 0x01 or 0x08 or 0x10
        val parsed = HeartRateMeasurementParser.parse(byteArrayOf(flags.toByte(), 0x2c, 0x01, 10, 0, 0, 4, 0, 4))
        assertEquals(300, parsed.heartRateBpm)
        assertEquals(10, parsed.energyExpendedJoules)
        assertEquals(2, parsed.rrIntervalsMilliseconds.size)
        assertEquals(1000, parsed.rrIntervalsMilliseconds[0])
    }

    @Test
    fun `sensor connection state machine models reconnect`() {
        val machine = SensorConnectionMachine()
        machine.scan(); machine.connect(); machine.connected(); machine.disconnected()
        assertEquals(SensorConnectionState.RECONNECTING, machine.state)
    }
}
