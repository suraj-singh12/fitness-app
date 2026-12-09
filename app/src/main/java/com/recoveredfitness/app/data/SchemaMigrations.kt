package com.recoveredfitness.app.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** A diagnostic produced while migrating; written to `recovery_diagnostics` once that table exists. */
data class MigrationDiagnostic(val source: String, val sessionId: String?, val detail: String, val payload: String?)

class MigrationContext(val nowMillis: () -> Long, val diagnostics: MutableList<MigrationDiagnostic> = mutableListOf())

class Migration(val version: Int, val description: String, val apply: (SQLiteDatabase, MigrationContext) -> Unit)

/**
 * The single versioned definition of the schema. A fresh install runs every migration from version 0, so a fresh
 * database and a migrated database are produced by the same statements and cannot diverge.
 */
object SchemaMigrations {
    val all: List<Migration> = listOf(
        Migration(1, "completed activities and legacy single-row checkpoint") { db, _ ->
            db.execSQL("CREATE TABLE activities(id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL, distance_m REAL NOT NULL, elevation_gain_m REAL NOT NULL, elevation_loss_m REAL NOT NULL, average_speed_mps REAL NOT NULL, average_moving_speed_mps REAL NOT NULL, max_speed_mps REAL NOT NULL)")
            db.execSQL("CREATE TABLE activity_points(activity_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(activity_id, sequence), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE recording_checkpoint(id INTEGER PRIMARY KEY CHECK(id = 1), state TEXT NOT NULL, payload TEXT NOT NULL, updated_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX activity_points_time ON activity_points(timestamp_ms)")
        },
        Migration(2, "incremental recording tables and legacy checkpoint import") { db, ctx ->
            db.execSQL("CREATE TABLE IF NOT EXISTS recording_sessions(id TEXT PRIMARY KEY NOT NULL, state TEXT NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER, paused_accumulated_ms INTEGER NOT NULL, pause_started_at INTEGER, break_indices TEXT NOT NULL, updated_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS recording_samples(session_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(session_id, sequence), FOREIGN KEY(session_id) REFERENCES recording_sessions(id) ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS recording_samples_time ON recording_samples(timestamp_ms)")
            importLegacyCheckpoint(db, ctx)
        },
        Migration(3, "activity name, notes and edit time") { db, _ ->
            db.execSQL("ALTER TABLE activities ADD COLUMN name TEXT")
            db.execSQL("ALTER TABLE activities ADD COLUMN notes TEXT")
            db.execSQL("ALTER TABLE activities ADD COLUMN edited_at INTEGER")
        },
        Migration(4, "monotonic pause anchor") { db, _ ->
            if (!hasColumn(db, "recording_sessions", "pause_started_elapsed")) db.execSQL("ALTER TABLE recording_sessions ADD COLUMN pause_started_elapsed INTEGER")
        },
        Migration(5, "sensor samples") { db, _ ->
            db.execSQL("CREATE TABLE IF NOT EXISTS sensor_samples(id INTEGER PRIMARY KEY AUTOINCREMENT, recording_session_id TEXT, timestamp_ms INTEGER NOT NULL, sensor_type TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, metadata TEXT)")
        },
        Migration(6, "integration export markers") { db, _ ->
            db.execSQL("CREATE TABLE IF NOT EXISTS integration_exports(activity_id TEXT NOT NULL, target TEXT NOT NULL, exported_at INTEGER NOT NULL, PRIMARY KEY(activity_id, target))")
        },
        Migration(7, "goals") { db, _ ->
            db.execSQL("CREATE TABLE IF NOT EXISTS goals(id TEXT PRIMARY KEY NOT NULL, period TEXT NOT NULL, target_type TEXT NOT NULL, target_value REAL NOT NULL, created_at INTEGER NOT NULL)")
        },
        Migration(8, "routes") { db, _ ->
            db.execSQL("CREATE TABLE IF NOT EXISTS routes(id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, created_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS route_points(route_id TEXT NOT NULL, sequence INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, PRIMARY KEY(route_id, sequence), FOREIGN KEY(route_id) REFERENCES routes(id) ON DELETE CASCADE)")
        },
        Migration(9, "stage 0: cascades, indexes, segments, pauses, splits, provenance, diagnostics") { db, ctx -> migrateToV9(db, ctx) },
        Migration(10, "durable sync outbox, known server versions and sync state") { db, _ ->
            // No foreign key to activities: a delete tombstone must outlive the activity row it describes.
            db.execSQL("CREATE TABLE sync_outbox(seq INTEGER PRIMARY KEY AUTOINCREMENT, activity_id TEXT NOT NULL, change_json TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, next_attempt_at INTEGER NOT NULL DEFAULT 0, last_error TEXT, state TEXT NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','FAILED')), created_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX sync_outbox_due ON sync_outbox(state, next_attempt_at, seq)")
            db.execSQL("CREATE TABLE sync_versions(activity_id TEXT PRIMARY KEY NOT NULL, version INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE sync_state(key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        },
        Migration(11, "training documents (workouts and plans) and athlete profile") { db, _ ->
            // Mirrors the backend user_documents shape (kind, id, name, JSON data, version) so the same documents can be pushed unchanged.
            // version is the last server version seen (0 = never synced); dirty marks local changes the server has not accepted; deleted is a tombstone.
            db.execSQL("CREATE TABLE training_docs(kind TEXT NOT NULL CHECK(kind IN ('workout','plan')), id TEXT NOT NULL, name TEXT NOT NULL, data TEXT NOT NULL, version INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(kind, id))")
            db.execSQL("CREATE INDEX training_docs_dirty ON training_docs(dirty, kind)")
            db.execSQL("CREATE TABLE athlete_profile(id INTEGER PRIMARY KEY CHECK(id = 1), max_hr INTEGER, rest_hr INTEGER, ftp_watts INTEGER, threshold_pace_s_per_km INTEGER, sex TEXT CHECK(sex IS NULL OR sex IN ('MALE','FEMALE')), birth_year INTEGER, updated_at INTEGER NOT NULL)")
        },
        Migration(12, "session RPE, manual entry flag and laps saved with the activity") { db, _ ->
            db.execSQL("ALTER TABLE activities ADD COLUMN session_rpe INTEGER CHECK(session_rpe IS NULL OR (session_rpe BETWEEN 1 AND 10))")
            db.execSQL("ALTER TABLE activities ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE activity_laps(activity_id TEXT NOT NULL, idx INTEGER NOT NULL, active_ms INTEGER NOT NULL, distance_m REAL NOT NULL, PRIMARY KEY(activity_id, idx), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
            // Laps are marked while the recording is in progress, so they are durable before the activity exists and are copied into activity_laps at finalization.
            db.execSQL("CREATE TABLE recording_laps(session_id TEXT NOT NULL, idx INTEGER NOT NULL, active_ms INTEGER NOT NULL, distance_m REAL NOT NULL, PRIMARY KEY(session_id, idx), FOREIGN KEY(session_id) REFERENCES recording_sessions(id) ON DELETE CASCADE)")
        },
        Migration(13, "sync state for goals and the athlete profile") { db, _ ->
            // Same meaning as in training_docs: version is the last server version seen (0 = never synced), dirty marks a change the server has not accepted.
            // Existing rows start dirty, so the first sync uploads what the athlete already saved.
            db.execSQL("ALTER TABLE goals ADD COLUMN version INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE goals ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE athlete_profile ADD COLUMN version INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE athlete_profile ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
        },
        Migration(14, "account and server scoped sync bookkeeping, activity membership and consent log") { db, _ ->
            // scope identifies one account on one server (hash of address and email). '' is an unassigned legacy scope: rows written before v14 carry it, and the
            // coordinator assigns them to the account the settings say the bookkeeping belongs to, or leaves them unused.
            db.execSQL("ALTER TABLE sync_outbox ADD COLUMN scope TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX sync_outbox_scope_due ON sync_outbox(scope, state, next_attempt_at, seq)")
            db.execSQL("CREATE TABLE sync_versions_v14(scope TEXT NOT NULL, activity_id TEXT NOT NULL, version INTEGER NOT NULL, PRIMARY KEY(scope, activity_id))")
            db.execSQL("INSERT INTO sync_versions_v14(scope, activity_id, version) SELECT '', activity_id, version FROM sync_versions")
            db.execSQL("DROP TABLE sync_versions"); db.execSQL("ALTER TABLE sync_versions_v14 RENAME TO sync_versions")
            db.execSQL("CREATE TABLE sync_state_v14(scope TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(scope, key))")
            db.execSQL("INSERT INTO sync_state_v14(scope, key, value) SELECT '', key, value FROM sync_state")
            db.execSQL("DROP TABLE sync_state"); db.execSQL("ALTER TABLE sync_state_v14 RENAME TO sync_state")
            // An activity belongs to no account (no row) until it is uploaded with consent, recorded while sync is on, or received from the account.
            // No foreign key: a delete tombstone and the record of what the account holds outlive the activity row.
            db.execSQL("CREATE TABLE sync_membership(scope TEXT NOT NULL, activity_id TEXT NOT NULL, origin TEXT NOT NULL CHECK(origin IN ('CONSENT','NEW_WHILE_SYNCING','PULLED','LEGACY')), at INTEGER NOT NULL, PRIMARY KEY(scope, activity_id))")
            db.execSQL("CREATE INDEX sync_membership_activity ON sync_membership(activity_id)")
            db.execSQL("INSERT INTO sync_membership(scope, activity_id, origin, at) SELECT '', activity_id, 'LEGACY', 0 FROM sync_versions WHERE scope = '' AND activity_id IN (SELECT id FROM activities)")
            db.execSQL("CREATE TABLE sync_consent_log(id INTEGER PRIMARY KEY AUTOINCREMENT, scope TEXT NOT NULL, at INTEGER NOT NULL, activities INTEGER NOT NULL, documents INTEGER NOT NULL, categories TEXT NOT NULL)")
        },
        Migration(15, "account and server ownership of training documents") { db, _ ->
            // v14 sign-in could reset any document to version zero. Neither version nor the last
            // signed-in account identifies its owner. Preserve the rows in a separate review scope.
            db.execSQL("CREATE TABLE training_docs_v15(owner TEXT NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('workout','plan')), id TEXT NOT NULL, name TEXT NOT NULL, data TEXT NOT NULL, version INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(owner,kind,id))")
            db.execSQL("INSERT INTO training_docs_v15 SELECT 'legacy',* FROM training_docs")
            db.execSQL("DROP TABLE training_docs")
            db.execSQL("ALTER TABLE training_docs_v15 RENAME TO training_docs")
            db.execSQL("CREATE INDEX training_docs_dirty ON training_docs(owner,dirty,kind)")
            db.execSQL("CREATE TABLE goals_v15(owner TEXT NOT NULL, id TEXT NOT NULL, period TEXT NOT NULL, target_type TEXT NOT NULL, target_value REAL NOT NULL, created_at INTEGER NOT NULL, version INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(owner,id))")
            db.execSQL("INSERT INTO goals_v15 SELECT 'legacy',* FROM goals")
            db.execSQL("DROP TABLE goals")
            db.execSQL("ALTER TABLE goals_v15 RENAME TO goals")
            db.execSQL("CREATE TABLE athlete_profile_v15(owner TEXT NOT NULL PRIMARY KEY, max_hr INTEGER, rest_hr INTEGER, ftp_watts INTEGER, threshold_pace_s_per_km INTEGER, sex TEXT CHECK(sex IS NULL OR sex IN ('MALE','FEMALE')), birth_year INTEGER, updated_at INTEGER NOT NULL, version INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1)")
            db.execSQL("INSERT INTO athlete_profile_v15 SELECT 'legacy',max_hr,rest_hr,ftp_watts,threshold_pace_s_per_km,sex,birth_year,updated_at,version,dirty FROM athlete_profile")
            db.execSQL("DROP TABLE athlete_profile")
            db.execSQL("ALTER TABLE athlete_profile_v15 RENAME TO athlete_profile")
            db.execSQL("DELETE FROM sync_state WHERE key='doc_cursor'")
            db.execSQL("INSERT OR IGNORE INTO sync_membership(scope,activity_id,origin,at) SELECT '',a.id,'LEGACY',0 FROM activities a JOIN sync_outbox o ON o.activity_id=a.id WHERE o.scope=''")
        },
        Migration(16, "persistent document retry attempts and terminal state") { db, _ ->
            db.execSQL("CREATE TABLE document_retries(owner TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, fingerprint TEXT NOT NULL, attempts INTEGER NOT NULL, due_at INTEGER NOT NULL, reason TEXT NOT NULL, failed INTEGER NOT NULL CHECK(failed IN (0,1)), PRIMARY KEY(owner,kind,id))")
        },
        Migration(17, "active recording workout snapshot and guidance progress") { db, _ ->
            db.execSQL("CREATE TABLE recording_workout(session_id TEXT PRIMARY KEY NOT NULL REFERENCES recording_sessions(id) ON DELETE CASCADE, owner TEXT NOT NULL, workout_id TEXT NOT NULL, name TEXT NOT NULL, workout TEXT NOT NULL, progress TEXT NOT NULL)")
        }
    )

    val currentVersion: Int get() = all.last().version

    /** Applies every migration with version in (from, to]. */
    fun migrate(db: SQLiteDatabase, from: Int, to: Int = currentVersion, context: MigrationContext = MigrationContext({ System.currentTimeMillis() })) {
        all.filter { it.version > from && it.version <= to }.forEach { it.apply(db, context) }
        if (to >= 9 && context.diagnostics.isNotEmpty()) {
            context.diagnostics.forEach { d -> RecoveryDiagnosticsStore.insert(db, context.nowMillis(), d.source, d.sessionId, d.detail, d.payload) }
            context.diagnostics.clear()
        }
    }

    private fun migrateToV9(db: SQLiteDatabase, ctx: MigrationContext) {
        db.execSQL("ALTER TABLE activities ADD COLUMN active_ms INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE activities SET active_ms = elapsed_ms")
        db.execSQL("CREATE INDEX activities_started_at ON activities(started_at DESC)")
        db.execSQL("CREATE TABLE activity_splits(activity_id TEXT NOT NULL, idx INTEGER NOT NULL, distance_m REAL NOT NULL, duration_ms INTEGER NOT NULL, average_speed_mps REAL NOT NULL, complete INTEGER NOT NULL, PRIMARY KEY(activity_id, idx), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE activity_segments(activity_id TEXT NOT NULL, idx INTEGER NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER, active_ms INTEGER, PRIMARY KEY(activity_id, idx), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE activity_pause_intervals(activity_id TEXT NOT NULL, idx INTEGER NOT NULL, type TEXT NOT NULL CHECK(type IN ('MANUAL','AUTO','SYSTEM')), started_at INTEGER NOT NULL, ended_at INTEGER, duration_ms INTEGER, PRIMARY KEY(activity_id, idx), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE activity_discontinuities(activity_id TEXT NOT NULL, idx INTEGER NOT NULL, at INTEGER NOT NULL, kind TEXT NOT NULL, gap_ms INTEGER NOT NULL, detail TEXT NOT NULL, PRIMARY KEY(activity_id, idx), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE activity_provenance(activity_id TEXT PRIMARY KEY NOT NULL, method_version TEXT NOT NULL, parameters TEXT NOT NULL, input_hash TEXT NOT NULL, FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("ALTER TABLE recording_sessions ADD COLUMN timing TEXT")
        db.execSQL("CREATE TABLE recovery_diagnostics(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, source TEXT NOT NULL, session_id TEXT, detail TEXT NOT NULL, payload TEXT)")

        // integration_exports gains a foreign key, which SQLite only allows through a table rebuild. Rows whose activity no longer exists are orphans.
        // Installs created by the baseline revision at version 8 never got this table (D-001), so make sure it exists before copying.
        db.execSQL("CREATE TABLE IF NOT EXISTS integration_exports(activity_id TEXT NOT NULL, target TEXT NOT NULL, exported_at INTEGER NOT NULL, PRIMARY KEY(activity_id, target))")
        db.execSQL("CREATE TABLE integration_exports_v9(activity_id TEXT NOT NULL, target TEXT NOT NULL, exported_at INTEGER NOT NULL, PRIMARY KEY(activity_id, target), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
        db.execSQL("INSERT INTO integration_exports_v9(activity_id, target, exported_at) SELECT activity_id, target, exported_at FROM integration_exports WHERE activity_id IN (SELECT id FROM activities)")
        db.execSQL("DROP TABLE integration_exports")
        db.execSQL("ALTER TABLE integration_exports_v9 RENAME TO integration_exports")

        // Sensor samples are written while a recording is still in progress, before the activity row exists, so a trigger
        // (not a foreign key) removes them with their activity. Orphans of earlier deletions are removed here and counted.
        db.execSQL("CREATE INDEX sensor_samples_session ON sensor_samples(recording_session_id, sensor_type, timestamp_ms)")
        db.execSQL("CREATE TRIGGER activities_delete_cleanup AFTER DELETE ON activities BEGIN DELETE FROM sensor_samples WHERE recording_session_id = OLD.id; END")
        val removed = db.compileStatement("SELECT COUNT(*) FROM sensor_samples WHERE recording_session_id IS NOT NULL AND recording_session_id NOT IN (SELECT id FROM activities) AND recording_session_id NOT IN (SELECT id FROM recording_sessions)").simpleQueryForLong()
        if (removed > 0) {
            db.execSQL("DELETE FROM sensor_samples WHERE recording_session_id IS NOT NULL AND recording_session_id NOT IN (SELECT id FROM activities) AND recording_session_id NOT IN (SELECT id FROM recording_sessions)")
            ctx.diagnostics += MigrationDiagnostic("migration-v9", null, "removed $removed orphan sensor samples that belonged to no activity or recording", null)
        }
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) if (c.getString(1) == column) return true
        }
        return false
    }

    /** A malformed legacy checkpoint is kept untouched and reported, and never blocks migration of completed activities. */
    private fun importLegacyCheckpoint(db: SQLiteDatabase, ctx: MigrationContext) {
        var payload: String? = null
        db.execSQL("SAVEPOINT legacy_checkpoint")
        try {
            db.rawQuery("SELECT payload FROM recording_checkpoint WHERE id=1", null).use { c ->
                if (!c.moveToFirst()) { db.execSQL("RELEASE legacy_checkpoint"); return }
                payload = c.getString(0)
            }
            val root = org.json.JSONObject(payload!!)
            val now = ctx.nowMillis()
            val sessionId = "legacy-$now"
            val type = if (root.isNull("type")) "OTHER" else root.getString("type")
            val started = if (root.isNull("started")) now else root.getLong("started")
            val breaks = if (root.has("breaks")) root.getJSONArray("breaks").toString() else "[]"
            db.insertOrThrow("recording_sessions", null, ContentValues().apply {
                put("id", sessionId); put("state", root.getString("state")); put("type", type); put("started_at", started)
                if (!root.isNull("ended")) put("ended_at", root.getLong("ended"))
                put("paused_accumulated_ms", root.optLong("paused")); if (!root.isNull("pauseStarted")) put("pause_started_at", root.getLong("pauseStarted"))
                put("break_indices", breaks); put("updated_at", now)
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
            db.execSQL("RELEASE legacy_checkpoint")
        } catch (e: Exception) {
            db.execSQL("ROLLBACK TO legacy_checkpoint")
            db.execSQL("RELEASE legacy_checkpoint")
            ctx.diagnostics += MigrationDiagnostic("legacy-checkpoint-import", null, "legacy checkpoint could not be imported: ${e.javaClass.simpleName}: ${e.message}", payload)
        }
    }
}
