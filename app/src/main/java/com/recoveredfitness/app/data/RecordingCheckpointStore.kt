package com.recoveredfitness.app.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.recoveredfitness.app.recording.RecordingWorkout
import com.recoveredfitness.app.recording.WorkoutCheckpoint
import com.recoveredfitness.core.domain.WorkoutCueProgress
import com.recoveredfitness.core.domain.WorkoutProgress
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.recording.ActivityProvenance
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.json.JSONArray
import org.json.JSONObject

sealed interface RecoveryResult {
    object None : RecoveryResult
    data class Recovered(val snapshot: RecordingSnapshot) : RecoveryResult
    /** The stored session could not be read. It was quarantined (kept, not loaded again) and a diagnostic was written. */
    data class Failed(val sessionId: String, val reason: String) : RecoveryResult
}

class RecoveryFailedException(val sessionId: String, reason: String) : Exception("recording $sessionId could not be recovered: $reason")

/**
 * Incremental durable recording store. State transitions update one small session row;
 * each sample is appended once instead of repeatedly serializing the whole recording.
 * Segments, pause intervals and discontinuities (a handful of rows) are kept as JSON in `recording_sessions.timing`.
 */
class RecordingCheckpointStore(private val database: RecoveredFitnessDatabase, private val nowMillis: () -> Long = { System.currentTimeMillis() }) {
    fun save(snapshot: RecordingSnapshot) {
        if (snapshot.sessionId == null) return
        upsertSession(snapshot)
    }

