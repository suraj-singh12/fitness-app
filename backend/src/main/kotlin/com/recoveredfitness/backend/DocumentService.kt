package com.recoveredfitness.backend

import java.sql.ResultSet
import java.time.Clock
import java.time.OffsetDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Goals, workouts and plans: named JSON documents scoped to one user, plus the profile. Every write takes the next per-user document revision
 * (`sync_counters.last_doc_revision`), which is what [changes] pages over. Deleting leaves a tombstone so other devices can learn of it.
 */
class DocumentService(private val db: Db, private val config: AppConfig, private val clock: Clock) {
    companion object { val KINDS = mapOf("goals" to "goal", "workouts" to "workout", "plans" to "plan") }

    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    /** Next revision for this user. The counter row is locked until the transaction ends, so concurrent writers get distinct, gap-free numbers. */
    private fun nextRevision(c: java.sql.Connection, userId: UUID): Long {
        c.prepareStatement("INSERT INTO sync_counters (user_id) VALUES (?) ON CONFLICT DO NOTHING").use { it.setObject(1, userId); it.executeUpdate() }
        return c.prepareStatement("UPDATE sync_counters SET last_doc_revision = last_doc_revision + 1 WHERE user_id = ? RETURNING last_doc_revision").use { ps ->
            ps.setObject(1, userId); ps.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
        }
    }

    private fun toJson(rs: ResultSet) = JSONObject().put("id", rs.getString("id")).put("kind", rs.getString("kind")).put("name", rs.getString("name"))
        .put("data", JSONObject(rs.getString("data"))).put("version", rs.getInt("version")).put("revision", rs.getLong("revision"))
        .put("createdAt", rs.getObject("created_at", OffsetDateTime::class.java).toString()).put("updatedAt", rs.getObject("updated_at", OffsetDateTime::class.java).toString())

    private fun parse(body: JSONObject): Pair<String, JSONObject> {
        val name = body.opt("name") as? String ?: throw badRequest("name is required")
        if (name.isBlank() || name.length > 200) throw badRequest("name must be 1 to 200 characters")
        val data = if (body.has("data")) (body.opt("data") as? JSONObject ?: throw badRequest("data must be an object")) else JSONObject()
        return name to data
    }

    fun create(userId: UUID, kind: String, body: JSONObject): JSONObject {
        val (name, data) = parse(body)
        val id = body.optString("id", "").takeIf { it.isNotEmpty() }?.let { try { UUID.fromString(it) } catch (e: IllegalArgumentException) { throw badRequest("id must be a UUID") } } ?: UUID.randomUUID()
        return db.tx { c ->
            val revision = nextRevision(c, userId)
            val existing = c.prepareStatement("SELECT deleted FROM document_sync_history WHERE user_id=? AND kind=? AND id=?").use {
                it.setObject(1, userId); it.setString(2, kind); it.setObject(3, id)
                it.executeQuery().use { rows -> if (rows.next()) rows.getBoolean(1) else null }
            }
            if (existing == true) throw ApiException(409, "deleted", "this document id has been deleted")
            if (existing == false) throw ApiException(409, "exists", "a $kind with this id already exists")
            val count = c.prepareStatement("SELECT count(*) FROM user_documents WHERE user_id = ? AND kind = ? AND NOT deleted").use {
                it.setObject(1, userId); it.setString(2, kind); it.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
            }
            if (count >= config.maxDocumentsPerKind) throw ApiException(409, "quota_exceeded", "limit of ${config.maxDocumentsPerKind} ${kind}s reached")
            val t = now()
            c.prepareStatement("INSERT INTO user_documents (user_id, kind, id, name, data, version, revision, created_at, updated_at) VALUES (?,?,?,?,?::jsonb,1,?,?,?)").use {
                it.setObject(1, userId); it.setString(2, kind); it.setObject(3, id); it.setString(4, name); it.setString(5, data.toString())
                it.setLong(6, revision); it.setObject(7, t); it.setObject(8, t); it.executeUpdate()
            }
            fetch(c, userId, kind, id)!!
        }
    }

    private fun fetch(c: java.sql.Connection, userId: UUID, kind: String, id: UUID): JSONObject? =
        c.prepareStatement("SELECT * FROM user_documents WHERE user_id = ? AND kind = ? AND id = ? AND NOT deleted").use { ps ->
            ps.setObject(1, userId); ps.setString(2, kind); ps.setObject(3, id)
            ps.executeQuery().use { rs -> if (rs.next()) toJson(rs) else null }
        }

    fun get(userId: UUID, kind: String, id: UUID): JSONObject = db.tx { c -> fetch(c, userId, kind, id) ?: throw notFound("$kind not found") }

