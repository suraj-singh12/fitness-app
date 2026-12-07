package com.recoveredfitness.app.data

import android.database.sqlite.SQLiteDatabase

/**
 * Real SQLite files in the shape of every historical schema version. The DDL is reconstructed from the version
 * history encoded in the baseline `onUpgrade` (the original release artifacts were not available), so it is
 * evidence of upgrade-path correctness, not of what any shipped build wrote.
 */
object HistoricalSchemas {
    private val v1 = listOf(
        "CREATE TABLE activities(id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL, distance_m REAL NOT NULL, elevation_gain_m REAL NOT NULL, elevation_loss_m REAL NOT NULL, average_speed_mps REAL NOT NULL, average_moving_speed_mps REAL NOT NULL, max_speed_mps REAL NOT NULL)",
        "CREATE TABLE activity_points(activity_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(activity_id, sequence), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)",
        "CREATE TABLE recording_checkpoint(id INTEGER PRIMARY KEY CHECK(id = 1), state TEXT NOT NULL, payload TEXT NOT NULL, updated_at INTEGER NOT NULL)",
        "CREATE INDEX activity_points_time ON activity_points(timestamp_ms)"
    )
    private val v2 = listOf(
        "CREATE TABLE IF NOT EXISTS recording_sessions(id TEXT PRIMARY KEY NOT NULL, state TEXT NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER, paused_accumulated_ms INTEGER NOT NULL, pause_started_at INTEGER, break_indices TEXT NOT NULL, updated_at INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS recording_samples(session_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(session_id, sequence), FOREIGN KEY(session_id) REFERENCES recording_sessions(id) ON DELETE CASCADE)",
        "CREATE INDEX IF NOT EXISTS recording_samples_time ON recording_samples(timestamp_ms)"
    )
    private val v3 = listOf("ALTER TABLE activities ADD COLUMN name TEXT", "ALTER TABLE activities ADD COLUMN notes TEXT", "ALTER TABLE activities ADD COLUMN edited_at INTEGER")
    private val v4 = listOf("ALTER TABLE recording_sessions ADD COLUMN pause_started_elapsed INTEGER")
    private val v5 = listOf("CREATE TABLE IF NOT EXISTS sensor_samples(id INTEGER PRIMARY KEY AUTOINCREMENT, recording_session_id TEXT, timestamp_ms INTEGER NOT NULL, sensor_type TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, metadata TEXT)")
    private val v6 = listOf("CREATE TABLE IF NOT EXISTS integration_exports(activity_id TEXT NOT NULL, target TEXT NOT NULL, exported_at INTEGER NOT NULL, PRIMARY KEY(activity_id, target))")
    private val v7 = listOf("CREATE TABLE IF NOT EXISTS goals(id TEXT PRIMARY KEY NOT NULL, period TEXT NOT NULL, target_type TEXT NOT NULL, target_value REAL NOT NULL, created_at INTEGER NOT NULL)")
    private val v8 = listOf(
        "CREATE TABLE IF NOT EXISTS routes(id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, created_at INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS route_points(route_id TEXT NOT NULL, sequence INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, PRIMARY KEY(route_id, sequence), FOREIGN KEY(route_id) REFERENCES routes(id) ON DELETE CASCADE)"
    )
    private val byVersion = listOf(v1, v2, v3, v4, v5, v6, v7, v8)

    val versions = 1..8

    /** Creates the schema as a user who upgraded step by step to [version]. */
    fun create(db: SQLiteDatabase, version: Int) {
        require(version in versions)
        byVersion.take(version).forEach { stmts -> stmts.forEach(db::execSQL) }
        db.version = version
    }

    /** The exact `onCreate` DDL of the baseline revision (fresh install of version 8, which skipped the ALTER path). */
    fun createBaselineFreshInstallV8(db: SQLiteDatabase) {
        listOf(
            "CREATE TABLE activities(id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL, distance_m REAL NOT NULL, name TEXT, notes TEXT, edited_at INTEGER, elevation_gain_m REAL NOT NULL, elevation_loss_m REAL NOT NULL, average_speed_mps REAL NOT NULL, average_moving_speed_mps REAL NOT NULL, max_speed_mps REAL NOT NULL)",
            v1[1], v1[2], v1[3],
            "CREATE TABLE IF NOT EXISTS recording_sessions(id TEXT PRIMARY KEY NOT NULL, state TEXT NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER, paused_accumulated_ms INTEGER NOT NULL, pause_started_at INTEGER, pause_started_elapsed INTEGER, break_indices TEXT NOT NULL, updated_at INTEGER NOT NULL)",
            v2[1], v2[2], v5[0]
        ).forEach(db::execSQL)
        (v7 + v8).forEach(db::execSQL)
        db.version = 8
    }

    /** Rows that exist at [version]: one activity with points, plus whatever the version's tables allow. */
    fun seed(db: SQLiteDatabase, version: Int) {
        db.execSQL("INSERT INTO activities(id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps) VALUES('kept','RUN',1000,11000,10000,9000,100.0,1.0,2.0,0.1,0.11,0.5)")
        db.execSQL("INSERT INTO activity_points(activity_id,sequence,timestamp_ms,latitude,longitude) VALUES('kept',0,1000,51.5,0.0),('kept',1,11000,51.5001,0.0)")
        if (version >= 2) {
            db.execSQL("INSERT INTO recording_sessions(id,state,type,started_at,paused_accumulated_ms,break_indices,updated_at) VALUES('live','RECORDING','RIDE',5000,0,'[]',6000)")
            db.execSQL("INSERT INTO recording_samples(session_id,sequence,timestamp_ms,latitude,longitude) VALUES('live',0,5500,51.6,0.0)")
        }
        if (version >= 5) {
            db.execSQL("INSERT INTO sensor_samples(recording_session_id,timestamp_ms,sensor_type,value,unit) VALUES('kept',2000,'heart_rate',140,'bpm'),('live',5600,'heart_rate',120,'bpm'),('deleted-long-ago',3000,'heart_rate',99,'bpm')")
        }
        if (version >= 6) {
            db.execSQL("INSERT INTO integration_exports(activity_id,target,exported_at) VALUES('kept','health_connect',12000),('deleted-long-ago','health_connect',13000)")
        }
    }
}
