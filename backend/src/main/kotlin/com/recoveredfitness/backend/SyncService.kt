package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.ActivityDto
import com.recoveredfitness.core.sync.ChangeDto
import com.recoveredfitness.core.sync.ChangeResult
import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.ChangesResponse
import com.recoveredfitness.core.sync.ConflictResolver
import com.recoveredfitness.core.sync.FeedEntry
import com.recoveredfitness.core.sync.MetadataDto
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.PushResponse
import com.recoveredfitness.core.sync.Resolution
import com.recoveredfitness.core.sync.ServerEntityState
import com.recoveredfitness.core.sync.SyncContractJson
import com.recoveredfitness.core.sync.ActivityTrainingDto
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.time.OffsetDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Applies the sync contract (docs/api/openapi.yaml, ADR 0008). Decisions come from the pure
 * [ConflictResolver]; this class only persists them and assigns per-user revisions.
 */
class SyncService(private val db: Db, private val clock: Clock, private val config: AppConfig = AppConfig(jdbcUrl = "", dbUser = "", dbPassword = "")) {
    companion object {
        const val MAX_CHANGES = 50
        const val MAX_POINTS_PER_STREAM = 500_000
        val TYPES = setOf("RUN", "RIDE", "WALK", "HIKE", "OTHER", "TRAIL_RUN", "INDOOR_RUN", "GRAVEL_RIDE", "MOUNTAIN_BIKE", "E_BIKE", "INDOOR_RIDE", "WORKOUT")
        private val ID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        fun validId(id: String) = ID.matches(id)
    }

    private fun now(): OffsetDateTime = OffsetDateTime.now(clock)

    private data class Stored(val version: Int, val revision: Long, val deleted: Boolean, val hash: String, val meta: MetadataDto, val training: ActivityTrainingDto?)

    fun push(userId: UUID, request: PushRequest): PushResponse {
        if (request.changes.size > MAX_CHANGES) throw badRequest("at most $MAX_CHANGES changes per push")
        val results = db.tx { c ->
            // Serialises concurrent pushes of the same user so revisions are strictly increasing and gap free.
            c.prepareStatement("INSERT INTO sync_counters (user_id) VALUES (?) ON CONFLICT DO NOTHING").use { it.setObject(1, userId); it.executeUpdate() }
            c.prepareStatement("SELECT last_revision FROM sync_counters WHERE user_id = ? FOR UPDATE").use { it.setObject(1, userId); it.executeQuery().use { rs -> rs.next() } }
            val usage = Usage()
            request.changes.map { applyChange(c, userId, request.deviceId, it, usage) }
        }
        return PushResponse(results = results)
    }

    /** What the account already stores, read once per push after the counter lock is held, then kept current as the push creates activities. */
    private class Usage { var loaded = false; var activities = 0; var points = 0L }

    private fun usage(c: Connection, userId: UUID, u: Usage): Usage {
        if (!u.loaded) {
            c.prepareStatement("SELECT (SELECT count(*) FROM activities WHERE user_id = ? AND NOT deleted), (SELECT coalesce(sum(cardinality(t_millis)), 0) FROM activity_streams WHERE user_id = ?)").use { ps ->
                ps.setObject(1, userId); ps.setObject(2, userId)
                ps.executeQuery().use { rs -> rs.next(); u.activities = rs.getInt(1); u.points = rs.getLong(2) }
            }
            u.loaded = true
        }
        return u
    }

