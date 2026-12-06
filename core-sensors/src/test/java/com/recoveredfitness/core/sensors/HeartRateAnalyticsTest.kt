package com.recoveredfitness.core.sensors

import org.junit.Assert.assertEquals
import org.junit.Test

class HeartRateAnalyticsTest {
    @Test
    fun `heart rate zones use explicit configurable reference maximum`() {
        val summary = HeartRateAnalytics.summarize(listOf(
            TimedHeartRate(0, 95), TimedHeartRate(1_000, 133), TimedHeartRate(2_000, 171)
        ), referenceMaximumBeatsPerMinute = 190)
        assertEquals(3, summary.sampleCount)
        assertEquals(1_000L, summary.timeInZoneMillis[1])
        assertEquals(1_000L, summary.timeInZoneMillis[3])
        assertEquals(1_000L, summary.timeInZoneMillis[5])
    }
}