    fun update(userId: UUID, kind: String, id: UUID, body: JSONObject): JSONObject {
        val (name, data) = parse(body)
        val ifVersion = if (body.has("ifVersion")) body.optInt("ifVersion", -1).also { if (it < 1) throw badRequest("ifVersion must be a positive integer") } else null
        return db.tx { c ->
            // The revision is taken first. It locks the user's counter row, which serialises writers, and a rejected write rolls the number back.
            val revision = nextRevision(c, userId)
            val current = fetch(c, userId, kind, id)
            if (current == null) {
                // The weekly goal has a stable id. The client must have seen the exact deletion before it can set it again.
                if (kind == "goal" && ifVersion != null && restoreGoal(c, userId, id, ifVersion, name, data, revision)) {
                    return@tx fetch(c, userId, kind, id)!!
                }
                throw notFound("$kind not found")
            }
            if (ifVersion != null && current.getInt("version") != ifVersion) throw ApiException(409, "version_conflict", "ifVersion does not match the stored version")
            c.prepareStatement("UPDATE user_documents SET name = ?, data = ?::jsonb, version = version + 1, revision = ?, updated_at = ? WHERE user_id = ? AND kind = ? AND id = ?").use {
                it.setString(1, name); it.setString(2, data.toString()); it.setLong(3, revision); it.setObject(4, now()); it.setObject(5, userId); it.setString(6, kind); it.setObject(7, id); it.executeUpdate()
            }
            fetch(c, userId, kind, id)!!
        }
    }

    private fun restoreGoal(c: java.sql.Connection, userId: UUID, id: UUID, version: Int, name: String, data: JSONObject, revision: Long): Boolean {
        val t = now()
        val changed = c.prepareStatement(
            "UPDATE user_documents SET deleted=false,name=?,data=?::jsonb,version=version+1,revision=?,updated_at=? WHERE user_id=? AND kind='goal' AND id=? AND deleted AND version=?"
        ).use {
            it.setString(1, name); it.setString(2, data.toString()); it.setLong(3, revision); it.setObject(4, t)
            it.setObject(5, userId); it.setObject(6, id); it.setInt(7, version); it.executeUpdate()
        }
        if (changed > 0) return true
        return c.prepareStatement(
            "WITH removed AS (DELETE FROM document_deletions WHERE user_id=? AND kind='goal' AND id=? AND version=? RETURNING user_id,kind,id,version) " +
                "INSERT INTO user_documents(user_id,kind,id,name,data,version,revision,created_at,updated_at) SELECT user_id,kind,id,?,?::jsonb,version+1,?,?,? FROM removed"
        ).use {
            it.setObject(1, userId); it.setObject(2, id); it.setInt(3, version); it.setString(4, name); it.setString(5, data.toString())
            it.setLong(6, revision); it.setObject(7, t); it.setObject(8, t); it.executeUpdate() > 0
        }
    }

    fun delete(userId: UUID, kind: String, id: UUID) {
        db.tx { c ->
            val revision = nextRevision(c, userId)
            if (fetch(c, userId, kind, id) == null) throw notFound("$kind not found")
            c.prepareStatement("UPDATE user_documents SET deleted = true, name = '', data = '{}'::jsonb, version = version + 1, revision = ?, updated_at = ? WHERE user_id = ? AND kind = ? AND id = ?").use {
                it.setLong(1, revision); it.setObject(2, now()); it.setObject(3, userId); it.setString(4, kind); it.setObject(5, id); it.executeUpdate()
            }
        }
    }

