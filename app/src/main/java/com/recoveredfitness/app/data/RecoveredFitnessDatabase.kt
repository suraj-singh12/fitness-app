package com.recoveredfitness.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.SavedRoute

class RecoveredFitnessDatabase(context: Context) : SQLiteOpenHelper(context, "recovered-fitness.db", null, 8) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE activities(id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL, distance_m REAL NOT NULL, name TEXT, notes TEXT, edited_at INTEGER, elevation_gain_m REAL NOT NULL, elevation_loss_m REAL NOT NULL, average_speed_mps REAL NOT NULL, average_moving_speed_mps REAL NOT NULL, max_speed_mps REAL NOT NULL)")
        db.execSQL("CREATE TABLE activity_points(activity_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(activity_id, sequence), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE recording_checkpoint(id INTEGER PRIMARY KEY CHECK(id = 1), state TEXT NOT NULL, payload TEXT NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX activity_points_time ON activity_points(timestamp_ms)")
        createIncrementalRecordingTables(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS goals(id TEXT PRIMARY KEY NOT NULL, period TEXT NOT NULL, target_type TEXT NOT NULL, target_value REAL NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS routes(id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS route_points(route_id TEXT NOT NULL, sequence INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, PRIMARY KEY(route_id, sequence), FOREIGN KEY(route_id) REFERENCES routes(id) ON DELETE CASCADE)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createIncrementalRecordingTables(db)
            migrateLegacyCheckpointIfPresent(db)
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE activities ADD COLUMN name TEXT")
            db.execSQL("ALTER TABLE activities ADD COLUMN notes TEXT")
            db.execSQL("ALTER TABLE activities ADD COLUMN edited_at INTEGER")
        }
        if (oldVersion < 4 && !hasColumn(db, "recording_sessions", "pause_started_elapsed")) {
            db.execSQL("ALTER TABLE recording_sessions ADD COLUMN pause_started_elapsed INTEGER")
        }
        if (oldVersion < 5) {
            db.execSQL("CREATE TABLE IF NOT EXISTS sensor_samples(id INTEGER PRIMARY KEY AUTOINCREMENT, recording_session_id TEXT, timestamp_ms INTEGER NOT NULL, sensor_type TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, metadata TEXT)")
        }
        if (oldVersion < 6) {
            db.execSQL("CREATE TABLE IF NOT EXISTS integration_exports(activity_id TEXT NOT NULL, target TEXT NOT NULL, exported_at INTEGER NOT NULL, PRIMARY KEY(activity_id, target))")
        }
        if (oldVersion < 7) {
            db.execSQL("CREATE TABLE IF NOT EXISTS goals(id TEXT PRIMARY KEY NOT NULL, period TEXT NOT NULL, target_type TEXT NOT NULL, target_value REAL NOT NULL, created_at INTEGER NOT NULL)")
        }
        if (oldVersion < 8) {
            db.execSQL("CREATE TABLE IF NOT EXISTS routes(id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, created_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS route_points(route_id TEXT NOT NULL, sequence INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, PRIMARY KEY(route_id, sequence), FOREIGN KEY(route_id) REFERENCES routes(id) ON DELETE CASCADE)")
        }
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) if (c.getString(1) == column) return true
        }
        return false
    }

    private fun createIncrementalRecordingTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS recording_sessions(id TEXT PRIMARY KEY NOT NULL, state TEXT NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER, paused_accumulated_ms INTEGER NOT NULL, pause_started_at INTEGER, pause_started_elapsed INTEGER, break_indices TEXT NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS recording_samples(session_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(session_id, sequence), FOREIGN KEY(session_id) REFERENCES recording_sessions(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS recording_samples_time ON recording_samples(timestamp_ms)")
        db.execSQL("CREATE TABLE IF NOT EXISTS sensor_samples(id INTEGER PRIMARY KEY AUTOINCREMENT, recording_session_id TEXT, timestamp_ms INTEGER NOT NULL, sensor_type TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, metadata TEXT)")
    }

    private fun migrateLegacyCheckpointIfPresent(db: SQLiteDatabase) {
        try {
            db.rawQuery("SELECT payload FROM recording_checkpoint WHERE id=1", null).use { c ->
                if (!c.moveToFirst()) return
                val root = org.json.JSONObject(c.getString(0))
                val sessionId = "legacy-" + System.currentTimeMillis()
                val type = if (root.isNull("type")) "OTHER" else root.getString("type")
                val started = if (root.isNull("started")) System.currentTimeMillis() else root.getLong("started")
                val breaks = if (root.has("breaks")) root.getJSONArray("breaks").toString() else "[]"
                db.insertOrThrow("recording_sessions", null, ContentValues().apply {
                    put("id", sessionId); put("state", root.getString("state")); put("type", type); put("started_at", started)
                    if (!root.isNull("ended")) put("ended_at", root.getLong("ended"))
                    put("paused_accumulated_ms", root.optLong("paused")); if (!root.isNull("pauseStarted")) put("pause_started_at", root.getLong("pauseStarted"))
                    put("break_indices", breaks); put("updated_at", System.currentTimeMillis())
                })
                val points = root.getJSONArray("points")
                for (i in 0 until points.length()) {
                    val p = points.getJSONObject(i)
                    db.insertOrThrow("recording_samples", null, ContentValues().apply {
                        put("session_id", sessionId); put("sequence", i); put("timestamp_ms", p.getLong("time"))
                        put("latitude", p.getDouble("lat")); put("longitude", p.getDouble("lon"))
                        if (p.has("alt")) put("altitude_m", p.getDouble("alt")); if (p.has("acc")) put("accuracy_m", p.getDouble("acc")); if (p.has("speed")) put("speed_mps", p.getDouble("speed"))
                    })
                }
            }
        } catch (_: Exception) {
            // Preserve the legacy table untouched if malformed; a broken checkpoint must not block migration of completed activities.
        }
    }
}

class ActivityStore(private val database: RecoveredFitnessDatabase) {
    fun saveActivity(activity: RecordedActivity) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val s = activity.summary
            val m = s.metrics
            db.insertWithOnConflict("activities", null, ContentValues().apply {
                put("id", s.id); put("type", s.type.name); put("started_at", s.startedAtMillis); put("ended_at", s.endedAtMillis)
                s.name?.let { put("name", it) }; s.notes?.let { put("notes", it) }; s.editedAtMillis?.let { put("edited_at", it) }
                put("elapsed_ms", m.elapsedMillis); put("moving_ms", m.movingMillis); put("distance_m", m.distanceMeters)
                put("elevation_gain_m", m.elevationGainMeters); put("elevation_loss_m", m.elevationLossMeters)
                put("average_speed_mps", m.averageSpeedMetersPerSecond); put("average_moving_speed_mps", m.averageMovingSpeedMetersPerSecond); put("max_speed_mps", m.maxSpeedMetersPerSecond)
            }, SQLiteDatabase.CONFLICT_IGNORE)
            activity.points.forEachIndexed { index, p ->
                db.insertWithOnConflict("activity_points", null, ContentValues().apply {
                    put("activity_id", s.id); put("sequence", index); put("timestamp_ms", p.timestampMillis)
                    put("latitude", p.latitudeDegrees); put("longitude", p.longitudeDegrees)
                    if (p.altitudeMeters != null) put("altitude_m", p.altitudeMeters)
                    if (p.horizontalAccuracyMeters != null) put("accuracy_m", p.horizontalAccuracyMeters)
                    if (p.sensorSpeedMetersPerSecond != null) put("speed_mps", p.sensorSpeedMetersPerSecond)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun listActivities(): List<ActivitySummary> {
        val out = mutableListOf<ActivitySummary>()
        database.readableDatabase.rawQuery("SELECT id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps,name,notes,edited_at FROM activities ORDER BY started_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val metrics = ActivityMetrics(c.getLong(4), c.getLong(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9), c.getDouble(10), c.getDouble(11))
                out += ActivitySummary(c.getString(0), ActivityType.valueOf(c.getString(1)), c.getLong(2), c.getLong(3), metrics, emptyList(), if (c.isNull(12)) null else c.getString(12), if (c.isNull(13)) null else c.getString(13), if (c.isNull(14)) null else c.getLong(14))
            }
        }
        return out
    }

    fun loadActivity(id: String): RecordedActivity? {
        val summary = listActivities().firstOrNull { it.id == id } ?: return null
        val points = mutableListOf<GeoPoint>()
        database.readableDatabase.rawQuery("SELECT timestamp_ms,latitude,longitude,altitude_m,accuracy_m,speed_mps FROM activity_points WHERE activity_id=? ORDER BY sequence", arrayOf(id)).use { c ->
            while (c.moveToNext()) {
                points += GeoPoint(
                    c.getLong(0), c.getDouble(1), c.getDouble(2),
                    if (c.isNull(3)) null else c.getDouble(3),
                    if (c.isNull(4)) null else c.getFloat(4),
                    if (c.isNull(5)) null else c.getFloat(5)
                )
            }
        }
        return RecordedActivity(summary, points)
    }

    fun editActivityMetadata(id: String, name: String?, notes: String?, editedAtMillis: Long = System.currentTimeMillis()): Boolean {
        val changed = database.writableDatabase.update("activities", ContentValues().apply {
            if (name == null) putNull("name") else put("name", name)
            if (notes == null) putNull("notes") else put("notes", notes)
            put("edited_at", editedAtMillis)
        }, "id=?", arrayOf(id))
        return changed == 1
    }

    fun deleteActivity(id: String) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.delete("activity_points", "activity_id=?", arrayOf(id))
            db.delete("activities", "id=?", arrayOf(id))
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

class GoalStore(private val database: RecoveredFitnessDatabase) {
    fun saveWeeklyDistanceGoal(distanceMeters: Double) {
        database.writableDatabase.insertWithOnConflict("goals", null, ContentValues().apply {
            put("id", "weekly-distance"); put("period", "weekly"); put("target_type", "distance_m")
            put("target_value", distanceMeters); put("created_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun weeklyDistanceGoal(): Goal? =
        database.readableDatabase.rawQuery("SELECT id,period,target_type,target_value,created_at FROM goals WHERE id='weekly-distance'", null).use { c ->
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
    fun heartRatesForSession(recordingSessionId: String): List<StoredHeartRateSample> {
        val out = mutableListOf<StoredHeartRateSample>()
        database.readableDatabase.rawQuery("SELECT timestamp_ms,value FROM sensor_samples WHERE recording_session_id=? AND sensor_type='heart_rate' ORDER BY timestamp_ms", arrayOf(recordingSessionId)).use { c ->
            while (c.moveToNext()) out += StoredHeartRateSample(c.getLong(0), c.getDouble(1).toInt())
        }
        return out
    }

}
