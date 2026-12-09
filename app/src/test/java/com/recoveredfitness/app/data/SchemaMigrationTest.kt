package com.recoveredfitness.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SchemaMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    private fun fixtureFile() = context.getDatabasePath("recovered-fitness.db").also { it.parentFile?.mkdirs() }

    private fun build(block: (SQLiteDatabase) -> Unit) {
        context.deleteDatabase("recovered-fitness.db")
        SQLiteDatabase.openOrCreateDatabase(fixtureFile(), null).use(block)
    }

    private fun masterRows(db: SQLiteDatabase): List<String> {
        val out = mutableListOf<String>()
        db.rawQuery("SELECT type,name,tbl_name,COALESCE(sql,'') FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY type,name", null).use { c ->
            while (c.moveToNext()) out += "${c.getString(0)}|${c.getString(1)}|${c.getString(2)}|${c.getString(3).replace(Regex("\\s+"), " ").replace("\"", "")}"
        }
        return out
    }

    /** Column order independent description of tables, foreign keys, indexes and triggers. */
    private fun structure(db: SQLiteDatabase): List<String> {
        val out = mutableListOf<String>()
        val tables = mutableListOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY name", null).use { while (it.moveToNext()) tables += it.getString(0) }
        tables.forEach { t ->
            val cols = mutableListOf<String>()
            db.rawQuery("PRAGMA table_info($t)", null).use { while (it.moveToNext()) cols += "${it.getString(1)} ${it.getString(2)} notnull=${it.getInt(3)} default=${it.getString(4)} pk=${it.getInt(5)}" }
            out += "table $t: ${cols.sorted()}"
            val fks = mutableListOf<String>()
            db.rawQuery("PRAGMA foreign_key_list($t)", null).use { while (it.moveToNext()) fks += "${it.getString(3)}->${it.getString(2)}.${it.getString(4)} on_delete=${it.getString(6)}" }
            out += "fk $t: ${fks.sorted()}"
            val idx = mutableListOf<String>()
            db.rawQuery("PRAGMA index_list($t)", null).use { while (it.moveToNext()) idx += it.getString(1).takeIf { n -> !n.startsWith("sqlite_autoindex") } ?: "auto" }
            out += "idx $t: ${idx.sorted()}"
        }
        db.rawQuery("SELECT name,sql FROM sqlite_master WHERE type='trigger' ORDER BY name", null).use { while (it.moveToNext()) out += "trigger ${it.getString(0)}: ${it.getString(1).replace(Regex("\\s+"), " ")}" }
        return out
    }

    private fun freshDump(): Pair<List<String>, List<String>> {
        context.deleteDatabase("recovered-fitness.db")
        val helper = RecoveredFitnessDatabase(context)
        val db = helper.readableDatabase
        val r = masterRows(db) to structure(db)
        helper.close()
        return r
    }

    @Test
    fun `D-001 fresh install creates integration_exports and every current table`() {
        val helper = RecoveredFitnessDatabase(context)
        val names = mutableSetOf<String>()
        helper.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { while (it.moveToNext()) names += it.getString(0) }
        listOf("integration_exports", "activity_splits", "activity_segments", "activity_pause_intervals", "activity_discontinuities", "activity_provenance", "recovery_diagnostics", "sensor_samples").forEach { assertTrue("missing $it", it in names) }
        val activities = ActivityStore(helper)
        activities.saveActivity(sampleActivity("a1"))
        val exports = IntegrationExportStore(helper)
        exports.markExported("a1", "health_connect")
        assertTrue(exports.alreadyExported("a1", "health_connect"))
        helper.close()
    }

    @Test
    fun `D-002 fresh install schema equals the schema migrated from every historical version`() {
        val (freshMaster, freshStructure) = freshDump()
        for (version in HistoricalSchemas.versions) {
            build { HistoricalSchemas.create(it, version); HistoricalSchemas.seed(it, version) }
            val helper = RecoveredFitnessDatabase(context)
            val db = helper.readableDatabase
            assertEquals("sqlite_master differs after migrating from v$version", freshMaster, masterRows(db))
            assertEquals("structure differs after migrating from v$version", freshStructure, structure(db))
            assertEquals(SchemaMigrations.currentVersion, db.version)
            helper.close()
        }
    }

    @Test
    fun `version 16 active recording migrates without inventing workout progress`() {
        build { db ->
            SchemaMigrations.migrate(db, 0, 16)
            db.version = 16
            db.execSQL("INSERT INTO recording_sessions(id,state,type,started_at,paused_accumulated_ms,break_indices,updated_at) VALUES('active','RECORDING','RUN',1000,0,'[]',2000)")
        }
        RecoveredFitnessDatabase(context).use {
            val store = RecordingCheckpointStore(it)
            assertEquals("active", store.load()?.sessionId)
            assertEquals(null, store.loadWorkout("active"))
            assertEquals(17, it.readableDatabase.version)
        }
    }

    @Test
    fun `fresh install schema equals a baseline version 8 fresh install after migration by structure`() {
        val (_, freshStructure) = freshDump()
        // The baseline fresh install had no integration_exports table (D-001), so seed only what that schema can hold.
        build { HistoricalSchemas.createBaselineFreshInstallV8(it); HistoricalSchemas.seed(it, 5) }
        val helper = RecoveredFitnessDatabase(context)
        assertEquals(freshStructure, structure(helper.readableDatabase))
        helper.close()
    }

    @Test
    fun `data survives migration from every historical version and orphans are cleaned and reported`() {
        for (version in HistoricalSchemas.versions) {
            build { HistoricalSchemas.create(it, version); HistoricalSchemas.seed(it, version) }
            val helper = RecoveredFitnessDatabase(context)
            val store = ActivityStore(helper)
            val loaded = store.loadActivity("kept")!!
            assertEquals("v$version points", 2, loaded.points.size)
            assertEquals("v$version active_ms backfilled", 10_000L, loaded.summary.metrics.activeMillis)
            val db = helper.readableDatabase
            if (version >= 5) {
                assertEquals(1, SensorSampleStore(helper).heartRatesForSession("kept").size)
                assertEquals("in-progress session samples kept", 1, SensorSampleStore(helper).heartRatesForSession("live").size)
                assertEquals("orphans removed", 0, SensorSampleStore(helper).heartRatesForSession("deleted-long-ago").size)
                assertTrue(RecoveryDiagnosticsStore(helper).list().any { it.source == "migration-v9" })
            }
            if (version >= 6) {
                assertTrue(IntegrationExportStore(helper).alreadyExported("kept", "health_connect"))
                assertEquals(false, IntegrationExportStore(helper).alreadyExported("deleted-long-ago", "health_connect"))
            }
            if (version >= 2) assertEquals("v$version in-progress session", "live", RecordingCheckpointStore(helper).load()?.sessionId)
            if (version >= 2) {
                val restored = RecordingCheckpointStore(helper).load()!!
                assertEquals("legacy session gets synthesized timing", 1, restored.segments.size)
                assertEquals(null, restored.bootId)
            }
            db.rawQuery("PRAGMA foreign_key_check", null).use { assertEquals("v$version fk violations", 0, it.count) }
            helper.close()
        }
    }

    @Test
    fun `v10 adds the sync tables to a version 9 database and keeps its activities`() {
        build { db ->
            SchemaMigrations.migrate(db, 0, 9); db.version = 9
            db.execSQL("INSERT INTO activities(id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps,active_ms) VALUES('v9',\'RUN\',1,2,1,1,1.0,0,0,1,1,1,1)")
        }
        val helper = RecoveredFitnessDatabase(context)
        val db = helper.readableDatabase
        assertEquals(SchemaMigrations.currentVersion, db.version)
        val names = mutableSetOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type IN ('table','index')", null).use { while (it.moveToNext()) names += it.getString(0) }
        listOf("sync_outbox", "sync_versions", "sync_state", "sync_outbox_due").forEach { assertTrue("missing $it", it in names) }
        assertTrue(ActivityStore(helper).loadActivity("v9") != null)
        // a delete tombstone must not depend on the activity row
        db.execSQL("PRAGMA foreign_keys=ON"); helper.writableDatabase.execSQL("INSERT INTO sync_outbox(activity_id,change_json,created_at) VALUES('gone','{}',1)")
        helper.close()
    }

    @Test
    fun `v12 adds RPE, manual flag and lap tables to a real version 11 database without touching its data`() {
        build { db ->
            SchemaMigrations.migrate(db, 0, 11); db.version = 11
            db.execSQL("INSERT INTO activities(id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps,active_ms) VALUES('v11','RIDE',1,2,1,1,1.0,0,0,1,1,1,1)")
            db.execSQL("INSERT INTO recording_sessions(id,state,type,started_at,paused_accumulated_ms,break_indices,updated_at) VALUES('live','RECORDING','RUN',5000,0,'[]',6000)")
        }
        val helper = RecoveredFitnessDatabase(context)
        val db = helper.readableDatabase
        assertEquals(SchemaMigrations.currentVersion, db.version)
        assertTrue(SchemaMigrations.currentVersion >= 12)
        val loaded = ActivityStore(helper).loadActivity("v11")!!
        assertEquals(null, loaded.summary.sessionRpe); assertEquals(false, loaded.summary.manual); assertEquals(emptyList<Any>(), loaded.laps)
        assertEquals("live", RecordingCheckpointStore(helper).load()?.sessionId)
        assertTrue(ActivityStore(helper).setSessionRpe("v11", 8))
        assertTrue(ActivityStore(helper).saveRecordingLap("live", com.recoveredfitness.core.domain.ActivityLap(1, 1000, 5.0)))
        db.rawQuery("PRAGMA foreign_key_check", null).use { assertEquals(0, it.count) }
        helper.close()
    }

    @Test
    fun `v15 preserves ambiguous documents from an actual older database without exposing them to an account`() {
        build { db ->
            SchemaMigrations.migrate(db, 0, 14); db.version = 14
            db.execSQL("INSERT INTO sync_state(scope,key,value) VALUES('a','doc_cursor','50')")
            db.execSQL("INSERT INTO goals(id,period,target_type,target_value,created_at) VALUES('weekly-distance','weekly','distance_m',30000.0,5)")
            db.execSQL("INSERT INTO athlete_profile(id,max_hr,updated_at) VALUES(1,188,7)")
            db.execSQL("INSERT INTO training_docs(kind,id,name,data,version,updated_at,deleted,dirty) VALUES('workout','w','Old','{}',3,1,0,0)")
        }
        val helper = RecoveredFitnessDatabase(context)
        assertEquals(SchemaMigrations.currentVersion, helper.readableDatabase.version)
        assertTrue(SchemaMigrations.currentVersion >= 15)
        assertEquals(null, GoalStore(helper).weeklyDistanceGoal())
        assertEquals(null, AthleteProfileStore(helper, owner = { "a" }).load().maxHeartRate)
        assertEquals(null, TrainingStore(helper, owner = { "a" }).version("workout", "w"))
        assertEquals(0, helper.readableDatabase.rawQuery("SELECT 1 FROM sync_state WHERE key='doc_cursor'", null).use { it.count })
        assertEquals(30_000.0, GoalStore(helper) { "legacy" }.weeklyDistanceGoal()!!.targetValue, 0.0)
        assertEquals(0 to true, GoalStore(helper) { "legacy" }.weeklyDistanceSync())
        assertEquals(188, AthleteProfileStore(helper, owner = { "legacy" }).load().maxHeartRate)
        assertEquals(0 to true, AthleteProfileStore(helper, owner = { "legacy" }).syncState())
        assertEquals("already clean documents stay clean", false, TrainingStore(helper, owner = { "legacy" }).isDirty("workout", "w"))
        helper.readableDatabase.rawQuery("PRAGMA foreign_key_check", null).use { assertEquals(0, it.count) }
        helper.close()
    }

    @Test
    fun `v14 scopes the sync bookkeeping of a real version 13 database without losing queued work`() {
        build { db ->
            SchemaMigrations.migrate(db, 0, 13); db.version = 13
            db.execSQL("INSERT INTO activities(id,type,started_at,ended_at,elapsed_ms,moving_ms,distance_m,elevation_gain_m,elevation_loss_m,average_speed_mps,average_moving_speed_mps,max_speed_mps) VALUES('a1','RUN',1,2,1,1,1.0,0,0,0,0,0)")
            db.execSQL("INSERT INTO sync_outbox(activity_id,change_json,attempts,next_attempt_at,last_error,state,created_at) VALUES('a1','{}',2,99,'offline','PENDING',5)")
            db.execSQL("INSERT INTO sync_outbox(activity_id,change_json,state,created_at) VALUES('a2','{}','FAILED',6)")
            db.execSQL("INSERT INTO sync_versions(activity_id,version) VALUES('a1',3)")
            db.execSQL("INSERT INTO sync_versions(activity_id,version) VALUES('gone',1)")
            db.execSQL("INSERT INTO sync_state(key,value) VALUES('pull_cursor','42')")
            db.execSQL("INSERT INTO sync_state(key,value) VALUES('doc_cursor','7')")
        }
        val helper = RecoveredFitnessDatabase(context)
        val db = helper.readableDatabase
        assertEquals(SchemaMigrations.currentVersion, db.version)
        assertTrue(SchemaMigrations.currentVersion >= 14)
        fun rows(sql: String): List<String> { val out = mutableListOf<String>(); db.rawQuery(sql, null).use { while (it.moveToNext()) out += (0 until it.columnCount).joinToString("|") { i -> it.getString(i) ?: "null" } }; return out }
        assertEquals(listOf("|a1|2|99|offline|PENDING", "|a2|0|0|null|FAILED"), rows("SELECT scope,activity_id,attempts,next_attempt_at,last_error,state FROM sync_outbox ORDER BY seq"))
        assertEquals(listOf("|a1|3", "|gone|1"), rows("SELECT scope,activity_id,version FROM sync_versions ORDER BY activity_id"))
        assertEquals(listOf("|pull_cursor|42"), rows("SELECT scope,key,value FROM sync_state ORDER BY key"))
        assertEquals("only activities that still exist become legacy members", listOf("|a1|LEGACY"), rows("SELECT scope,activity_id,origin FROM sync_membership"))
        db.execSQL("INSERT INTO sync_versions(scope,activity_id,version) VALUES('s2','a1',1)") // the same activity can be known to a second account
        assertEquals(2, rows("SELECT * FROM sync_versions WHERE activity_id='a1'").size)
        db.rawQuery("PRAGMA foreign_key_check", null).use { assertEquals(0, it.count) }
        helper.close()
    }

    @Test
    fun `legacy v1 checkpoint payload is imported as an in-progress session`() {
        build {
            HistoricalSchemas.create(it, 1)
            it.execSQL("INSERT INTO recording_checkpoint(id,state,payload,updated_at) VALUES(1,'RECORDING','{\"state\":\"RECORDING\",\"type\":\"RUN\",\"started\":1000,\"paused\":0,\"breaks\":[],\"points\":[{\"time\":2000,\"lat\":51.5,\"lon\":0.0},{\"time\":3000,\"lat\":51.5001,\"lon\":0.0}]}',4000)")
        }
        val helper = RecoveredFitnessDatabase(context)
        val restored = RecordingCheckpointStore(helper).load()!!
        assertEquals(2, restored.points.size)
        assertEquals(com.recoveredfitness.core.domain.ActivityType.RUN, restored.activityType)
        helper.close()
    }

    @Test
    fun `D-016 malformed legacy checkpoint is kept untouched and reported instead of swallowed`() {
        build {
            HistoricalSchemas.create(it, 1)
            it.execSQL("INSERT INTO recording_checkpoint(id,state,payload,updated_at) VALUES(1,'RECORDING','{not json',4000)")
        }
        val helper = RecoveredFitnessDatabase(context)
        val diagnostics = RecoveryDiagnosticsStore(helper).list()
        assertTrue(diagnostics.any { it.source == "legacy-checkpoint-import" })
        assertEquals(null, RecordingCheckpointStore(helper).load())
        helper.readableDatabase.rawQuery("SELECT payload FROM recording_checkpoint WHERE id=1", null).use { c ->
            assertTrue(c.moveToFirst()); assertEquals("{not json", c.getString(0))
        }
        helper.close()
    }

    @Test
    fun `a v1 checkpoint whose samples are half broken rolls the whole import back`() {
        build {
            HistoricalSchemas.create(it, 1)
            it.execSQL("INSERT INTO recording_checkpoint(id,state,payload,updated_at) VALUES(1,'RECORDING','{\"state\":\"RECORDING\",\"type\":\"RUN\",\"started\":1000,\"points\":[{\"time\":2000,\"lat\":51.5,\"lon\":0.0},{\"lat\":1}]}',4000)")
        }
        val helper = RecoveredFitnessDatabase(context)
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM recording_sessions", null).use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        assertTrue(RecoveryDiagnosticsStore(helper).list().any { it.source == "legacy-checkpoint-import" })
        helper.close()
    }
}
