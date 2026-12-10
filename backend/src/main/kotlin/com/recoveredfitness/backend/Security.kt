package com.recoveredfitness.backend

import at.favre.lib.crypto.bcrypt.BCrypt
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

class PasswordHasher(private val cost: Int) {
    // Verified against when the account does not exist, so response time does not reveal which emails are registered.
    private val dummy = BCrypt.withDefaults().hashToString(cost, "dummy-password-never-valid".toCharArray())

    fun hash(password: String): String = BCrypt.withDefaults().hashToString(cost, password.toCharArray())
    fun verify(password: String, hash: String?): Boolean = BCrypt.verifyer().verify(password.toCharArray(), hash ?: dummy).verified && hash != null

    companion object {
        const val MIN_LENGTH = 10
        const val MAX_BYTES = 72 // bcrypt ignores input beyond 72 bytes
        fun validate(password: String) {
            if (password.length < MIN_LENGTH) throw badRequest("password must be at least $MIN_LENGTH characters")
            if (password.toByteArray(Charsets.UTF_8).size > MAX_BYTES) throw badRequest("password must be at most $MAX_BYTES bytes")
        }
    }
}

object Tokens {
    private val random = SecureRandom()
    /** 256 bit opaque token. Only its SHA-256 digest is stored, so a database leak does not expose usable tokens. */
    fun newToken(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    fun digest(token: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
}

/** Fixed window counter per key. In memory, so it limits one process; see docs/operations for multi-instance guidance. */
class RateLimiter(private val clock: () -> Long = System::currentTimeMillis, private val windowMillis: Long = 60_000) {
    private class Window(val start: Long, var count: Int)
    private val windows = ConcurrentHashMap<String, Window>()

    /** Seconds until the window resets when [key] has already reached [limit], otherwise 0. Does not count a request. */
    fun peek(key: String, limit: Int): Long {
        val w = windows[key] ?: return 0
        val now = clock()
        return if (now - w.start >= windowMillis || w.count < limit) 0 else ((w.start + windowMillis - now) / 1000).coerceAtLeast(1)
    }

    /** Returns 0 when allowed, otherwise the number of seconds until the window resets. */
    fun check(key: String, limit: Int): Long {
        val now = clock()
        if (windows.size > 50_000) windows.entries.removeIf { now - it.value.start >= windowMillis }
        var retry = 0L
        windows.compute(key) { _, w ->
            val cur = if (w == null || now - w.start >= windowMillis) Window(now, 0) else w
            if (cur.count >= limit) retry = ((cur.start + windowMillis - now) / 1000).coerceAtLeast(1) else cur.count++
            cur
        }
        return retry
    }
}
