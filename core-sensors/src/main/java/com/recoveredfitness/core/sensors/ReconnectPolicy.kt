package com.recoveredfitness.core.sensors

/**
 * Bounded retry with backoff for an unexpectedly lost sensor connection. Pure logic so it is testable without Bluetooth.
 * Retries stop after [maxAttempts] consecutive failures; a successful connection resets the count.
 */
class ReconnectPolicy(val maxAttempts: Int = 3, private val backoffMillis: List<Long> = listOf(1_000L, 2_000L, 4_000L)) {
    init { require(maxAttempts >= 0 && backoffMillis.isNotEmpty()) { "invalid reconnect policy" } }

    var attempts: Int = 0
        private set

    fun onConnected() { attempts = 0 }
    fun reset() { attempts = 0 }

    /** Delay before the next attempt, or null when the budget is exhausted and the caller must report failure. */
    fun nextDelayMillis(): Long? {
        if (attempts >= maxAttempts) return null
        val delay = backoffMillis[minOf(attempts, backoffMillis.lastIndex)]
        attempts++
        return delay
    }

    companion object {
        const val SCAN_TIMEOUT_MILLIS = 10_000L
        const val CONNECT_TIMEOUT_MILLIS = 15_000L
        /** A heart-rate reading older than this is shown as stale rather than current. */
        const val STALE_MEASUREMENT_MILLIS = 10_000L
    }
}