    private fun applyChange(c: Connection, userId: UUID, requestDevice: String, change: ChangeDto, used: Usage): ChangeResult {
        fun reject(reason: String) = ChangeResult(change.id, ChangeStatus.REJECTED, null, null, reason)
        if (!validId(change.id)) return reject("id must be a lower-case UUID version 4")
        if (change.deviceId != requestDevice) return reject("change deviceId differs from request deviceId")
        change.activity?.let { validate(it)?.let(::reject) }?.let { return it }
        val stored = load(c, userId, change.id)
        val state = stored?.let { ServerEntityState(it.version, it.deleted, it.hash, it.meta, it.training) }
        return when (val r = ConflictResolver.resolve(state, change)) {
            is Resolution.Reject -> reject(r.reason)
            Resolution.Duplicate -> ChangeResult(change.id, ChangeStatus.DUPLICATE, stored!!.version, stored.revision)
            Resolution.Create -> {
                val points = change.activity?.streams.orEmpty().sumOf { it.tMillis.size.toLong() }
                if (!change.deleted) {
                    val u = usage(c, userId, used)
                    if (u.activities >= config.maxActivitiesPerUser) return reject("quota exceeded: at most ${config.maxActivitiesPerUser} activities per account")
                    if (u.points + points > config.maxStreamPointsPerUser) return reject("quota exceeded: at most ${config.maxStreamPointsPerUser} stored stream points per account")
                    u.activities++; u.points += points
                }
                val rev = nextRevision(c, userId)
                if (change.deleted) insertTombstone(c, userId, change, rev) else insertActivity(c, userId, change.activity!!, rev)
                ChangeResult(change.id, ChangeStatus.ACCEPTED, 1, rev)
            }
            is Resolution.ApplyMetadata -> {
                val rev = nextRevision(c, userId); val a = change.activity!!
                c.prepareStatement("UPDATE activities SET name = ?, notes = ?, edited_at_millis = ?, edited_device_id = ?, version = ?, revision = ?, updated_at = ?, doc = CASE WHEN ?::jsonb IS NULL THEN doc ELSE jsonb_set(doc,'{training}',?::jsonb) END WHERE user_id = ? AND id = ?").use {
                    it.setString(1, a.name); it.setString(2, a.notes); it.setLong(3, a.editedAtMillis); it.setString(4, change.deviceId); it.setInt(5, r.newVersion); it.setLong(6, rev)
                    val training = r.training?.let(SyncContractJson::trainingJson)?.toString()
                    it.setObject(7, now()); it.setString(8, training); it.setString(9, training)
                    it.setObject(10, userId); it.setString(11, change.id); it.executeUpdate()
                }
                ChangeResult(change.id, if (r.conflict != null) ChangeStatus.CONFLICT_RESOLVED else ChangeStatus.ACCEPTED, r.newVersion, rev, null, r.conflict)
            }
            is Resolution.KeepServer -> ChangeResult(change.id, ChangeStatus.CONFLICT_RESOLVED, stored!!.version, stored.revision, null, r.conflict)
            is Resolution.ApplyDelete -> {
                val rev = nextRevision(c, userId)
                tombstone(c, userId, change, r.newVersion, rev)
                ChangeResult(change.id, ChangeStatus.ACCEPTED, r.newVersion, rev, if (r.concurrentEdit) "deleted over a newer server version" else null)
            }
        }
    }

    private fun validate(a: ActivityDto): String? = when {
        a.type !in TYPES -> "unknown activity type"
        a.endedAtMillis < a.startedAtMillis -> "endedAtMillis precedes startedAtMillis"
        (a.name?.length ?: 0) > 200 -> "name longer than 200 characters"
        (a.notes?.length ?: 0) > 5000 -> "notes longer than 5000 characters"
        a.streams.orEmpty().any { it.tMillis.size > MAX_POINTS_PER_STREAM } -> "stream longer than $MAX_POINTS_PER_STREAM points"
        a.streams.orEmpty().map { it.kind }.let { it.size != it.toSet().size } -> "duplicate stream kind"
        else -> null
    }

