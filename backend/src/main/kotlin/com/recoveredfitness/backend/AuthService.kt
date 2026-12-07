package com.recoveredfitness.backend

import java.sql.Connection
import java.sql.SQLException
import java.time.Clock
import java.time.OffsetDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class Principal(val userId: UUID, val sessionId: UUID)

class AuthService(private val db: Db, private val config: AppConfig, private val hasher: PasswordHasher, private val clock: Clock) {
    private val emailPattern = Regex("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9.-]{1,190}\\.[A-Za-z]{2,24}$")
    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    fun register(email: String, password: String): UUID {
        val normalized = normalizeEmail(email)
        PasswordHasher.validate(password)
        val id = UUID.randomUUID()
        val hash = hasher.hash(password)
        try {
            db.tx { c ->
                c.prepareStatement("INSERT INTO users (id, email, password_hash, created_at) VALUES (?, ?, ?, ?)").use {
                    it.setObject(1, id); it.setString(2, normalized); it.setString(3, hash); it.setObject(4, now()); it.executeUpdate()
                }
                c.prepareStatement("INSERT INTO sync_counters (user_id) VALUES (?)").use { it.setObject(1, id); it.executeUpdate() }
            }
        } catch (e: SQLException) {
            if (e.sqlState == "23505") throw ApiException(409, "account_exists", "an account with this email already exists")
            throw e
        }
        return id
    }

