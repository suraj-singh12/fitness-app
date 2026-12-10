package com.recoveredfitness.core.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** State logic for D-020; the radio behavior itself needs hardware. */
class ReconnectPolicyTest {
    @Test
    fun `retries are bounded with increasing backoff`() {
        val p = ReconnectPolicy(maxAttempts = 3)
        assertEquals(1_000L, p.nextDelayMillis())
        assertEquals(2_000L, p.nextDelayMillis())
        assertEquals(4_000L, p.nextDelayMillis())
        assertNull(p.nextDelayMillis())
        assertEquals(3, p.attempts)
    }

    @Test
    fun `successful connection restores the retry budget`() {
        val p = ReconnectPolicy(maxAttempts = 2)
        p.nextDelayMillis(); p.nextDelayMillis()
        assertNull(p.nextDelayMillis())
        p.onConnected()
        assertEquals(1_000L, p.nextDelayMillis())
    }

    @Test
    fun `zero attempts never retries`() {
        assertNull(ReconnectPolicy(maxAttempts = 0).nextDelayMillis())
    }

    @Test
    fun `backoff list shorter than attempts repeats the last delay`() {
        val p = ReconnectPolicy(maxAttempts = 3, backoffMillis = listOf(500L))
        assertEquals(listOf(500L, 500L, 500L), List(3) { p.nextDelayMillis() })
    }
}
