package com.recoveredfitness.app.sync

import android.content.ContentValues
import com.recoveredfitness.app.data.RecoveredFitnessDatabase

/** What the local-only activities hold, shown to the user before anything is uploaded. */
data class MigrationPreview(
    val activities: Int, val withLocation: Int, val withHeartRate: Int, val withPowerOrCadence: Int, val withNotes: Int,
    val workouts: Int, val plans: Int, val hasGoal: Boolean, val hasProfile: Boolean
) {
    val documents: Int get() = workouts + plans + (if (hasGoal) 1 else 0) + (if (hasProfile) 1 else 0)
    val isEmpty: Boolean get() = activities == 0 && documents == 0
}

/**
 * Which activities belong to which account on which server (table `sync_membership`, schema v14; ADR 0015). An activity with no row anywhere is local-only:
 * it is never queued, uploaded or deleted remotely. A row means the account holds it, or the user agreed that it be sent to that account.
 */
class SyncMembership(private val database: RecoveredFitnessDatabase, private val scope: () -> String, private val nowMillis: () -> Long = System::currentTimeMillis) {
    fun isMember(activityId: String): Boolean = database.readableDatabase.rawQuery("SELECT 1 FROM sync_membership WHERE scope=? AND activity_id=?", arrayOf(scope(), activityId)).use { it.moveToFirst() }

    fun add(activityId: String, origin: String) {
        database.writableDatabase.insertWithOnConflict("sync_membership", null, ContentValues().apply { put("scope", scope()); put("activity_id", activityId); put("origin", origin); put("at", nowMillis()) }, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** Saved activities that belong to no account at all. Activities kept from another account are not offered to this one. */
    fun localOnlyIds(): List<String> = database.readableDatabase.rawQuery("SELECT id FROM activities a WHERE NOT EXISTS (SELECT 1 FROM sync_membership m WHERE m.activity_id=a.id) ORDER BY started_at", null).use { c ->
        val out = ArrayList<String>(); while (c.moveToNext()) out += c.getString(0); out
    }

    fun localOnlyCount(): Int = localOnlyIds().size

    fun memberIds(): List<String> = database.readableDatabase.rawQuery("SELECT activity_id FROM sync_membership WHERE scope=?", arrayOf(scope())).use { c ->
        val out = ArrayList<String>(); while (c.moveToNext()) out += c.getString(0); out
    }

    fun preview(): MigrationPreview {
        val db = database.readableDatabase
        fun count(sql: String) = db.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
        val local = "FROM activities a WHERE NOT EXISTS (SELECT 1 FROM sync_membership m WHERE m.activity_id=a.id)"
        fun sensor(types: String) = count("SELECT COUNT(*) $local AND EXISTS (SELECT 1 FROM sensor_samples s WHERE s.recording_session_id=a.id AND s.sensor_type IN ($types))")
        return MigrationPreview(
            activities = count("SELECT COUNT(*) $local"),
            withLocation = count("SELECT COUNT(*) $local AND EXISTS (SELECT 1 FROM activity_points p WHERE p.activity_id=a.id)"),
            withHeartRate = sensor("'heart_rate'"), withPowerOrCadence = sensor("'power','cadence'"),
            withNotes = count("SELECT COUNT(*) $local AND (a.notes IS NOT NULL AND a.notes<>'')"),
            workouts = count("SELECT COUNT(*) FROM training_docs WHERE kind='workout' AND deleted=0 AND version=0"),
            plans = count("SELECT COUNT(*) FROM training_docs WHERE kind='plan' AND deleted=0 AND version=0"),
            hasGoal = count("SELECT COUNT(*) FROM goals WHERE version=0") > 0, hasProfile = count("SELECT COUNT(*) FROM athlete_profile WHERE version=0") > 0
        )
    }

    fun logConsent(activities: Int, documents: Int, categories: String) {
        database.writableDatabase.insertOrThrow("sync_consent_log", null, ContentValues().apply { put("scope", scope()); put("at", nowMillis()); put("activities", activities); put("documents", documents); put("categories", categories) })
    }

    fun consentCount(): Int = database.readableDatabase.rawQuery("SELECT COUNT(*) FROM sync_consent_log WHERE scope=?", arrayOf(scope())).use { it.moveToFirst(); it.getInt(0) }
}
