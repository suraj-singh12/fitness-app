package com.recoveredfitness.app.sync

import android.content.ContentValues
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.core.sync.ChangeDto
import com.recoveredfitness.core.sync.OutboxCounts
import com.recoveredfitness.core.sync.OutboxEntry
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.SyncContractJson
import com.recoveredfitness.core.sync.SyncOutbox
import org.json.JSONObject

/**
 * [SyncOutbox] in the app database (schema v10, scoped by account and server in v14). Rows survive process death and reboots; completed rows are deleted.
 * Every query is limited to the current [scope], so a queue, the known server versions and the pull cursor of one account are never used for another.
 */
class SqliteSyncOutbox(private val database: RecoveredFitnessDatabase, private val scope: () -> String = { "" }, private val nowMillis: () -> Long = System::currentTimeMillis) : SyncOutbox {
    override fun append(change: ChangeDto): Long = database.writableDatabase.insertOrThrow("sync_outbox", null, ContentValues().apply {
        put("scope", scope()); put("activity_id", change.id); put("change_json", SyncContractJson.toJson(PushRequest(deviceId = change.deviceId, changes = listOf(change))).toString()); put("created_at", nowMillis())
    })

    override fun due(nowMillis: Long, limit: Int): List<OutboxEntry> {
        val out = ArrayList<OutboxEntry>()
        // Only the oldest unfinished entry of each activity is eligible, so changes of one activity keep their order.
        database.readableDatabase.rawQuery(
            "SELECT seq,activity_id,change_json,attempts,next_attempt_at,last_error FROM sync_outbox o WHERE scope=? AND state='PENDING' AND next_attempt_at<=? " +
                "AND seq=(SELECT MIN(seq) FROM sync_outbox x WHERE x.scope=o.scope AND x.activity_id=o.activity_id AND x.state='PENDING') " +
                // A failed change blocks later changes of the same activity, so the server never sees them out of order.
                "AND NOT EXISTS (SELECT 1 FROM sync_outbox f WHERE f.scope=o.scope AND f.activity_id=o.activity_id AND f.state='FAILED') ORDER BY seq LIMIT ?", arrayOf(scope(), nowMillis.toString(), limit.toString())).use { c ->
            while (c.moveToNext()) out += OutboxEntry(c.getLong(0), c.getString(1), SyncContractJson.pushRequest(JSONObject(c.getString(2))).changes.single(), c.getInt(3), c.getLong(4), if (c.isNull(5)) null else c.getString(5))
        }
        return out
    }

    override fun complete(seq: Long) { database.writableDatabase.delete("sync_outbox", "seq=?", arrayOf(seq.toString())) }
    override fun reschedule(seq: Long, attempts: Int, nextAttemptAtMillis: Long, error: String) {
        database.writableDatabase.update("sync_outbox", ContentValues().apply { put("attempts", attempts); put("next_attempt_at", nextAttemptAtMillis); put("last_error", error) }, "seq=?", arrayOf(seq.toString()))
    }
    override fun fail(seq: Long, error: String) {
        database.writableDatabase.update("sync_outbox", ContentValues().apply { put("state", "FAILED"); put("last_error", error) }, "seq=?", arrayOf(seq.toString()))
    }
    override fun retryFailed(): Int {
        val v = ContentValues().apply { put("state", "PENDING"); put("attempts", 0); put("next_attempt_at", 0); putNull("last_error") }
        return database.writableDatabase.update("sync_outbox", v, "scope=? AND state='FAILED'", arrayOf(scope()))
    }
    override fun earliestAttempt(seqs: List<Long>): Long? = if (seqs.isEmpty()) null else
        database.readableDatabase.rawQuery("SELECT MIN(next_attempt_at) FROM sync_outbox WHERE state='PENDING' AND seq IN (${seqs.joinToString(",")})", null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    /** Descriptions of the failed entries (activity id and the classified error) for the Sync screen. */
    fun failures(limit: Int = 20): List<Pair<String, String>> = database.readableDatabase.rawQuery("SELECT activity_id, COALESCE(last_error,'') FROM sync_outbox WHERE scope=? AND state='FAILED' ORDER BY seq LIMIT ?", arrayOf(scope(), limit.toString())).use { c ->
        val out = ArrayList<Pair<String, String>>(); while (c.moveToNext()) out += c.getString(0) to c.getString(1); out
    }

    override fun counts(): OutboxCounts = database.readableDatabase.rawQuery("SELECT COALESCE(SUM(state='PENDING'),0), COALESCE(SUM(state='FAILED'),0) FROM sync_outbox WHERE scope=?", arrayOf(scope())).use { c ->
        c.moveToFirst(); OutboxCounts(c.getInt(0), c.getInt(1))
    }

    override fun latestVersion(activityId: String): Int? = database.readableDatabase.rawQuery("SELECT version FROM sync_versions WHERE scope=? AND activity_id=?", arrayOf(scope(), activityId)).use { if (it.moveToFirst()) it.getInt(0) else null }
    override fun setLatestVersion(activityId: String, version: Int) {
        database.writableDatabase.insertWithOnConflict("sync_versions", null, ContentValues().apply { put("scope", scope()); put("activity_id", activityId); put("version", version) }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    override var pullCursor: Long
        get() = database.readableDatabase.rawQuery("SELECT value FROM sync_state WHERE scope=? AND key='pull_cursor'", arrayOf(scope())).use { if (it.moveToFirst()) it.getString(0).toLong() else 0L }
        set(value) { database.writableDatabase.insertWithOnConflict("sync_state", null, ContentValues().apply { put("scope", scope()); put("key", "pull_cursor"); put("value", value.toString()) }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE) }

    /** Drops the failed entries the user chose to discard. */
    fun clearFailed() { database.writableDatabase.delete("sync_outbox", "scope=? AND state='FAILED'", arrayOf(scope())) }
    fun hasPendingChange(id: String): Boolean = database.readableDatabase.rawQuery(
        "SELECT 1 FROM sync_outbox WHERE scope=? AND activity_id=? LIMIT 1", arrayOf(scope(), id)
    ).use { it.moveToFirst() }

    fun hasEntryOrVersion(activityId: String): Boolean = latestVersion(activityId) != null
}
