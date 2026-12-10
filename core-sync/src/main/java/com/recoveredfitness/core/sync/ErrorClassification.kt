package com.recoveredfitness.core.sync

import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.min

/**
 * What went wrong with a request. The kind decides what happens next (docs/architecture/synchronization-semantics.md):
 * [NETWORK], [TIMEOUT], [RATE_LIMITED] and [SERVER] are retried with bounded backoff and a retry budget; [UNAUTHORIZED] refreshes the session once and then
 * waits for a sign in; [FORBIDDEN] and [NOT_FOUND] are retried a few times ([RetryPolicy.refusalAttempts]) because proxies and gateways answer them transiently, then terminal;
 * [CONFLICT] and [VALIDATION] are terminal for the affected changes until the user retries.
 */
enum class FailureKind(val retryable: Boolean) {
    NETWORK(true), TIMEOUT(true), RATE_LIMITED(true), SERVER(true),
    UNAUTHORIZED(false), FORBIDDEN(false), NOT_FOUND(false), CONFLICT(false), VALIDATION(false);

    /** Refused for the whole request (account, server or route), as opposed to one change being invalid. */
    val requestLevel: Boolean get() = this == FORBIDDEN || this == NOT_FOUND || this == CONFLICT
}

object FailureClassifier {
    fun fromHttp(code: Int): FailureKind = when {
        code == 401 -> FailureKind.UNAUTHORIZED
        code == 403 -> FailureKind.FORBIDDEN
        code == 404 -> FailureKind.NOT_FOUND
        code == 408 -> FailureKind.TIMEOUT
        code == 409 -> FailureKind.CONFLICT
        code == 429 -> FailureKind.RATE_LIMITED
        code >= 500 -> FailureKind.SERVER
        else -> FailureKind.VALIDATION // 400, 413, 422 and every other client error
    }

    fun fromException(e: IOException): FailureKind = if (e is SocketTimeoutException) FailureKind.TIMEOUT else FailureKind.NETWORK

    /** Parses a Retry-After header: delay in seconds, or an HTTP date relative to [nowMillis]. Returns null when absent, malformed or not positive. */
    fun retryAfterMillis(header: String?, nowMillis: Long): Long? {
        val h = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        h.toLongOrNull()?.let { return if (it > 0) it.coerceAtMost(Long.MAX_VALUE / 1000) * 1000 else null }
        return try { (Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).parse(h)).toEpochMilli() - nowMillis).takeIf { it > 0 } } catch (e: Exception) { null }
    }
}

/**
 * Bounded exponential backoff with jitter and a per-operation retry budget. The delay before attempt n+1 is `base * 2^(n-1)` up to [capMillis], spread by
 * +/- [jitterFraction] using [random] (injected so tests are deterministic). A server's Retry-After is honoured as a minimum but never beyond [maxRetryAfterMillis].
 * An operation whose attempts reach [maxAttempts] is not retried again by the engine; it becomes a terminal failure the user can retry.
 */
class RetryPolicy(
    val baseMillis: Long = 30_000, val capMillis: Long = 128 * 30_000L, val maxAttempts: Int = 8, val jitterFraction: Double = 0.2,
    val maxRetryAfterMillis: Long = 6 * 3_600_000L, val refusalAttempts: Int = 3, private val random: () -> Double = { Math.random() }
) {
    init { require(baseMillis > 0 && capMillis >= baseMillis && maxAttempts >= 1 && jitterFraction in 0.0..1.0 && refusalAttempts in 1..maxAttempts) }

    /** Deterministic part of the delay after [attempts] failed attempts (1 for the first failure). */
    fun baseDelayMillis(attempts: Int): Long = min(capMillis, baseMillis shl (attempts - 1).coerceIn(0, 20))

    fun delayMillis(attempts: Int, retryAfterMillis: Long? = null): Long {
        val b = baseDelayMillis(attempts)
        val jittered = (b * (1.0 + jitterFraction * (2 * random().coerceIn(0.0, 1.0) - 1))).toLong().coerceAtLeast(1)
        return maxOf(jittered, min(retryAfterMillis ?: 0, maxRetryAfterMillis))
    }

    fun exhausted(attempts: Int): Boolean = attempts >= maxAttempts

    /** A 403 or 404 is often a proxy or gateway during a deployment, so it is retried [refusalAttempts] times before it is parked as terminal. */
    fun refusalExhausted(attempts: Int): Boolean = attempts >= refusalAttempts
}
