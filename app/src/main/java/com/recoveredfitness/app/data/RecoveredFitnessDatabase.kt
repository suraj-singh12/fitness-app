package com.recoveredfitness.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.recoveredfitness.core.domain.ActivityLap
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.domain.Split
import com.recoveredfitness.core.export.ExportedSensorSample
import org.json.JSONObject

/** Schema lives in [SchemaMigrations]; a fresh install and an upgrade run the same versioned statements. */
class RecoveredFitnessDatabase(context: Context, name: String = "recovered-fitness.db") : SQLiteOpenHelper(context, name, null, SchemaMigrations.currentVersion) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) = SchemaMigrations.migrate(db, 0)

    override fun getWritableDatabase(): SQLiteDatabase { accessObserver?.invoke(true); return super.getWritableDatabase() }
    override fun getReadableDatabase(): SQLiteDatabase { accessObserver?.invoke(false); return super.getReadableDatabase() }

    companion object {
        /**
         * Test seam: called with `true` for a write handle and `false` for a read handle before every database access.
         * Tests install one that fails when the caller is the main thread (OI-148). Null in production.
         */
        @Volatile var accessObserver: ((Boolean) -> Unit)? = null
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = SchemaMigrations.migrate(db, oldVersion, newVersion)
}

class ActivityStore(private val database: RecoveredFitnessDatabase) {
    /** Saves an activity and its derived tables in one transaction. Saving the same id again changes nothing. */
    fun saveActivity(activity: RecordedActivity) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            insertActivity(db, activity)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /**
     * Finalization: the activity, its derived rows and the removal of the in-progress recording happen in one
     * transaction, so a failure at any point leaves the recording intact and finalization can simply be retried.
     * [beforeCommit] exists for fault-injection tests.
     */
    fun finalizeRecording(activity: RecordedActivity, sessionId: String, beforeCommit: () -> Unit = {}) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val inserted = insertActivity(db, activity)
            // Laps marked during the recording belong to the activity it became; the session row's removal then clears them.
            if (inserted) db.execSQL("INSERT INTO activity_laps(activity_id, idx, active_ms, distance_m) SELECT ?, idx, active_ms, distance_m FROM recording_laps WHERE session_id=?", arrayOf(activity.summary.id, sessionId))
            db.delete("recording_sessions", "id=?", arrayOf(sessionId))
            beforeCommit()
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /**
     * Saves an activity together with its sensor samples (heart rate, cadence, power) in one transaction, for import and restore.
     * Returns false and writes nothing when the activity id already exists.
     */
    fun saveActivityWithSensors(activity: RecordedActivity, sensors: List<ExportedSensorSample>): Boolean {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val inserted = insertActivity(db, activity)
            if (inserted) sensors.forEach { x ->
                db.insertOrThrow("sensor_samples", null, ContentValues().apply {
                    put("recording_session_id", activity.summary.id); put("timestamp_ms", x.timestampMillis); put("sensor_type", x.sensorType); put("value", x.value); put("unit", x.unit); put("metadata", x.metadata)
                })
            }
            db.setTransactionSuccessful()
            return inserted
        } finally { db.endTransaction() }
    }

    private fun insertActivity(db: SQLiteDatabase, activity: RecordedActivity): Boolean {
        val s = activity.summary
        val m = s.metrics
        val inserted = db.insertWithOnConflict("activities", null, ContentValues().apply {
            put("id", s.id); put("type", s.type.name); put("started_at", s.startedAtMillis); put("ended_at", s.endedAtMillis)
            s.name?.let { put("name", it) }; s.notes?.let { put("notes", it) }; s.editedAtMillis?.let { put("edited_at", it) }
            put("elapsed_ms", m.elapsedMillis); put("moving_ms", m.movingMillis); put("active_ms", m.activeMillis); put("distance_m", m.distanceMeters)
            put("elevation_gain_m", m.elevationGainMeters); put("elevation_loss_m", m.elevationLossMeters)
            s.sessionRpe?.let { put("session_rpe", it) }; put("manual", if (s.manual) 1 else 0)
            put("average_speed_mps", m.averageSpeedMetersPerSecond); put("average_moving_speed_mps", m.averageMovingSpeedMetersPerSecond); put("max_speed_mps", m.maxSpeedMetersPerSecond)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted == -1L) return false // already finalized: observations are immutable and ids are stable
        activity.points.forEachIndexed { index, p ->
            db.insertOrThrow("activity_points", null, ContentValues().apply {
                put("activity_id", s.id); put("sequence", index); put("timestamp_ms", p.timestampMillis)
                put("latitude", p.latitudeDegrees); put("longitude", p.longitudeDegrees)
                if (p.altitudeMeters != null) put("altitude_m", p.altitudeMeters)
                if (p.horizontalAccuracyMeters != null) put("accuracy_m", p.horizontalAccuracyMeters)
                if (p.sensorSpeedMetersPerSecond != null) put("speed_mps", p.sensorSpeedMetersPerSecond)
            })
        }
        s.splits.forEach { sp ->
            db.insertOrThrow("activity_splits", null, ContentValues().apply {
                put("activity_id", s.id); put("idx", sp.index); put("distance_m", sp.distanceMeters); put("duration_ms", sp.durationMillis)
                put("average_speed_mps", sp.averageSpeedMetersPerSecond); put("complete", if (sp.complete) 1 else 0)
            })
        }
        activity.laps.forEach { l ->
            db.insertOrThrow("activity_laps", null, ContentValues().apply { put("activity_id", s.id); put("idx", l.index); put("active_ms", l.activeMillis); put("distance_m", l.distanceMeters) })
        }
        activity.timing.segments.forEach { seg ->
            db.insertOrThrow("activity_segments", null, ContentValues().apply {
                put("activity_id", s.id); put("idx", seg.index); put("started_at", seg.startedAtMillis)
                seg.endedAtMillis?.let { put("ended_at", it) }; seg.activeMillis?.let { put("active_ms", it) }
            })
        }
        activity.timing.pauses.forEach { p ->
            db.insertOrThrow("activity_pause_intervals", null, ContentValues().apply {
                put("activity_id", s.id); put("idx", p.index); put("type", p.type.name); put("started_at", p.startedAtMillis)
                p.endedAtMillis?.let { put("ended_at", it) }; p.durationMillis?.let { put("duration_ms", it) }
            })
        }
        activity.timing.discontinuities.forEachIndexed { i, d ->
            db.insertOrThrow("activity_discontinuities", null, ContentValues().apply {
                put("activity_id", s.id); put("idx", i); put("at", d.atMillis); put("kind", d.kind.name); put("gap_ms", d.gapMillis); put("detail", d.detail)
            })
        }
        activity.provenance?.let { p ->
            db.insertOrThrow("activity_provenance", null, ContentValues().apply {
                put("activity_id", s.id); put("method_version", p.methodVersion); put("parameters", JSONObject(p.parameters as Map<*, *>).toString()); put("input_hash", p.inputHash)
            })
        }
        return true
    }

    private val summaryColumns = "id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps,name,notes,edited_at,active_ms,session_rpe,manual"

    private fun readSummary(c: android.database.Cursor, splits: List<Split>): ActivitySummary {
        val metrics = ActivityMetrics(c.getLong(4), c.getLong(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9), c.getDouble(10), c.getDouble(11), c.getLong(15))
        return ActivitySummary(c.getString(0), ActivityType.parse(c.getString(1)), c.getLong(2), c.getLong(3), metrics, splits, if (c.isNull(12)) null else c.getString(12), if (c.isNull(13)) null else c.getString(13), if (c.isNull(14)) null else c.getLong(14),
            if (c.isNull(16)) null else c.getInt(16), c.getInt(17) == 1)
    }

    /** Summaries only: no point or sample payloads, and splits are not loaded (use [loadActivity]). Served by `activities_started_at`. */
    fun listActivities(): List<ActivitySummary> {
        val out = mutableListOf<ActivitySummary>()
        database.readableDatabase.rawQuery("SELECT $summaryColumns FROM activities ORDER BY started_at DESC", null).use { c ->
            while (c.moveToNext()) out += readSummary(c, emptyList())
        }
        return out
    }

    /** One activity's summary by primary key, without reading the others. Null when it is not stored. */
    fun summary(id: String): ActivitySummary? =
        database.readableDatabase.rawQuery("SELECT $summaryColumns FROM activities WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) readSummary(c, emptyList()) else null }

    fun loadActivity(id: String): RecordedActivity? {
        val db = database.readableDatabase
        val splits = mutableListOf<Split>()
        db.rawQuery("SELECT idx,distance_m,duration_ms,average_speed_mps,complete FROM activity_splits WHERE activity_id=? ORDER BY idx", arrayOf(id)).use { c ->
            while (c.moveToNext()) splits += Split(c.getInt(0), c.getDouble(1), c.getLong(2), c.getDouble(3), c.getInt(4) == 1)
        }
        val summary = db.rawQuery("SELECT $summaryColumns FROM activities WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) readSummary(c, splits) else null } ?: return null
        val points = mutableListOf<GeoPoint>()
        db.rawQuery("SELECT timestamp_ms,latitude,longitude,altitude_m,accuracy_m,speed_mps FROM activity_points WHERE activity_id=? ORDER BY sequence", arrayOf(id)).use { c ->
            while (c.moveToNext()) {
                points += GeoPoint(
                    c.getLong(0), c.getDouble(1), c.getDouble(2),
                    if (c.isNull(3)) null else c.getDouble(3),
                    if (c.isNull(4)) null else c.getFloat(4),
                    if (c.isNull(5)) null else c.getFloat(5)
                )
            }
        }
        return RecordedActivity(summary, points, loadTiming(id), loadProvenance(id), loadLaps(id))
    }

    fun loadLaps(activityId: String): List<ActivityLap> {
        val out = mutableListOf<ActivityLap>()
        database.readableDatabase.rawQuery("SELECT idx,active_ms,distance_m FROM activity_laps WHERE activity_id=? ORDER BY idx", arrayOf(activityId)).use { c ->
            while (c.moveToNext()) out += ActivityLap(c.getInt(0), c.getLong(1), c.getDouble(2))
        }
        return out
    }

    /** Makes a lap durable as soon as it is marked. The same index again replaces it, so a retried mark cannot duplicate a lap. */
    fun saveRecordingLap(sessionId: String, lap: ActivityLap): Boolean {
        val db = database.writableDatabase
        val exists = db.rawQuery("SELECT 1 FROM recording_sessions WHERE id=?", arrayOf(sessionId)).use { it.moveToFirst() }
        if (!exists) return false
        db.insertWithOnConflict("recording_laps", null, ContentValues().apply {
            put("session_id", sessionId); put("idx", lap.index); put("active_ms", lap.activeMillis); put("distance_m", lap.distanceMeters)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        return true
    }

    fun loadRecordingLaps(sessionId: String): List<ActivityLap> {
        val out = mutableListOf<ActivityLap>()
        database.readableDatabase.rawQuery("SELECT idx,active_ms,distance_m FROM recording_laps WHERE session_id=? ORDER BY idx", arrayOf(sessionId)).use { c ->
            while (c.moveToNext()) out += ActivityLap(c.getInt(0), c.getLong(1), c.getDouble(2))
        }
        return out
    }

    /** Saves an athlete edit so it participates in the activity metadata conflict clock. */
    fun setSessionRpe(id: String, rpe: Int?, atMillis: Long = System.currentTimeMillis()): Boolean {
        if (rpe != null && rpe !in 1..10) return false
        return database.writableDatabase.compileStatement(
            "UPDATE activities SET session_rpe=?, edited_at=MAX(?, COALESCE(edited_at,ended_at)+1) WHERE id=?"
        ).use {
            if (rpe == null) it.bindNull(1) else it.bindLong(1, rpe.toLong())
            it.bindLong(2, atMillis)
            it.bindString(3, id)
            it.executeUpdateDelete() == 1
        }
    }

    fun applySynchronizedTraining(id: String, training: com.recoveredfitness.core.sync.ActivityTrainingDto, acceptRating: Boolean) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            if (acceptRating) db.execSQL("UPDATE activities SET session_rpe=? WHERE id=?", arrayOf<Any?>(training.sessionRpe, id))
            training.laps.orEmpty().forEach { lap ->
                db.execSQL("INSERT OR IGNORE INTO activity_laps(activity_id,idx,active_ms,distance_m) VALUES(?,?,?,?)",
                    arrayOf<Any>(id, lap.index, lap.activeMillis, lap.distanceMeters))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Monotonic anchors are process-local and deliberately not persisted for finished activities. */
    fun loadTiming(id: String): ActivityTiming {
        val db = database.readableDatabase
        val segments = mutableListOf<RecordingSegment>()
        db.rawQuery("SELECT idx,started_at,ended_at,active_ms FROM activity_segments WHERE activity_id=? ORDER BY idx", arrayOf(id)).use { c ->
            while (c.moveToNext()) segments += RecordingSegment(c.getInt(0), c.getLong(1), 0, if (c.isNull(2)) null else c.getLong(2), if (c.isNull(3)) null else c.getLong(3))
        }
        val pauses = mutableListOf<PauseInterval>()
        db.rawQuery("SELECT idx,type,started_at,ended_at,duration_ms FROM activity_pause_intervals WHERE activity_id=? ORDER BY idx", arrayOf(id)).use { c ->
            while (c.moveToNext()) pauses += PauseInterval(c.getInt(0), PauseType.valueOf(c.getString(1)), c.getLong(2), 0, if (c.isNull(3)) null else c.getLong(3), if (c.isNull(4)) null else c.getLong(4))
        }
        val discontinuities = mutableListOf<Discontinuity>()
        db.rawQuery("SELECT at,kind,gap_ms,detail FROM activity_discontinuities WHERE activity_id=? ORDER BY idx", arrayOf(id)).use { c ->
            while (c.moveToNext()) discontinuities += Discontinuity(c.getLong(0), DiscontinuityKind.valueOf(c.getString(1)), c.getLong(2), c.getString(3))
        }
        return ActivityTiming(segments, pauses, discontinuities)
    }

    fun loadProvenance(id: String): CalculationProvenance? =
        database.readableDatabase.rawQuery("SELECT method_version,parameters,input_hash FROM activity_provenance WHERE activity_id=?", arrayOf(id)).use { c ->
            if (!c.moveToFirst()) null else {
                val json = JSONObject(c.getString(1))
                CalculationProvenance(c.getString(0), json.keys().asSequence().associateWith { json.getString(it) }, c.getString(2))
            }
        }

    fun editActivityMetadata(id: String, name: String?, notes: String?, editedAtMillis: Long = System.currentTimeMillis()): Boolean {
        val changed = database.writableDatabase.update("activities", ContentValues().apply {
            if (name == null) putNull("name") else put("name", name)
            if (notes == null) putNull("notes") else put("notes", notes)
            put("edited_at", editedAtMillis)
        }, "id=?", arrayOf(id))
        return changed == 1
    }

    /** Points, splits, segments, pauses, provenance and export markers cascade by foreign key; sensor samples by trigger. */
    fun deleteActivity(id: String) = deleteActivities(listOf(id))

    /** Deletes all given activities in one transaction. */
    fun deleteActivities(ids: List<String>) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.delete("activities", "id=?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}


class RouteStore(private val database: RecoveredFitnessDatabase) {
    fun saveRoute(route: SavedRoute) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("routes", null, ContentValues().apply {
                put("id", route.id); put("name", route.name); put("created_at", route.createdAtMillis)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            route.points.forEachIndexed { index, point ->
                db.insertWithOnConflict("route_points", null, ContentValues().apply {
                    put("route_id", route.id); put("sequence", index); put("latitude", point.latitudeDegrees); put("longitude", point.longitudeDegrees)
                    point.altitudeMeters?.let { put("altitude_m", it) }
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun listRoutes(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        database.readableDatabase.rawQuery("SELECT id,name FROM routes ORDER BY created_at DESC", null).use { c -> while (c.moveToNext()) out += c.getString(0) to c.getString(1) }
        return out
    }
    fun loadRoute(id: String): SavedRoute? {
        val header = database.readableDatabase.rawQuery("SELECT name,created_at FROM routes WHERE id=?", arrayOf(id)).use { c -> if (!c.moveToFirst()) return null; c.getString(0) to c.getLong(1) }
        val points = mutableListOf<GeoPoint>()
        database.readableDatabase.rawQuery("SELECT latitude,longitude,altitude_m FROM route_points WHERE route_id=? ORDER BY sequence", arrayOf(id)).use { c ->
            while (c.moveToNext()) points += GeoPoint(0, c.getDouble(0), c.getDouble(1), if (c.isNull(2)) null else c.getDouble(2))
        }
        return SavedRoute(id, header.first, header.second, points)
    }
    fun deleteRoute(id: String) { database.writableDatabase.delete("routes", "id=?", arrayOf(id)) }
}

data class Goal(val id: String, val period: String, val targetType: String, val targetValue: Double, val createdAtMillis: Long)

class GoalStore(private val database: RecoveredFitnessDatabase, private val owner: () -> String = { "" }) {
    /** Keeps the synced version when the goal already exists, and marks it for the next sync. */
    fun saveWeeklyDistanceGoal(distanceMeters: Double) {
        val key = owner()
        database.writableDatabase.execSQL(
            "INSERT INTO goals(owner,id,period,target_type,target_value,created_at,version,dirty) " +
                "VALUES(?,'weekly-distance','weekly','distance_m',?,?,COALESCE((SELECT CAST(value AS INTEGER) FROM sync_state WHERE scope=? AND key='goal_deleted_version'),0),1) " +
                "ON CONFLICT(owner,id) DO UPDATE SET target_value=excluded.target_value, version=MAX(version,excluded.version), dirty=1",
            arrayOf<Any>(key, distanceMeters, System.currentTimeMillis(), key))

    }

    /** Version and dirty flag of the weekly goal row, or null when none exists. */
    fun weeklyDistanceSync(): Pair<Int, Boolean>? =
        database.readableDatabase.rawQuery("SELECT version,dirty FROM goals WHERE owner=? AND id='weekly-distance'", arrayOf(owner())).use { c -> if (c.moveToFirst()) c.getInt(0) to (c.getInt(1) == 1) else null }

    fun markWeeklySynced(version: Int, sentValue: Double) {
        database.writableDatabase.execSQL("UPDATE goals SET version=?, dirty=CASE WHEN target_value=? THEN 0 ELSE 1 END WHERE owner=? AND id='weekly-distance'", arrayOf(version, sentValue, owner()))
    }

    /** Takes the server's goal as it is and marks it clean. */
    fun applyRemoteWeekly(distanceMeters: Double, version: Int) {
        database.writableDatabase.execSQL(
            "INSERT INTO goals(owner,id,period,target_type,target_value,created_at,version,dirty) VALUES(?,'weekly-distance','weekly','distance_m',?,?,?,0) " +
                "ON CONFLICT(owner,id) DO UPDATE SET target_value=excluded.target_value, version=excluded.version, dirty=0", arrayOf(owner(), distanceMeters, System.currentTimeMillis(), version))
    }

    fun removeWeekly() { database.writableDatabase.delete("goals", "owner=? AND id='weekly-distance'", arrayOf(owner())) }
    fun weeklyDistanceGoal(): Goal? =
        database.readableDatabase.rawQuery("SELECT id,period,target_type,target_value,created_at FROM goals WHERE owner=? AND id='weekly-distance'", arrayOf(owner())).use { c ->
            if (!c.moveToFirst()) null else Goal(c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getLong(4))
        }
}

class IntegrationExportStore(private val database: RecoveredFitnessDatabase) {
    fun alreadyExported(activityId: String, target: String): Boolean =
        database.readableDatabase.rawQuery("SELECT 1 FROM integration_exports WHERE activity_id=? AND target=?", arrayOf(activityId, target)).use { it.moveToFirst() }
    fun markExported(activityId: String, target: String, timestampMillis: Long = System.currentTimeMillis()) {
        database.writableDatabase.insertWithOnConflict("integration_exports", null, ContentValues().apply {
            put("activity_id", activityId); put("target", target); put("exported_at", timestampMillis)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}

data class StoredHeartRateSample(val timestampMillis: Long, val beatsPerMinute: Int)

class SensorSampleStore(private val database: RecoveredFitnessDatabase) {
    fun saveHeartRate(timestampMillis: Long, heartRateBpm: Int, recordingSessionId: String? = null, rrIntervals: List<Int> = emptyList()) {
        database.writableDatabase.insertOrThrow("sensor_samples", null, ContentValues().apply {
            put("recording_session_id", recordingSessionId)
            put("timestamp_ms", timestampMillis)
            put("sensor_type", "heart_rate")
            put("value", heartRateBpm)
            put("unit", "bpm")
            put("metadata", if (rrIntervals.isEmpty()) null else rrIntervals.joinToString(","))
        })
    }
    /** Stores the quantities a live reading carries as separate append-only rows owned by the session. Returns how many rows were written. */
    fun saveLiveReading(reading: com.recoveredfitness.core.sensors.LiveSensorReading, recordingSessionId: String): Int {
        val rows = listOfNotNull(
            reading.cadence?.let { Triple("cadence", it, if (reading.source == "rsc") "spm" else "rpm") },
            reading.powerWatts?.let { Triple("power", it.toDouble(), "W") },
            reading.speedMetersPerSecond?.let { Triple("sensor_speed", it, "m/s") }
        )
        rows.forEach { (type, value, unit) ->
            database.writableDatabase.insertOrThrow("sensor_samples", null, ContentValues().apply {
                put("recording_session_id", recordingSessionId); put("timestamp_ms", reading.timestampMillis)
                put("sensor_type", type); put("value", value); put("unit", unit)
            })
        }
        return rows.size
    }

    /** Every stored sample of a recording or activity in the export representation, ordered by time, type then insertion. */
    fun samplesFor(recordingSessionId: String): List<ExportedSensorSample> {
        val out = mutableListOf<ExportedSensorSample>()
        database.readableDatabase.rawQuery("SELECT timestamp_ms,sensor_type,value,unit,metadata FROM sensor_samples WHERE recording_session_id=? ORDER BY timestamp_ms, sensor_type, id", arrayOf(recordingSessionId)).use { c ->
            while (c.moveToNext()) out += ExportedSensorSample(c.getLong(0), c.getString(1), c.getDouble(2), c.getString(3), if (c.isNull(4)) null else c.getString(4))
        }
        return out
    }

    fun heartRatesForSession(recordingSessionId: String): List<StoredHeartRateSample> {
        val out = mutableListOf<StoredHeartRateSample>()
        database.readableDatabase.rawQuery("SELECT timestamp_ms,value FROM sensor_samples WHERE recording_session_id=? AND sensor_type='heart_rate' ORDER BY timestamp_ms", arrayOf(recordingSessionId)).use { c ->
            while (c.moveToNext()) out += StoredHeartRateSample(c.getLong(0), c.getDouble(1).toInt())
        }
        return out
    }

}