    fun login(email: String, password: String, deviceLabel: String?): JSONObject {
        val normalized = normalizeEmail(email)
        val row = db.tx { c ->
            c.prepareStatement("SELECT id, password_hash FROM users WHERE lower(email) = ?").use { ps ->
                ps.setString(1, normalized)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getObject(1, UUID::class.java) to rs.getString(2) else null }
            }
        }
        if (!hasher.verify(password, row?.second) || row == null) throw unauthorized("invalid credentials")
        val tokens = db.tx { c -> createSession(c, row.first, deviceLabel?.take(100)) }
        return tokens
    }

    private fun createSession(c: Connection, userId: UUID, label: String?): JSONObject {
        val access = Tokens.newToken(); val refresh = Tokens.newToken(); val sessionId = UUID.randomUUID(); val t = now()
        c.prepareStatement("INSERT INTO sessions (id, user_id, device_label, access_hash, refresh_hash, access_expires_at, refresh_expires_at, created_at) VALUES (?,?,?,?,?,?,?,?)").use {
            it.setObject(1, sessionId); it.setObject(2, userId); it.setString(3, label); it.setBytes(4, Tokens.digest(access)); it.setBytes(5, Tokens.digest(refresh))
            it.setObject(6, t.plusSeconds(config.accessTtlSeconds)); it.setObject(7, t.plusSeconds(config.refreshTtlSeconds)); it.setObject(8, t); it.executeUpdate()
        }
        return tokenJson(userId, sessionId, access, refresh)
    }

    private fun tokenJson(userId: UUID, sessionId: UUID, access: String, refresh: String) = JSONObject().put("tokenType", "Bearer")
        .put("accessToken", access).put("refreshToken", refresh).put("expiresInSeconds", config.accessTtlSeconds).put("sessionId", sessionId.toString()).put("userId", userId.toString())

    /** Rotates both tokens. Presenting an already rotated refresh token revokes the whole session (token theft signal). */
    fun refresh(refreshToken: String): JSONObject {
        val digest = Tokens.digest(refreshToken)
        var failure: ApiException? = null
        val result = db.tx { c ->
            val current = c.prepareStatement("SELECT id, user_id, refresh_expires_at, revoked_at FROM sessions WHERE refresh_hash = ? FOR UPDATE").use { ps ->
                ps.setBytes(1, digest)
                ps.executeQuery().use { rs -> if (rs.next()) Triple(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getObject(3, OffsetDateTime::class.java) to (rs.getObject(4) != null)) else null }
            }
            if (current == null) {
                // A rotated-out token. Within the grace period its holder is most likely a client that lost the response or raced another run, so it
                // gets the next pair. Outside it, or after the session was revoked, the replay is treated as theft and the session is revoked.
                val prior = c.prepareStatement("SELECT id, user_id, refresh_hash, refresh_expires_at, revoked_at, last_refreshed_at FROM sessions WHERE previous_refresh_hash = ? FOR UPDATE").use { ps ->
                    ps.setBytes(1, digest)
                    ps.executeQuery().use { rs -> if (rs.next()) Prior(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getBytes(3), rs.getObject(4, OffsetDateTime::class.java), rs.getObject(5) != null, rs.getObject(6, OffsetDateTime::class.java)) else null }
                }
                val within = prior != null && !prior.revoked && prior.refreshExpiresAt.isAfter(now()) && prior.lastRefreshedAt != null &&
                    config.refreshReuseGraceSeconds > 0 && !now().isAfter(prior.lastRefreshedAt.plusSeconds(config.refreshReuseGraceSeconds))
                if (within) rotate(c, prior!!.sessionId, prior.userId, prior.currentRefreshHash)
                else {
                    c.prepareStatement("UPDATE sessions SET revoked_at = ? WHERE previous_refresh_hash = ? AND revoked_at IS NULL").use { it.setObject(1, now()); it.setBytes(2, digest); it.executeUpdate() }
                    failure = unauthorized("invalid refresh token")
                    null
                }
            } else if (current.third.second || !current.third.first.isAfter(now())) {
                failure = unauthorized("refresh token expired or revoked")
                null
            } else rotate(c, current.first, current.second, digest)
        }
        failure?.let { throw it }
        return result!!
    }

    private class Prior(val sessionId: UUID, val userId: UUID, val currentRefreshHash: ByteArray, val refreshExpiresAt: OffsetDateTime, val revoked: Boolean, val lastRefreshedAt: OffsetDateTime?)

    /** Issues a new pair for the session; [replacedRefreshHash] becomes the previous token, so a holder of the pair it replaces is still recognised. */
    private fun rotate(c: Connection, sessionId: UUID, userId: UUID, replacedRefreshHash: ByteArray): JSONObject {
        val access = Tokens.newToken(); val refresh = Tokens.newToken(); val t = now()
        c.prepareStatement("UPDATE sessions SET access_hash = ?, refresh_hash = ?, previous_refresh_hash = ?, access_expires_at = ?, refresh_expires_at = ?, last_refreshed_at = ? WHERE id = ?").use {
            it.setBytes(1, Tokens.digest(access)); it.setBytes(2, Tokens.digest(refresh)); it.setBytes(3, replacedRefreshHash)
            it.setObject(4, t.plusSeconds(config.accessTtlSeconds)); it.setObject(5, t.plusSeconds(config.refreshTtlSeconds)); it.setObject(6, t); it.setObject(7, sessionId); it.executeUpdate()
        }
        return tokenJson(userId, sessionId, access, refresh)
    }

    fun authenticate(accessToken: String): Principal {
        val digest = Tokens.digest(accessToken)
        return db.tx { c ->
            c.prepareStatement("SELECT id, user_id FROM sessions WHERE access_hash = ? AND revoked_at IS NULL AND access_expires_at > ?").use { ps ->
                ps.setBytes(1, digest); ps.setObject(2, now())
                ps.executeQuery().use { rs -> if (rs.next()) Principal(rs.getObject(2, UUID::class.java), rs.getObject(1, UUID::class.java)) else throw unauthorized("invalid or expired token") }
            }
        }
    }

    fun logout(p: Principal) {
        db.tx { c -> c.prepareStatement("UPDATE sessions SET revoked_at = ? WHERE id = ? AND user_id = ? AND revoked_at IS NULL").use { it.setObject(1, now()); it.setObject(2, p.sessionId); it.setObject(3, p.userId); it.executeUpdate() } }
    }

    /** Revokes one of the caller's sessions, or with [sessionId] null every session except the current one. */
    fun revoke(p: Principal, sessionId: UUID?): Int = db.tx { c ->
        if (sessionId != null) {
            val n = c.prepareStatement("UPDATE sessions SET revoked_at = ? WHERE id = ? AND user_id = ? AND revoked_at IS NULL").use { it.setObject(1, now()); it.setObject(2, sessionId); it.setObject(3, p.userId); it.executeUpdate() }
            if (n == 0) throw notFound("session not found")
            n
        } else c.prepareStatement("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND id <> ? AND revoked_at IS NULL").use { it.setObject(1, now()); it.setObject(2, p.userId); it.setObject(3, p.sessionId); it.executeUpdate() }
    }

    fun sessions(p: Principal): JSONArray = db.tx { c ->
        c.prepareStatement("SELECT id, device_label, created_at, last_refreshed_at FROM sessions WHERE user_id = ? AND revoked_at IS NULL AND refresh_expires_at > ? ORDER BY created_at").use { ps ->
            ps.setObject(1, p.userId); ps.setObject(2, now())
            ps.executeQuery().use { rs ->
                val out = JSONArray()
                while (rs.next()) out.put(JSONObject().put("id", rs.getString(1)).put("deviceLabel", rs.getString(2) ?: JSONObject.NULL).put("createdAt", rs.getObject(3, OffsetDateTime::class.java).toString())
                    .put("lastRefreshedAt", rs.getObject(4, OffsetDateTime::class.java)?.toString() ?: JSONObject.NULL).put("current", rs.getString(1) == p.sessionId.toString()))
                out
            }
        }
    }

    fun account(p: Principal): JSONObject = db.tx { c ->
        c.prepareStatement("SELECT email, created_at FROM users WHERE id = ?").use { ps ->
            ps.setObject(1, p.userId)
            ps.executeQuery().use { rs -> if (rs.next()) JSONObject().put("id", p.userId.toString()).put("email", rs.getString(1)).put("createdAt", rs.getObject(2, OffsetDateTime::class.java).toString()) else throw unauthorized() }
        }
    }

    /** Hard delete: the foreign keys cascade to sessions, activities, streams, profile and documents. */
    fun deleteAccount(p: Principal, password: String) {
        val hash = db.tx { c -> c.prepareStatement("SELECT password_hash FROM users WHERE id = ?").use { ps -> ps.setObject(1, p.userId); ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null } } }
        if (!hasher.verify(password, hash)) throw ApiException(403, "forbidden", "password does not match")
        db.tx { c -> c.prepareStatement("DELETE FROM users WHERE id = ?").use { it.setObject(1, p.userId); it.executeUpdate() } }
    }

    private fun normalizeEmail(email: String): String {
        val e = email.trim().lowercase()
        if (e.length > 254 || !emailPattern.matches(e)) throw badRequest("invalid email address")
        return e
    }
}