    fun list(userId: UUID, kind: String, limit: Int, cursor: String?, q: String?, updatedSinceMillis: Long?): JSONObject {
        if (limit !in 1..100) throw badRequest("limit must be between 1 and 100")
        val after = cursor?.let { Paging.decodeDoc(it) }
        return db.tx { c ->
            val sql = StringBuilder("SELECT * FROM user_documents WHERE user_id = ? AND kind = ? AND NOT deleted")
            val args = ArrayList<Any>().apply { add(userId); add(kind) }
            if (!q.isNullOrBlank()) { sql.append(" AND name ILIKE ? ESCAPE '\\'"); args.add("%" + Paging.escapeLike(q) + "%") }
            if (updatedSinceMillis != null) { sql.append(" AND updated_at >= ?"); args.add(OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(updatedSinceMillis), java.time.ZoneOffset.UTC)) }
            if (after != null) { sql.append(" AND (created_at, id) > (?, ?)"); args.add(after.first); args.add(after.second) }
            sql.append(" ORDER BY created_at, id LIMIT ?"); args.add(limit + 1)
            val rows = c.prepareStatement(sql.toString()).use { ps ->
                args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
                ps.executeQuery().use { rs -> val l = ArrayList<JSONObject>(); while (rs.next()) l.add(toJson(rs)); l }
            }
            val page = rows.take(limit)
            JSONObject().put("items", JSONArray(page)).put("nextCursor", if (rows.size > limit) page.last().let { Paging.encodeDoc(it.getString("createdAt"), it.getString("id")) } else JSONObject.NULL)
        }
    }

    // ---- profile ----

    private val profileFields: Map<String, (Any?) -> Unit> = mapOf(
        "displayName" to { v -> if (v !is String || v.isBlank() || v.length > 100) throw badRequest("displayName must be 1 to 100 characters") },
        "birthYear" to { v -> if (v !is Int || v !in 1900..OffsetDateTime.now(clock).year) throw badRequest("birthYear out of range") },
        "weightKg" to range(20.0, 400.0), "heightCm" to range(50.0, 260.0),
        "restingHeartRate" to range(20.0, 120.0), "maxHeartRate" to range(100.0, 250.0),
        "ftpWatts" to range(50.0, 700.0), "thresholdPaceSecondsPerKm" to range(120.0, 900.0),
        "sex" to { v -> if (v != "MALE" && v != "FEMALE") throw badRequest("sex must be MALE or FEMALE") },
        "preferredUnits" to { v -> if (v != "METRIC" && v != "IMPERIAL") throw badRequest("preferredUnits must be METRIC or IMPERIAL") }
    )

    private fun range(lo: Double, hi: Double): (Any?) -> Unit = { v -> if (v !is Number || v.toDouble() < lo || v.toDouble() > hi) throw badRequest("value must be between $lo and $hi") }

    fun getProfile(userId: UUID): JSONObject = db.tx { c -> readProfile(c, userId) }

    private fun readProfile(c: java.sql.Connection, userId: UUID): JSONObject =
        c.prepareStatement("SELECT data, version, updated_at, revision FROM profiles WHERE user_id = ?").use { ps ->
            ps.setObject(1, userId)
            ps.executeQuery().use { rs ->
                if (rs.next()) JSONObject().put("profile", JSONObject(rs.getString(1))).put("version", rs.getInt(2)).put("updatedAt", rs.getObject(3, OffsetDateTime::class.java).toString()).put("revision", rs.getLong(4))
                else JSONObject().put("profile", JSONObject()).put("version", 0).put("updatedAt", JSONObject.NULL).put("revision", 0)
            }
        }

    /** Replaces the profile. An optional `ifVersion` (0 means "no profile yet") makes the write conditional, so a device cannot overwrite a newer profile unseen. */
    fun putProfile(userId: UUID, input: JSONObject): JSONObject {
        val body = JSONObject(input.toString())
        val ifVersion = if (body.has("ifVersion")) body.opt("ifVersion").let { if (it is Int && it >= 0) it else throw badRequest("ifVersion must be a non-negative integer") }.also { body.remove("ifVersion") } else null
        for (k in body.keySet()) {
            val check = profileFields[k] ?: throw badRequest("unknown profile field $k")
            check(body.get(k))
        }
        return db.tx { c ->
            val revision = nextRevision(c, userId)
            if (ifVersion != null && readProfile(c, userId).getInt("version") != ifVersion) throw ApiException(409, "version_conflict", "ifVersion does not match the stored profile version")
            c.prepareStatement("INSERT INTO profiles (user_id, data, version, updated_at, revision) VALUES (?, ?::jsonb, 1, ?, ?) ON CONFLICT (user_id) DO UPDATE SET data = EXCLUDED.data, version = profiles.version + 1, updated_at = EXCLUDED.updated_at, revision = EXCLUDED.revision").use {
                it.setObject(1, userId); it.setString(2, body.toString()); it.setObject(3, now()); it.setLong(4, revision); it.executeUpdate()
            }
            readProfile(c, userId)
        }
    }

    /**
     * Documents and the profile changed after [since], oldest first (the change feed for everything that is not an activity). A profile is reported as
     * kind `profile`, id `profile`; a deleted document as `deleted: true` without data. Pages stay within one user.
     */
    fun changes(userId: UUID, since: Long, limit: Int): JSONObject {
        if (since < 0) throw badRequest("since must be >= 0")
        if (limit !in 1..200) throw badRequest("limit must be between 1 and 200")
        return db.tx { c ->
            val rows = ArrayList<JSONObject>()
            c.prepareStatement("SELECT revision, kind, id::text AS id, version, deleted, name, data, updated_at FROM document_sync_history WHERE user_id = ? AND revision > ? " +
                "UNION ALL SELECT revision, 'profile', 'profile', version, false, 'Profile', data, updated_at FROM profiles WHERE user_id = ? AND revision > ? ORDER BY revision LIMIT ?").use { ps ->
                ps.setObject(1, userId); ps.setLong(2, since); ps.setObject(3, userId); ps.setLong(4, since); ps.setInt(5, limit + 1)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val deleted = rs.getBoolean("deleted")
                        val e = JSONObject().put("revision", rs.getLong("revision")).put("kind", rs.getString("kind")).put("id", rs.getString("id")).put("version", rs.getInt("version")).put("deleted", deleted)
                            .put("updatedAt", rs.getObject("updated_at", OffsetDateTime::class.java).toString())
                        if (!deleted) e.put("name", rs.getString("name")).put("data", JSONObject(rs.getString("data")))
                        rows += e
                    }
                }
            }
            val page = rows.take(limit)
            JSONObject().put("schemaVersion", 1).put("changes", JSONArray(page)).put("nextRevision", page.lastOrNull()?.getLong("revision") ?: since).put("hasMore", rows.size > limit)
        }
    }
}
