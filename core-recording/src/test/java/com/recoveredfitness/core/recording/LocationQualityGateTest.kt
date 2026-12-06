package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.LocationQuality
import org.junit.Assert.assertEquals
import org.junit.Test

class LocationQualityGateTest {
    @Test
    fun `fresh accurate fix is good`() {
        assertEquals(LocationQuality.GOOD, LocationQualityGate.assess(10_000, 12_000, 5f).quality)
    }

    @Test
    fun `stale future and inaccurate fixes are rejected`() {
        assertEquals(LocationQuality.REJECTED, LocationQualityGate.assess(1_000, 20_001, 5f).quality)
        assertEquals(LocationQuality.REJECTED, LocationQualityGate.assess(22_001, 20_000, 5f).quality)
        assertEquals(LocationQuality.REJECTED, LocationQualityGate.assess(19_000, 20_000, 51f).quality)
    }

    @Test
    fun `missing or moderate accuracy is degraded rather than discarded`() {
        assertEquals(LocationQuality.DEGRADED, LocationQualityGate.assess(19_000, 20_000, null).quality)
        assertEquals(LocationQuality.DEGRADED, LocationQualityGate.assess(19_000, 20_000, 30f).quality)
    }
}
