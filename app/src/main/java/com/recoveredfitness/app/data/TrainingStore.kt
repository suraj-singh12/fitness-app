package com.recoveredfitness.app.data

import android.content.ContentValues
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** JSON documents for workouts and plans. The same shape is what the backend stores in `data` for kinds `workout` and `plan`. */
object TrainingJson {
    fun workout(w: Workout): JSONObject = JSONObject().put("sport", w.sport.name).apply { w.notes?.let { put("notes", it) } }.put("blocks", JSONArray().apply {
        w.blocks.forEach { b -> put(JSONObject().put("repeats", b.repeats).put("steps", JSONArray().apply { b.steps.forEach { put(step(it)) } })) }
    })

    private fun step(s: WorkoutStep) = JSONObject().put("kind", s.kind.name).put("target", s.targetKind.name).apply {
        s.durationSeconds?.let { put("durationSeconds", it) }; s.distanceMeters?.let { put("distanceMeters", it) }
        s.targetLow?.let { put("targetLow", it) }; s.targetHigh?.let { put("targetHigh", it) }
    }

    fun workout(id: String, name: String, data: JSONObject): Workout = Workout(id, name, ActivityType.parse(data.getString("sport")),
        data.getJSONArray("blocks").let { arr -> (0 until arr.length()).map { i ->
            val b = arr.getJSONObject(i); val steps = b.getJSONArray("steps")
            WorkoutBlock(b.getInt("repeats"), (0 until steps.length()).map { j -> step(steps.getJSONObject(j)) })
        } }, data.optString("notes").ifEmpty { null })

    private fun step(o: JSONObject) = WorkoutStep(StepKind.valueOf(o.getString("kind")), if (o.has("durationSeconds")) o.getInt("durationSeconds") else null,
        if (o.has("distanceMeters")) o.getDouble("distanceMeters") else null, TargetKind.valueOf(o.optString("target", "NONE")),
        if (o.has("targetLow")) o.getDouble("targetLow") else null, if (o.has("targetHigh")) o.getDouble("targetHigh") else null)

    /** `skipped` and `recoveryWeeks` are written only when set, so plans without them keep the shape older builds wrote and read. */
    fun plan(p: TrainingPlan): JSONObject = JSONObject().apply {
        p.startDate?.let { put("startDate", it.toString()) }
        if (p.recoveryWeekStarts.isNotEmpty()) put("recoveryWeeks", JSONArray(p.recoveryWeekStarts.sorted().map { it.toString() }))
    }.put("entries", JSONArray().apply {
        p.entries.forEach { put(JSONObject().put("id", it.id).put("date", it.date.toString()).put("workoutId", it.workoutId).apply { if (it.skipped) put("skipped", true) }) }
    })

    fun plan(id: String, name: String, data: JSONObject): TrainingPlan = TrainingPlan(id, name, data.getJSONArray("entries").let { arr -> (0 until arr.length()).map { i ->
        val e = arr.getJSONObject(i); PlanEntry(e.getString("id"), LocalDate.parse(e.getString("date")), e.getString("workoutId"), e.optBoolean("skipped", false))
    } }, data.optString("startDate").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
        data.optJSONArray("recoveryWeeks")?.let { arr -> (0 until arr.length()).map { LocalDate.parse(arr.getString(it)) }.toSet() }.orEmpty())
}

/** A document that has local changes the server has not accepted, or a tombstone to propagate. */
data class PendingDocument(val kind: String, val id: String, val name: String, val data: String, val serverVersion: Int, val deleted: Boolean)

/** Workouts and plans on the device. Rows are never rewritten in place by readers; edits mark the row dirty for the next sync. */
class TrainingStore(private val database: RecoveredFitnessDatabase, private val nowMillis: () -> Long = System::currentTimeMillis) {
    fun saveWorkout(w: Workout) = upsert("workout", w.id, w.name, TrainingJson.workout(w))
    fun savePlan(p: TrainingPlan) = upsert("plan", p.id, p.name, TrainingJson.plan(p))

    fun workouts(): List<Workout> = read("workout") { id, name, data -> TrainingJson.workout(id, name, data) }
    fun plans(): List<TrainingPlan> = read("plan") { id, name, data -> TrainingJson.plan(id, name, data) }
    fun workout(id: String): Workout? = workouts().firstOrNull { it.id == id }

    fun deleteWorkout(id: String) = tombstone("workout", id)
    fun deletePlan(id: String) = tombstone("plan", id)

