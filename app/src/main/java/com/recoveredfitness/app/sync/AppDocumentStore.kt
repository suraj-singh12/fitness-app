package com.recoveredfitness.app.sync

import android.content.ContentValues
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.app.data.AthleteProfileStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.TrainingStore
import com.recoveredfitness.core.sync.DocKinds
import com.recoveredfitness.core.sync.DocumentSyncStore
import com.recoveredfitness.core.sync.LocalDoc
import java.util.UUID
import org.json.JSONObject

/**
 * Presents workouts, plans, the weekly distance goal and the athlete profile to the document sync as one store. The goal and the profile are single rows
 * on a device, so they travel as documents with fixed ids: every device derives the same goal id, which makes two devices edit the same server document
 * instead of creating two goals.
 */
class AppDocumentStore(
    private val database: RecoveredFitnessDatabase,
    private val training: TrainingStore,
    private val goals: GoalStore,
    private val profile: AthleteProfileStore,
    private val scope: () -> String = { "" }
) : DocumentSyncStore {
    constructor(database: RecoveredFitnessDatabase, scope: () -> String = { "" }) : this(
        database, TrainingStore(database, owner = scope), GoalStore(database, owner = scope),
        AthleteProfileStore(database, owner = scope), scope
    )
    companion object {
        val GOAL_ID: String = UUID.nameUUIDFromBytes("recovered-fitness:goal:weekly-distance".toByteArray()).toString()
        const val PROFILE_ID = "profile"
        const val GOAL_NAME = "Weekly distance"

        fun goalJson(meters: Double): String = JSONObject().put("period", "weekly").put("targetType", "distance_m").put("targetValue", meters).toString()
        fun goalMeters(data: String): Double? = runCatching { JSONObject(data).getDouble("targetValue") }.getOrNull()?.takeIf { it.isFinite() && it > 0 }

        fun profileJson(p: AthleteProfile): String = JSONObject().apply {
            p.maxHeartRate?.let { put("maxHeartRate", it) }; p.restingHeartRate?.let { put("restingHeartRate", it) }; p.ftpWatts?.let { put("ftpWatts", it) }
            p.thresholdPaceSecondsPerKm?.let { put("thresholdPaceSecondsPerKm", it) }; p.sex?.let { put("sex", it) }; p.birthYear?.let { put("birthYear", it) }
        }.toString()

        /** Reads a server profile. Fields this app does not keep (display name, weight) are ignored; values outside the app's own limits make the profile unusable. */
        fun profileFrom(data: String, currentYear: Int = java.time.Year.now().value): AthleteProfile? = runCatching {
            val j = JSONObject(data)
            fun i(k: String) = if (j.has(k) && !j.isNull(k)) j.getInt(k) else null
            AthleteProfile(i("maxHeartRate"), i("restingHeartRate"), i("ftpWatts"), i("thresholdPaceSecondsPerKm"), if (j.has("sex") && !j.isNull("sex")) j.getString("sex") else null, i("birthYear"))
        }.getOrNull()?.takeIf { it.validate(currentYear) == null }
    }

    override fun dirty(): List<LocalDoc> {
        val out = training.pending().map { LocalDoc(it.kind, it.id, it.name, it.data, it.serverVersion, it.deleted) }.toMutableList()
        goals.weeklyDistanceSync()?.takeIf { it.second }?.let { (version, _) -> goals.weeklyDistanceGoal()?.let { out += LocalDoc(DocKinds.GOAL, GOAL_ID, GOAL_NAME, goalJson(it.targetValue), version, false) } }
        profile.syncState()?.takeIf { it.second }?.let { (version, _) -> out += LocalDoc(DocKinds.PROFILE, PROFILE_ID, "Profile", profileJson(profile.load()), version, false) }
        return out
    }

    override fun isDirty(kind: String, id: String): Boolean = when (kind) {
        DocKinds.GOAL -> id == GOAL_ID && goals.weeklyDistanceSync()?.second == true
        DocKinds.PROFILE -> if (id == PROFILE_ID) profile.syncState()?.second == true else false
        else -> training.isDirty(kind, id)
    }

    override fun version(kind: String, id: String): Int? = when (kind) {
        DocKinds.GOAL -> if (id == GOAL_ID) goals.weeklyDistanceSync()?.first else null
        DocKinds.PROFILE -> if (id == PROFILE_ID) profile.syncState()?.first else null
        else -> training.version(kind, id)
    }

    override fun markSynced(sent: LocalDoc, version: Int) {
        when (sent.kind) {
            DocKinds.GOAL -> goalMeters(sent.data)?.let { goals.markWeeklySynced(version, it) }
            DocKinds.PROFILE -> profileFrom(sent.data)?.let { profile.markSynced(version, it) }
            else -> if (sent.deleted) training.markSynced(sent.kind, sent.id, version, sentDeleted = true) else training.markSynced(sent.kind, sent.id, version, sent.name, sent.data)
        }
    }

    override fun applyRemote(kind: String, id: String, name: String, data: String, version: Int): Boolean = when (kind) {
        DocKinds.GOAL -> if (id != GOAL_ID) false else goalMeters(data)?.let { goals.applyRemoteWeekly(it, version); true } ?: false
        DocKinds.PROFILE -> if (id != PROFILE_ID) false else profileFrom(data)?.let { profile.applyRemote(it, version); true } ?: false
        DocKinds.WORKOUT, DocKinds.PLAN -> training.applyRemote(kind, id, name, data, version)
        else -> false
    }

    override fun recordRemoteDeletion(kind: String, id: String, version: Int) {
        if (kind != DocKinds.GOAL || id != GOAL_ID) return
        database.writableDatabase.execSQL(
            "INSERT INTO sync_state(scope,key,value) VALUES(?,'goal_deleted_version',?) " +
                "ON CONFLICT(scope,key) DO UPDATE SET value=MAX(CAST(value AS INTEGER),CAST(excluded.value AS INTEGER))",
            arrayOf<Any>(scope(), version)
        )
    }

    override fun applyRemoteDelete(kind: String, id: String) {
        when (kind) {
            DocKinds.GOAL -> if (id == GOAL_ID) goals.removeWeekly()
            DocKinds.PROFILE -> if (id == PROFILE_ID) profile.remove()
            else -> training.applyRemoteDelete(kind, id)
        }
    }

    override fun keepAsConflictCopy(local: LocalDoc): String? =
        if (local.kind == DocKinds.WORKOUT || local.kind == DocKinds.PLAN) training.saveConflictCopy(local.kind, local.name, local.data) else null

    override var cursor: Long
        get() = database.readableDatabase.rawQuery("SELECT value FROM sync_state WHERE scope=? AND key='doc_cursor'", arrayOf(scope())).use { if (it.moveToFirst()) it.getString(0).toLong() else 0L }
        set(value) { database.writableDatabase.insertWithOnConflict("sync_state", null, ContentValues().apply { put("scope", scope()); put("key", "doc_cursor"); put("value", value.toString()) }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE) }
}
