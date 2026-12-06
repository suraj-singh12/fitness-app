package com.recoveredfitness.app.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.json.JSONArray

/**
 * Incremental durable recording store. State transitions update one small session row;
 * each sample is appended once instead of repeatedly serializing the whole recording.
 */
class RecordingCheckpointStore(private val database: RecoveredFitnessDatabase) {
    fun save(snapshot: RecordingSnapshot) {
        val id = snapshot.sessionId ?: return
        upsertSession(snapshot)
    }

    fun appendSample(snapshot: RecordingSnapshot, point: GeoPoint) {
        val id = snapshot.sessionId ?: return
        val sequence = snapshot.points.lastIndex
        if (sequence < 0) return
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            upsertSession(snapshot, db)
            db.insertWithOnConflict("recording_samples", null, ContentValues().apply {
                put("session_id", id); put("sequence", sequence); put("timestamp_ms", point.timestampMillis)
                put("latitude", point.latitudeDegrees); put("longitude", point.longitudeDegrees)
                point.altitudeMeters?.let { put("altitude_m", it) }
                point.horizontalAccuracyMeters?.let { put("accuracy_m", it) }
                point.sensorSpeedMetersPerSecond?.let { put("speed_mps", it) }
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun load(): RecordingSnapshot? {
        return try {
            val db = database.readableDatabase
            db.rawQuery("SELECT id,state,type,started_at,ended_at,paused_accumulated_ms,pause_started_at,pause_started_elapsed,break_indices FROM recording_sessions WHERE state IN ('RECORDING','PAUSED') ORDER BY updated_at DESC LIMIT 1", null).use { c ->
                if (!c.moveToFirst()) return null
                val sessionId = c.getString(0)
                val points = mutableListOf<GeoPoint>()
                db.rawQuery("SELECT timestamp_ms,latitude,longitude,altitude_m,accuracy_m,speed_mps FROM recording_samples WHERE session_id=? ORDER BY sequence", arrayOf(sessionId)).use { pc ->
                    while (pc.moveToNext()) points += GeoPoint(
                        pc.getLong(0), pc.getDouble(1), pc.getDouble(2),
                        if (pc.isNull(3)) null else pc.getDouble(3),
                        if (pc.isNull(4)) null else pc.getFloat(4),
                        if (pc.isNull(5)) null else pc.getFloat(5)
                    )
                }
                val breaks = mutableSetOf<Int>()
                val arr = JSONArray(c.getString(8))
                for (i in 0 until arr.length()) breaks += arr.getInt(i)
                RecordingSnapshot(
                    state = RecordingState.valueOf(c.getString(1)),
                    activityType = ActivityType.valueOf(c.getString(2)),
                    startedAtMillis = c.getLong(3),
                    endedAtMillis = if (c.isNull(4)) null else c.getLong(4),
                    pausedAccumulatedMillis = c.getLong(5),
                    pauseStartedAtMillis = if (c.isNull(6)) null else c.getLong(6),
                    pauseStartedAtElapsedRealtimeMillis = if (c.isNull(7)) null else c.getLong(7),
                    points = points,
                    breakBeforeSourceIndices = breaks,
                    sessionId = sessionId,
                    interruptionRecoverable = true
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun clear(sessionId: String? = null) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            if (sessionId == null) {
                db.delete("recording_samples", null, null)
                db.delete("recording_sessions", null, null)
            } else {
                db.delete("recording_samples", "session_id=?", arrayOf(sessionId))
                db.delete("recording_sessions", "id=?", arrayOf(sessionId))
            }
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
            put("started_at", snapshot.startedAtMillis ?: System.currentTimeMillis())
            snapshot.endedAtMillis?.let { put("ended_at", it) }
            put("paused_accumulated_ms", snapshot.pausedAccumulatedMillis)
            snapshot.pauseStartedAtMillis?.let { put("pause_started_at", it) }
            snapshot.pauseStartedAtElapsedRealtimeMillis?.let { put("pause_started_elapsed", it) }
            put("break_indices", JSONArray(snapshot.breakBeforeSourceIndices.toList()).toString())
            put("updated_at", System.currentTimeMillis())
        }
    }
}