    private fun load(c: Connection, userId: UUID, id: String): Stored? =
        c.prepareStatement("SELECT version, revision, deleted, content_hash, name, notes, edited_at_millis, edited_device_id, doc->'training' AS training FROM activity_sync_history WHERE user_id = ? AND id = ?").use { ps ->
            ps.setObject(1, userId); ps.setString(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) Stored(rs.getInt(1), rs.getLong(2), rs.getBoolean(3), rs.getString(4), MetadataDto(rs.getString(5), rs.getString(6), rs.getLong(7), rs.getString(8)), rs.getString(9)?.let { SyncContractJson.trainingFromJson(JSONObject(it)) }) else null }
        }

    private fun nextRevision(c: Connection, userId: UUID): Long =
        c.prepareStatement("UPDATE sync_counters SET last_revision = last_revision + 1 WHERE user_id = ? RETURNING last_revision").use { it.setObject(1, userId); it.executeQuery().use { rs -> rs.next(); rs.getLong(1) } }

    private fun activityDoc(a: ActivityDto): JSONObject =
        SyncContractJson.toJson(ChangesResponse(changes = listOf(FeedEntry(0, a.id, 1, false, null, a.copy(streams = null))), nextRevision = 0, hasMore = false))
            .getJSONArray("changes").getJSONObject(0).getJSONObject("activity")

    private fun insertActivity(c: Connection, userId: UUID, a: ActivityDto, rev: Long) {
        val t = now()
        c.prepareStatement("INSERT INTO activities (user_id, id, version, revision, deleted, device_id, type, started_at_millis, ended_at_millis, name, notes, edited_at_millis, edited_device_id, content_hash, doc, created_at, updated_at) VALUES (?,?,1,?,false,?,?,?,?,?,?,?,?,?,?::jsonb,?,?)").use {
            it.setObject(1, userId); it.setString(2, a.id); it.setLong(3, rev); it.setString(4, a.deviceId); it.setString(5, a.type); it.setLong(6, a.startedAtMillis); it.setLong(7, a.endedAtMillis)
            it.setString(8, a.name); it.setString(9, a.notes); it.setLong(10, a.editedAtMillis); it.setString(11, a.deviceId); it.setString(12, a.contentHash); it.setString(13, activityDoc(a).toString())
            it.setObject(14, t); it.setObject(15, t); it.executeUpdate()
        }
        c.prepareStatement("INSERT INTO activity_streams (user_id, activity_id, kind, unit, source, t_millis, vals) VALUES (?,?,?,?,?,?,?)").use { ps ->
            for (s in a.streams.orEmpty()) {
                ps.setObject(1, userId); ps.setString(2, a.id); ps.setString(3, s.kind.name); ps.setString(4, s.unit); ps.setString(5, s.source)
                ps.setArray(6, c.createArrayOf("bigint", s.tMillis.toTypedArray())); ps.setArray(7, c.createArrayOf("float8", s.values.toTypedArray())); ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    private fun insertTombstone(c: Connection, userId: UUID, ch: ChangeDto, rev: Long) {
        val t = now(); val at = ch.deletedAtMillis ?: t.toInstant().toEpochMilli()
        c.prepareStatement("INSERT INTO activities (user_id, id, version, revision, deleted, deleted_at_millis, device_id, edited_at_millis, edited_device_id, content_hash, created_at, updated_at) VALUES (?,?,1,?,true,?,?,?,?,'',?,?)").use {
            it.setObject(1, userId); it.setString(2, ch.id); it.setLong(3, rev); it.setLong(4, at); it.setString(5, ch.deviceId); it.setLong(6, at); it.setString(7, ch.deviceId); it.setObject(8, t); it.setObject(9, t); it.executeUpdate()
        }
    }

    /** Turns a live row into a tombstone: personal content and streams are erased, the id, version and revision remain. */
    private fun tombstone(c: Connection, userId: UUID, ch: ChangeDto, version: Int, rev: Long) {
        val at = ch.deletedAtMillis ?: now().toInstant().toEpochMilli()
        c.prepareStatement("DELETE FROM activity_streams WHERE user_id = ? AND activity_id = ?").use { it.setObject(1, userId); it.setString(2, ch.id); it.executeUpdate() }
        c.prepareStatement("UPDATE activities SET deleted = true, deleted_at_millis = ?, version = ?, revision = ?, type = NULL, started_at_millis = NULL, ended_at_millis = NULL, name = NULL, notes = NULL, doc = NULL, content_hash = '', edited_at_millis = ?, edited_device_id = ?, updated_at = ? WHERE user_id = ? AND id = ?").use {
            it.setLong(1, at); it.setInt(2, version); it.setLong(3, rev); it.setLong(4, at); it.setString(5, ch.deviceId); it.setObject(6, now()); it.setObject(7, userId); it.setString(8, ch.id); it.executeUpdate()
        }
    }

    // ---- reading ----

    fun changes(userId: UUID, since: Long, limit: Int): JSONObject {
        if (since < 0) throw badRequest("since must be >= 0")
        if (limit !in 1..200) throw badRequest("limit must be between 1 and 200")
        return db.tx { c ->
            val rows = c.prepareStatement("SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activity_sync_history WHERE user_id = ? AND revision > ? ORDER BY revision LIMIT ?").use { ps ->
                ps.setObject(1, userId); ps.setLong(2, since); ps.setInt(3, limit + 1)
                ps.executeQuery().use { rs -> val l = ArrayList<JSONObject>(); while (rs.next()) l.add(entry(rs)); l }
            }
            var page = rows.take(limit)
            // Bound the page by stream points so one response cannot materialise an unbounded amount of JSON. The first change is always kept.
            val sizes = pointsFor(c, userId, page.filter { !it.getBoolean("deleted") }.map { it.getString("id") })
            var budget = 0L
            val keep = page.indexOfFirst { e -> budget += sizes[e.getString("id")] ?: 0L; budget > config.maxChangesPagePoints }.let { i -> when { i < 0 -> page.size; i == 0 -> 1; else -> i } }
            val cut = keep < page.size
            page = page.take(keep)
            val hasMore = rows.size > limit || cut
            val streams = streamsFor(c, userId, page.filter { !it.getBoolean("deleted") }.map { it.getString("id") })
            page.forEach { e -> streams[e.getString("id")]?.let { e.getJSONObject("activity").put("streams", it) } }
            JSONObject().put("schemaVersion", 1).put("changes", JSONArray(page)).put("nextRevision", page.lastOrNull()?.getLong("revision") ?: since).put("hasMore", hasMore)
        }
    }

    private fun pointsFor(c: Connection, userId: UUID, ids: List<String>): Map<String, Long> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<String, Long>()
        c.prepareStatement("SELECT activity_id, sum(cardinality(t_millis)) FROM activity_streams WHERE user_id = ? AND activity_id = ANY(?) GROUP BY activity_id").use { ps ->
            ps.setObject(1, userId); ps.setArray(2, c.createArrayOf("text", ids.toTypedArray()))
            ps.executeQuery().use { rs -> while (rs.next()) out[rs.getString(1)] = rs.getLong(2) }
        }
        return out
    }

    private fun entry(rs: ResultSet): JSONObject {
        val deleted = rs.getBoolean("deleted")
        val e = JSONObject().put("revision", rs.getLong("revision")).put("id", rs.getString("id")).put("version", rs.getInt("version")).put("deleted", deleted)
        if (deleted) return e.put("deletedAtMillis", rs.getLong("deleted_at_millis"))
        val doc = JSONObject(rs.getString("doc"))
        doc.put("name", rs.getString("name") ?: JSONObject.NULL).put("notes", rs.getString("notes") ?: JSONObject.NULL).put("editedAtMillis", rs.getLong("edited_at_millis"))
        return e.put("activity", doc)
    }

    private fun streamsFor(c: Connection, userId: UUID, ids: List<String>): Map<String, JSONArray> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<String, JSONArray>()
        c.prepareStatement("SELECT activity_id, kind, unit, source, t_millis, vals FROM activity_streams WHERE user_id = ? AND activity_id = ANY(?) ORDER BY activity_id, kind").use { ps ->
            ps.setObject(1, userId); ps.setArray(2, c.createArrayOf("text", ids.toTypedArray()))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    @Suppress("UNCHECKED_CAST") val t = rs.getArray(5).array as Array<Long?>
                    @Suppress("UNCHECKED_CAST") val v = rs.getArray(6).array as Array<Double?>
                    val s = JSONObject().put("kind", rs.getString(2)).put("unit", rs.getString(3)).put("tMillis", JSONArray(t.toList())).put("values", JSONArray(v.map { it ?: JSONObject.NULL }))
                    rs.getString(4)?.let { s.put("source", it) }
                    out.getOrPut(rs.getString(1)) { JSONArray() }.put(s)
                }
            }
        }
        return out
    }

    /** One activity as a feed entry, optionally with streams. Tombstones are reported as not found. */
    fun get(userId: UUID, id: String, includeStreams: Boolean): JSONObject = db.tx { c ->
        val e = c.prepareStatement("SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activities WHERE user_id = ? AND id = ?").use { ps ->
            ps.setObject(1, userId); ps.setString(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) entry(rs) else null }
        }
        if (e == null || e.getBoolean("deleted")) throw notFound("activity not found")
        if (includeStreams) streamsFor(c, userId, listOf(id))[id]?.let { e.getJSONObject("activity").put("streams", it) }
        e
    }

    fun list(userId: UUID, limit: Int, cursor: String?, type: String?, from: Long?, to: Long?, q: String?): JSONObject {
        if (limit !in 1..100) throw badRequest("limit must be between 1 and 100")
        if (type != null && type !in TYPES) throw badRequest("unknown type")
        val after = cursor?.let { Paging.decodeActivity(it) }
        return db.tx { c ->
            val sql = StringBuilder("SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc, started_at_millis FROM activities WHERE user_id = ? AND NOT deleted")
            val args = ArrayList<Any>().apply { add(userId) }
            if (type != null) { sql.append(" AND type = ?"); args.add(type) }
            if (from != null) { sql.append(" AND started_at_millis >= ?"); args.add(from) }
            if (to != null) { sql.append(" AND started_at_millis < ?"); args.add(to) }
            if (!q.isNullOrBlank()) { sql.append(" AND name ILIKE ? ESCAPE '\\'"); args.add("%" + Paging.escapeLike(q) + "%") }
            if (after != null) { sql.append(" AND (started_at_millis, id) < (?, ?)"); args.add(after.first); args.add(after.second) }
            sql.append(" ORDER BY started_at_millis DESC, id DESC LIMIT ?"); args.add(limit + 1)
            val items = c.prepareStatement(sql.toString()).use { ps ->
                args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
                ps.executeQuery().use { rs -> val l = ArrayList<Pair<JSONObject, Long>>(); while (rs.next()) l.add(entry(rs) to rs.getLong("started_at_millis")); l }
            }
            val page = items.take(limit)
            JSONObject().put("items", JSONArray(page.map { it.first })).put("nextCursor", if (items.size > limit) Paging.encodeActivity(page.last().second, page.last().first.getString("id")) else JSONObject.NULL)
        }
    }

    /** Loads the stored activity without streams as a DTO base for metadata edits through the REST API. */
    fun currentVersion(userId: UUID, id: String): Pair<Int, JSONObject> = db.tx { c ->
        val e = c.prepareStatement("SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activities WHERE user_id = ? AND id = ?").use { ps ->
            ps.setObject(1, userId); ps.setString(2, id); ps.executeQuery().use { rs -> if (rs.next()) entry(rs) else null }
        }
        if (e == null || e.getBoolean("deleted")) throw notFound("activity not found")
        e.getInt("version") to e.getJSONObject("activity")
    }
}

object Paging {
    private val enc = java.util.Base64.getUrlEncoder().withoutPadding()
    private val dec = java.util.Base64.getUrlDecoder()
    fun encodeActivity(startedAt: Long, id: String): String = enc.encodeToString("$startedAt|$id".toByteArray())
    fun decodeActivity(cursor: String): Pair<Long, String> = try {
        val s = String(dec.decode(cursor)).split("|", limit = 2); s[0].toLong() to s[1].also { require(it.isNotEmpty()) }
    } catch (e: Exception) { throw badRequest("invalid cursor") }
    fun encodeDoc(createdAtMicros: String, id: String): String = enc.encodeToString("$createdAtMicros|$id".toByteArray())
    fun decodeDoc(cursor: String): Pair<OffsetDateTime, UUID> = try {
        val s = String(dec.decode(cursor)).split("|", limit = 2); OffsetDateTime.parse(s[0]) to UUID.fromString(s[1])
    } catch (e: Exception) { throw badRequest("invalid cursor") }
    fun escapeLike(q: String) = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
