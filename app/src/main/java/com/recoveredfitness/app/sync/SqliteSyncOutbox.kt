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

/** [SyncOutbox] in the app database (schema v10). Rows survive process death and reboots; completed rows are deleted. */
class SqliteSyncOutbox(private val database: RecoveredFitnessDatabase, private val nowMillis: () -> Long = System::currentTimeMillis) : SyncOutbox {
    override fun append(change: ChangeDto): Long = database.writableDatabase.insertOrThrow("sync_outbox", null, ContentValues().apply {
        put("activity_id", change.id); put("change_json", SyncContractJson.toJson(PushRequest(deviceId = change.deviceId, changes = listOf(change))).toString()); put("created_at", nowMillis())
    })

    override fun due(nowMillis: Long, limit: Int): List<OutboxEntry> {
        val out = ArrayList<OutboxEntry>()
        // Only the oldest unfinished entry of each activity is eligible, so changes of one activity keep their order.
        database.readableDatabase.rawQuery(
            "SELECT seq,activity_id,change_json,attempts,next_attempt_at,last_error FROM sync_outbox o WHERE state='PENDING' AND next_attempt_at<=? " +
                "AND seq=(SELECT MIN(seq) FROM sync_outbox x WHERE x.activity_id=o.activity_id AND x.state='PENDING') ORDER BY seq LIMIT ?", arrayOf(nowMillis.toString(), limit.toString())).use { c ->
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
    override fun counts(): OutboxCounts = database.readableDatabase.rawQuery("SELECT SUM(state='PENDING'), SUM(state='FAILED') FROM sync_outbox", null).use { c ->
        c.moveToFirst(); OutboxCounts(c.getInt(0), c.getInt(1))
    }

    override fun latestVersion(activityId: String): Int? = database.readableDatabase.rawQuery("SELECT version FROM sync_versions WHERE activity_id=?", arrayOf(activityId)).use { if (it.moveToFirst()) it.getInt(0) else null }
    override fun setLatestVersion(activityId: String, version: Int) {
        database.writableDatabase.insertWithOnConflict("sync_versions", null, ContentValues().apply { put("activity_id", activityId); put("version", version) }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    override var pullCursor: Long
        get() = database.readableDatabase.rawQuery("SELECT value FROM sync_state WHERE key='pull_cursor'", null).use { if (it.moveToFirst()) it.getString(0).toLong() else 0L }
        set(value) { database.writableDatabase.insertWithOnConflict("sync_state", null, ContentValues().apply { put("key", "pull_cursor"); put("value", value.toString()) }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE) }

    /** Drops the failed entries the user chose to discard. */
    fun clearFailed() { database.writableDatabase.delete("sync_outbox", "state='FAILED'", null) }
    fun hasEntryOrVersion(activityId: String): Boolean = latestVersion(activityId) != null
}