    fun pending(): List<PendingDocument> {
        val out = mutableListOf<PendingDocument>()
        database.readableDatabase.rawQuery("SELECT kind,id,name,data,version,deleted FROM training_docs WHERE dirty=1 ORDER BY updated_at,kind,id", null).use { c ->
            while (c.moveToNext()) out += PendingDocument(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4), c.getInt(5) == 1)
        }
        return out
    }

    /**
     * Records that the server accepted a document at [serverVersion]. A tombstone that was accepted is removed for good. A live document only becomes
     * clean when it still holds what was sent ([sentName], [sentData]); an edit made during the request keeps it dirty.
     */
    fun markSynced(kind: String, id: String, serverVersion: Int, sentName: String? = null, sentData: String? = null) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM training_docs WHERE kind=? AND id=? AND deleted=1", arrayOf(kind, id))
            if (sentName == null || sentData == null) db.execSQL("UPDATE training_docs SET version=?, dirty=0 WHERE kind=? AND id=? AND deleted=0", arrayOf(serverVersion, kind, id))
            else db.execSQL("UPDATE training_docs SET version=?, dirty=CASE WHEN name=? AND data=? THEN 0 ELSE 1 END WHERE kind=? AND id=? AND deleted=0", arrayOf(serverVersion, sentName, sentData, kind, id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun isDirty(kind: String, id: String): Boolean = db1("SELECT dirty FROM training_docs WHERE kind=? AND id=?", kind, id) { it.getInt(0) == 1 } ?: false
    fun version(kind: String, id: String): Int? = db1("SELECT version FROM training_docs WHERE kind=? AND id=?", kind, id) { it.getInt(0) }

    private fun <T> db1(sql: String, kind: String, id: String, read: (android.database.Cursor) -> T): T? =
        database.readableDatabase.rawQuery(sql, arrayOf(kind, id)).use { if (it.moveToFirst()) read(it) else null }

    /** Takes the server's document as it is. Returns false, and stores nothing, when its data is not a valid workout or plan, so a bad remote row cannot break the lists. */
    fun applyRemote(kind: String, id: String, name: String, data: String, version: Int): Boolean {
        val valid = try {
            val json = JSONObject(data)
            if (kind == "workout") TrainingJson.workout(id, name, json) else TrainingJson.plan(id, name, json)
            true
        } catch (e: Exception) { false }
        if (!valid) return false
        database.writableDatabase.execSQL(
            "INSERT INTO training_docs(kind,id,name,data,version,updated_at,deleted,dirty) VALUES(?,?,?,?,?,?,0,0) " +
                "ON CONFLICT(kind,id) DO UPDATE SET name=excluded.name, data=excluded.data, version=excluded.version, updated_at=excluded.updated_at, deleted=0, dirty=0",
            arrayOf(kind, id, name, data, version, nowMillis()))
        return true
    }

    fun applyRemoteDelete(kind: String, id: String) { database.writableDatabase.execSQL("DELETE FROM training_docs WHERE kind=? AND id=?", arrayOf(kind, id)) }

    /** Saves a local edit that lost a conflict as a new document. Returns its id. */
    fun saveConflictCopy(kind: String, name: String, data: String, newId: String = java.util.UUID.randomUUID().toString()): String {
        upsert(kind, newId, "$name (this device)".take(200), JSONObject(data))
        return newId
    }

    private fun upsert(kind: String, id: String, name: String, data: JSONObject) {
        database.writableDatabase.execSQL(
            "INSERT INTO training_docs(kind,id,name,data,version,updated_at,deleted,dirty) VALUES(?,?,?,?,0,?,0,1) " +
                "ON CONFLICT(kind,id) DO UPDATE SET name=excluded.name, data=excluded.data, updated_at=excluded.updated_at, deleted=0, dirty=1",
            arrayOf(kind, id, name, data.toString(), nowMillis()))
    }

    private fun tombstone(kind: String, id: String) {
        val db = database.writableDatabase
        val version = db.rawQuery("SELECT version FROM training_docs WHERE kind=? AND id=?", arrayOf(kind, id)).use { if (it.moveToFirst()) it.getInt(0) else null } ?: return
        if (version == 0) db.execSQL("DELETE FROM training_docs WHERE kind=? AND id=?", arrayOf(kind, id)) // the server never saw it
        else db.execSQL("UPDATE training_docs SET deleted=1, dirty=1, updated_at=? WHERE kind=? AND id=?", arrayOf(nowMillis(), kind, id))
    }

    private fun <T> read(kind: String, build: (String, String, JSONObject) -> T): List<T> {
        val out = mutableListOf<T>()
        database.readableDatabase.rawQuery("SELECT id,name,data FROM training_docs WHERE kind=? AND deleted=0 ORDER BY name,id", arrayOf(kind)).use { c ->
            while (c.moveToNext()) out += build(c.getString(0), c.getString(1), JSONObject(c.getString(2)))
        }
        return out
    }
}

/** Personal physiology inputs. Every field is optional; analyses that need a missing value say so instead of guessing. */
data class AthleteProfile(val maxHeartRate: Int? = null, val restingHeartRate: Int? = null, val ftpWatts: Int? = null,
                          val thresholdPaceSecondsPerKm: Int? = null, val sex: String? = null, val birthYear: Int? = null) {
    /** Returns the first problem found, or null. Ranges are plausibility limits, not medical advice. */
    fun validate(currentYear: Int): String? = when {
        maxHeartRate != null && maxHeartRate !in 100..230 -> "Maximum heart rate must be 100 to 230 bpm"
        restingHeartRate != null && restingHeartRate !in 25..120 -> "Resting heart rate must be 25 to 120 bpm"
        maxHeartRate != null && restingHeartRate != null && restingHeartRate >= maxHeartRate -> "Resting heart rate must be below the maximum"
        ftpWatts != null && ftpWatts !in 50..700 -> "FTP must be 50 to 700 W"
        thresholdPaceSecondsPerKm != null && thresholdPaceSecondsPerKm !in 120..900 -> "Threshold pace must be 2:00 to 15:00 per km"
        sex != null && sex != "MALE" && sex != "FEMALE" -> "Sex must be MALE or FEMALE when set"
        birthYear != null && birthYear !in (currentYear - 110)..currentYear -> "Birth year is out of range"
        else -> null
    }
}

class AthleteProfileStore(private val database: RecoveredFitnessDatabase, private val nowMillis: () -> Long = System::currentTimeMillis) {
    fun load(): AthleteProfile = database.readableDatabase.rawQuery("SELECT max_hr,rest_hr,ftp_watts,threshold_pace_s_per_km,sex,birth_year FROM athlete_profile WHERE id=1", null).use { c ->
        if (!c.moveToFirst()) AthleteProfile() else AthleteProfile(i(c, 0), i(c, 1), i(c, 2), i(c, 3), if (c.isNull(4)) null else c.getString(4), i(c, 5))
    }
    private fun i(c: android.database.Cursor, n: Int) = if (c.isNull(n)) null else c.getInt(n)

    /** Saves the profile, keeps the synced version and marks it for the next sync. */
    fun save(p: AthleteProfile) = write(p, version = null, dirty = true)

    /** Takes the server's profile as it is and marks it clean. */
    fun applyRemote(p: AthleteProfile, version: Int) = write(p, version, dirty = false)

    private fun write(p: AthleteProfile, version: Int?, dirty: Boolean) {
        database.writableDatabase.execSQL(
            "INSERT INTO athlete_profile(id,max_hr,rest_hr,ftp_watts,threshold_pace_s_per_km,sex,birth_year,updated_at,version,dirty) VALUES(1,?,?,?,?,?,?,?,?,?) " +
                "ON CONFLICT(id) DO UPDATE SET max_hr=excluded.max_hr, rest_hr=excluded.rest_hr, ftp_watts=excluded.ftp_watts, threshold_pace_s_per_km=excluded.threshold_pace_s_per_km, " +
                "sex=excluded.sex, birth_year=excluded.birth_year, updated_at=excluded.updated_at, dirty=excluded.dirty" + (if (version != null) ", version=excluded.version" else ""),
            arrayOf<Any?>(p.maxHeartRate, p.restingHeartRate, p.ftpWatts, p.thresholdPaceSecondsPerKm, p.sex, p.birthYear, nowMillis(), version ?: 0, if (dirty) 1 else 0))
    }

    /** Version and dirty flag of the stored profile, or null when the athlete never saved one. */
    fun syncState(): Pair<Int, Boolean>? =
        database.readableDatabase.rawQuery("SELECT version,dirty FROM athlete_profile WHERE id=1", null).use { c -> if (c.moveToFirst()) c.getInt(0) to (c.getInt(1) == 1) else null }

    fun markSynced(version: Int, sent: AthleteProfile) {
        val now = load()
        database.writableDatabase.execSQL("UPDATE athlete_profile SET version=?, dirty=? WHERE id=1", arrayOf(version, if (now == sent) 0 else 1))
    }
}