    internal fun start(snapshot: RecordingSnapshot, workout: WorkoutCheckpoint) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            upsertSession(snapshot, db)
            db.insertOrThrow("recording_workout", null, ContentValues().apply {
                put("session_id", snapshot.sessionId)
                put("owner", workout.plan.owner)
                put("workout_id", workout.plan.workout.id)
                put("name", workout.plan.workout.name)
                put("workout", TrainingJson.workout(workout.plan.workout).toString())
                put("progress", encodeProgress(workout))
            })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Commits the timing anchor, current interval and any claimed cue in the same transaction. */
    internal fun saveWorkoutProgress(snapshot: RecordingSnapshot, workout: WorkoutCheckpoint) {
        val db = database.writableDatabase
        val session = checkNotNull(snapshot.sessionId)
        db.beginTransaction()
        try {
            upsertSession(snapshot, db)
            check(db.update("recording_workout", ContentValues().apply {
                put("progress", encodeProgress(workout))
            }, "session_id=?", arrayOf(session)) == 1) { "active workout checkpoint missing" }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    internal fun loadWorkout(session: String): WorkoutCheckpoint? = database.readableDatabase.rawQuery(
        "SELECT owner,workout_id,name,workout,progress FROM recording_workout WHERE session_id=?", arrayOf(session)
    ).use { c ->
        if (!c.moveToFirst()) return@use null
        val workout = TrainingJson.workout(c.getString(1), c.getString(2), JSONObject(c.getString(3)))
        val data = JSONObject(c.getString(4))
        val progress = WorkoutProgress(data.getInt("step"), data.getDouble("seconds"), data.getDouble("metres"))
        val cues = WorkoutCueProgress(data.getInt("cueStep"), data.getBoolean("finished"),
            if (data.isNull("outSince")) null else data.getDouble("outSince"), data.getBoolean("warned"))
        require(progress.stepIndex <= workout.expandedSteps().size) { "invalid workout interval" }
        WorkoutCheckpoint(RecordingWorkout(workout, c.getString(0)), progress, cues)
    }

    private fun encodeProgress(checkpoint: WorkoutCheckpoint): String {
        val p = checkpoint.progress
        val cues = checkpoint.cues
        return JSONObject().put("step", p.stepIndex).put("seconds", p.stepStartSeconds).put("metres", p.stepStartMeters)
            .put("cueStep", cues.lastStepIndex).put("finished", cues.finishedAnnounced)
            .put("outSince", cues.outSince ?: JSONObject.NULL).put("warned", cues.warned).toString()
    }

    /** Appends one observation. Only a recording in state RECORDING may add samples; returns false otherwise. */
    fun appendSample(snapshot: RecordingSnapshot, point: GeoPoint): Boolean {
        val id = snapshot.sessionId ?: return false
        if (snapshot.state != RecordingState.RECORDING) return false
        val sequence = snapshot.points.lastIndex
        if (sequence < 0) return false
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            upsertSession(snapshot, db)
            // A retried sequence succeeds without changing the original sample or its anchor.
            val inserted = db.insertWithOnConflict("recording_samples", null, ContentValues().apply {
                put("session_id", id); put("sequence", sequence); put("timestamp_ms", point.timestampMillis)
                put("latitude", point.latitudeDegrees); put("longitude", point.longitudeDegrees)
                point.altitudeMeters?.let { put("altitude_m", it) }
                point.horizontalAccuracyMeters?.let { put("accuracy_m", it) }
                point.sensorSpeedMetersPerSecond?.let { put("speed_mps", it) }
            }, SQLiteDatabase.CONFLICT_IGNORE)
            if (inserted == -1L) {
                val exists = db.rawQuery("SELECT 1 FROM recording_samples WHERE session_id=? AND sequence=?",
                    arrayOf(id, sequence.toString())).use { it.moveToFirst() }
                check(exists) { "recording sample could not be inserted" }
            } else db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return true
    }

    /** Throws [RecoveryFailedException] when a stored session is unreadable; returns null only when there is nothing to recover. */
    fun load(): RecordingSnapshot? = when (val r = recover()) {
        RecoveryResult.None -> null
        is RecoveryResult.Recovered -> r.snapshot
        is RecoveryResult.Failed -> throw RecoveryFailedException(r.sessionId, r.reason)
    }

    fun activeSessionId(): String? = database.readableDatabase.rawQuery(
        "SELECT id FROM recording_sessions WHERE state IN ('RECORDING','PAUSED') ORDER BY updated_at DESC LIMIT 1", null
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    fun recover(): RecoveryResult {
        val db = database.writableDatabase
        val sessionId = activeSessionId() ?: return RecoveryResult.None
        return try {
            RecoveryResult.Recovered(read(sessionId))
        } catch (e: Exception) {
            val reason = "${e.javaClass.simpleName}: ${e.message}"
            db.beginTransaction()
            try {
                db.update("recording_sessions", ContentValues().apply { put("state", QUARANTINED) }, "id=?", arrayOf(sessionId))
                RecoveryDiagnosticsStore.insert(db, nowMillis(), "recording-recovery", sessionId, "session quarantined, samples kept: $reason", null)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            RecoveryResult.Failed(sessionId, reason)
        }
    }

    private fun read(sessionId: String): RecordingSnapshot {
        val db = database.readableDatabase
        val points = mutableListOf<GeoPoint>()
        db.rawQuery("SELECT timestamp_ms,latitude,longitude,altitude_m,accuracy_m,speed_mps FROM recording_samples WHERE session_id=? ORDER BY sequence", arrayOf(sessionId)).use { pc ->
            while (pc.moveToNext()) points += GeoPoint(
                pc.getLong(0), pc.getDouble(1), pc.getDouble(2),
                if (pc.isNull(3)) null else pc.getDouble(3),
                if (pc.isNull(4)) null else pc.getFloat(4),
                if (pc.isNull(5)) null else pc.getFloat(5)
            )
        }
        return db.rawQuery("SELECT id,state,type,started_at,ended_at,paused_accumulated_ms,pause_started_at,pause_started_elapsed,break_indices,timing,updated_at FROM recording_sessions WHERE id=?", arrayOf(sessionId)).use { c ->
            check(c.moveToFirst()) { "session row vanished" }
            val breaks = mutableSetOf<Int>()
            val arr = JSONArray(c.getString(8))
            for (i in 0 until arr.length()) breaks += arr.getInt(i)
            val state = RecordingState.valueOf(c.getString(1))
            val started = c.getLong(3)
            val base = RecordingSnapshot(
                state = state,
                activityType = ActivityType.valueOf(c.getString(2)),
                startedAtMillis = started,
                endedAtMillis = if (c.isNull(4)) null else c.getLong(4),
                pausedAccumulatedMillis = c.getLong(5),
                pauseStartedAtMillis = if (c.isNull(6)) null else c.getLong(6),
                pauseStartedAtElapsedRealtimeMillis = if (c.isNull(7)) null else c.getLong(7),
                points = points,
                breakBeforeSourceIndices = breaks,
                sessionId = sessionId,
                interruptionRecoverable = true
            )
            if (c.isNull(9)) legacyTiming(base.copy(measurementVersion = ActivityProvenance.PREVIOUS_VERSION), c.getLong(10)) else TimingJson.decode(base, c.getString(9))
        }
    }

    /** Sessions written before schema version 9 have no timing: synthesize it, with an unknown boot so recovery uses wall time. */
    private fun legacyTiming(base: RecordingSnapshot, updatedAt: Long): RecordingSnapshot {
        val started = base.startedAtMillis ?: updatedAt
        val pausedBefore = base.pausedAccumulatedMillis
        val pauses = mutableListOf<PauseInterval>()
        if (pausedBefore > 0) pauses += PauseInterval(0, PauseType.MANUAL, started, 0, started + pausedBefore, pausedBefore)
        return if (base.state == RecordingState.PAUSED && base.pauseStartedAtMillis != null) {
            val pauseStart = base.pauseStartedAtMillis!!
            pauses += PauseInterval(pauses.size, PauseType.MANUAL, pauseStart, base.pauseStartedAtElapsedRealtimeMillis ?: 0)
            base.copy(
                segments = listOf(RecordingSegment(0, started, 0, pauseStart, (pauseStart - started - pausedBefore).coerceAtLeast(0))),
                pauses = pauses, bootId = null, anchorAtMillis = updatedAt, anchorMonotonicMillis = null
            )
        } else {
            base.copy(
                segments = listOf(RecordingSegment(0, started, 0)), pauses = pauses,
                bootId = null, anchorAtMillis = updatedAt, anchorMonotonicMillis = null
            )
        }
    }

    fun clear(sessionId: String? = null) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            if (sessionId == null) {
                db.delete("recording_sessions", null, null)
            } else {
                db.delete("recording_sessions", "id=?", arrayOf(sessionId))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Removes a recording and the heart-rate samples that were captured for it, in one transaction. */
    fun discard(sessionId: String) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.delete("sensor_samples", "recording_session_id=?", arrayOf(sessionId))
            db.delete("recording_sessions", "id=?", arrayOf(sessionId))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun upsertSession(snapshot: RecordingSnapshot, db: SQLiteDatabase = database.writableDatabase) {
        val v = values(snapshot)
        val id = snapshot.sessionId ?: return
        val inserted = db.insertWithOnConflict("recording_sessions", null, v, SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted == -1L) {
            val updateValues = ContentValues(v).apply { remove("id") }
            db.update("recording_sessions", updateValues, "id=?", arrayOf(id))
        }
    }

    private fun values(snapshot: RecordingSnapshot): ContentValues {
        val id = snapshot.sessionId ?: error("session id required")
        return ContentValues().apply {
            put("id", id); put("state", snapshot.state.name); put("type", (snapshot.activityType ?: ActivityType.OTHER).name)
            put("started_at", snapshot.startedAtMillis ?: nowMillis())
            put("ended_at", snapshot.endedAtMillis)
            put("paused_accumulated_ms", snapshot.pausedAccumulatedMillis)
            put("pause_started_at", snapshot.pauseStartedAtMillis)
            put("pause_started_elapsed", snapshot.pauseStartedAtElapsedRealtimeMillis)
            put("break_indices", JSONArray(snapshot.breakBeforeSourceIndices.toList()).toString())
            put("timing", TimingJson.encode(snapshot))
            put("updated_at", nowMillis())
        }
    }

    companion object { const val QUARANTINED = "QUARANTINED" }
}

/** JSON form of the timing structures held in `recording_sessions.timing`. */
object TimingJson {
    fun encode(s: RecordingSnapshot): String = JSONObject().apply {
        put("measurementVersion", s.measurementVersion)
        put("bootId", s.bootId ?: JSONObject.NULL)
        put("anchorAt", s.anchorAtMillis ?: JSONObject.NULL)
        put("anchorMono", s.anchorMonotonicMillis ?: JSONObject.NULL)
        put("segments", JSONArray().apply { s.segments.forEach { put(JSONObject().apply {
            put("i", it.index); put("start", it.startedAtMillis); put("startMono", it.startedMonotonicMillis)
            put("end", it.endedAtMillis ?: JSONObject.NULL); put("active", it.activeMillis ?: JSONObject.NULL)
        }) } })
        put("pauses", JSONArray().apply { s.pauses.forEach { put(JSONObject().apply {
            put("i", it.index); put("type", it.type.name); put("start", it.startedAtMillis); put("startMono", it.startedMonotonicMillis)
            put("end", it.endedAtMillis ?: JSONObject.NULL); put("duration", it.durationMillis ?: JSONObject.NULL)
        }) } })
        put("discontinuities", JSONArray().apply { s.discontinuities.forEach { put(JSONObject().apply {
            put("at", it.atMillis); put("kind", it.kind.name); put("gap", it.gapMillis); put("detail", it.detail)
        }) } })
    }.toString()

    fun decode(base: RecordingSnapshot, json: String): RecordingSnapshot {
        val o = JSONObject(json)
        fun JSONObject.longOrNull(k: String): Long? = if (isNull(k)) null else getLong(k)
        val segments = o.getJSONArray("segments").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map {
            RecordingSegment(it.getInt("i"), it.getLong("start"), it.getLong("startMono"), it.longOrNull("end"), it.longOrNull("active"))
        }
        val pauses = o.getJSONArray("pauses").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map {
            PauseInterval(it.getInt("i"), PauseType.valueOf(it.getString("type")), it.getLong("start"), it.getLong("startMono"), it.longOrNull("end"), it.longOrNull("duration"))
        }
        val discontinuities = o.getJSONArray("discontinuities").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map {
            Discontinuity(it.getLong("at"), DiscontinuityKind.valueOf(it.getString("kind")), it.getLong("gap"), it.getString("detail"))
        }
        return base.copy(
            measurementVersion = o.optString("measurementVersion", ActivityProvenance.PREVIOUS_VERSION).also {
                require(it == ActivityProvenance.METHOD_VERSION || it == ActivityProvenance.PREVIOUS_VERSION) { "unsupported measurement version" }
            },
            segments = segments, pauses = pauses, discontinuities = discontinuities,
            bootId = if (o.isNull("bootId")) null else o.getString("bootId"),
            anchorAtMillis = o.longOrNull("anchorAt"), anchorMonotonicMillis = o.longOrNull("anchorMono")
        )
    }
}
