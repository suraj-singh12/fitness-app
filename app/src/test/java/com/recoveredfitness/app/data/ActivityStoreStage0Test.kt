package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.Split
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityStoreStage0Test {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    private fun count(db: RecoveredFitnessDatabase, table: String, where: String = "1=1"): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table WHERE $where", null).use { it.moveToFirst(); it.getInt(0) }

    private fun richActivity(id: String) = sampleActivity(id).let { a ->
        a.copy(
            summary = a.summary.copy(splits = listOf(Split(1, 1000.0, 300_000, 3.3, true), Split(2, 100.0, 30_000, 3.3, false))),
            timing = ActivityTiming(
                listOf(RecordingSegment(0, 1_000, 10, 5_000, 4_000), RecordingSegment(1, 8_000, 40, 11_000, 3_000)),
                listOf(PauseInterval(0, PauseType.MANUAL, 5_000, 20, 8_000, 3_000)),
                listOf(Discontinuity(9_000, DiscontinuityKind.PROCESS_RESTART, 500, "process restarted"))
            ),
            provenance = CalculationProvenance("activity-calc/2", mapOf("splitDistanceMeters" to "1000.0"), "abc123")
        )
    }

    @Test
    fun `D-006 splits segments typed pauses discontinuities and provenance round trip`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        store.saveActivity(richActivity("rich"))
        val loaded = store.loadActivity("rich")!!
        assertEquals(2, loaded.summary.splits.size)
        assertEquals(false, loaded.summary.splits[1].complete)
        assertEquals(listOf(4_000L, 3_000L), loaded.timing.segments.map { it.activeMillis })
        assertEquals(PauseType.MANUAL, loaded.timing.pauses.single().type)
        assertEquals(DiscontinuityKind.PROCESS_RESTART, loaded.timing.discontinuities.single().kind)
        assertEquals("abc123", loaded.provenance!!.inputHash)
        assertEquals("1000.0", loaded.provenance!!.parameters["splitDistanceMeters"])
        assertEquals(9_500L, loaded.summary.metrics.activeMillis)
        db.close()
    }

    @Test
    fun `original samples stay immutable when the same activity is saved again with different derived data`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        store.saveActivity(sampleActivity("imm"))
        val tampered = sampleActivity("imm").let { it.copy(points = it.points.map { p -> p.copy(latitudeDegrees = 10.0) }) }
        store.saveActivity(tampered)
        assertEquals(51.5, store.loadActivity("imm")!!.points[0].latitudeDegrees, 0.0)
        assertEquals(2, count(db, "activity_points"))
        db.close()
    }

    @Test
    fun `D-003 deleting an activity removes points splits timing provenance sensor samples and export markers`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        store.saveActivity(richActivity("gone"))
        store.saveActivity(richActivity("stays"))
        listOf("gone", "stays").forEach {
            SensorSampleStore(db).saveHeartRate(2_000, 140, it)
            IntegrationExportStore(db).markExported(it, "health_connect")
        }
        store.deleteActivity("gone")
        listOf("activity_points", "activity_splits", "activity_segments", "activity_pause_intervals", "activity_discontinuities", "activity_provenance").forEach {
            assertEquals("$it for deleted", 0, count(db, it, "activity_id='gone'"))
            assertTrue("$it for kept activity survives", count(db, it, "activity_id='stays'") > 0)
        }
        assertEquals(0, count(db, "sensor_samples", "recording_session_id='gone'"))
        assertEquals(1, count(db, "sensor_samples", "recording_session_id='stays'"))
        assertEquals(0, count(db, "integration_exports", "activity_id='gone'"))
        assertEquals(1, count(db, "integration_exports", "activity_id='stays'"))
        db.close()
    }

    @Test
    fun `bulk delete is one transaction`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        listOf("a", "b", "c").forEach { store.saveActivity(sampleActivity(it, started = it[0].code * 1000L)) }
        store.deleteActivities(listOf("a", "b"))
        assertEquals(listOf("c"), store.listActivities().map { it.id })
        db.close()
    }

    @Test
    fun `D-004 activity list query is served by an index and returns summaries without payload`() {
        val db = RecoveredFitnessDatabase(context)
        val plan = mutableListOf<String>()
        db.readableDatabase.rawQuery("EXPLAIN QUERY PLAN SELECT id FROM activities ORDER BY started_at DESC", null).use { while (it.moveToNext()) plan += it.getString(3) }
        assertTrue("plan: $plan", plan.any { it.contains("activities_started_at") })
        assertTrue("no temp sort: $plan", plan.none { it.contains("TEMP B-TREE") })
        val store = ActivityStore(db)
        store.saveActivity(richActivity("x"))
        assertTrue(store.listActivities().single().splits.isEmpty())
        db.close()
    }

    @Test
    fun `loadActivity reads one row instead of listing every summary`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        (1..30).forEach { store.saveActivity(sampleActivity("id-$it", started = it * 100_000L)) }
        assertEquals("id-17", store.loadActivity("id-17")!!.summary.id)
        assertNull(store.loadActivity("missing"))
        db.close()
    }

    @Test
    fun `D-017 fault before commit leaves no partial activity and keeps the recording so finalization can be retried`() {
        val db = RecoveredFitnessDatabase(context)
        val checkpoints = RecordingCheckpointStore(db)
        val snapshot = com.recoveredfitness.core.recording.RecordingSnapshot(com.recoveredfitness.core.recording.RecordingState.RECORDING, com.recoveredfitness.core.domain.ActivityType.RUN, 1_000, sessionId = "fin", points = sampleActivity("fin").points)
        checkpoints.save(snapshot)
        val store = ActivityStore(db)
        try {
            store.finalizeRecording(richActivity("fin"), "fin") { throw IllegalStateException("injected fault") }
            fail("fault must propagate")
        } catch (e: IllegalStateException) { assertEquals("injected fault", e.message) }
        assertNull(store.loadActivity("fin"))
        assertEquals(0, count(db, "activity_points"))
        assertEquals(0, count(db, "activity_splits"))
        assertEquals(1, count(db, "recording_sessions", "id='fin'"))
        store.finalizeRecording(richActivity("fin"), "fin")
        store.finalizeRecording(richActivity("fin"), "fin")
        assertNotNull(store.loadActivity("fin"))
        assertEquals(1, count(db, "activities", "id='fin'"))
        assertEquals(2, count(db, "activity_points"))
        assertEquals(0, count(db, "recording_sessions"))
        db.close()
    }

    @Test
    fun `D-017 fault in the middle of child inserts rolls back the activity row`() {
        val db = RecoveredFitnessDatabase(context)
        val store = ActivityStore(db)
        val broken = richActivity("mid").let { it.copy(summary = it.summary.copy(splits = listOf(Split(1, 1.0, 1, 1.0), Split(1, 2.0, 2, 1.0)))) }
        try { store.saveActivity(broken); fail("duplicate split index must fail") } catch (_: android.database.sqlite.SQLiteException) {}
        assertEquals(0, count(db, "activities"))
        assertEquals(0, count(db, "activity_points"))
        db.close()
    }

    @Test
    fun `finalization never loses an in-progress recording when the activity insert fails`() {
        val db = RecoveredFitnessDatabase(context)
        val checkpoints = RecordingCheckpointStore(db)
        checkpoints.save(com.recoveredfitness.core.recording.RecordingSnapshot(com.recoveredfitness.core.recording.RecordingState.RECORDING, com.recoveredfitness.core.domain.ActivityType.RUN, 1_000, sessionId = "keep"))
        val broken = richActivity("keep").let { it.copy(summary = it.summary.copy(splits = listOf(Split(1, 1.0, 1, 1.0), Split(1, 2.0, 2, 1.0)))) }
        try { ActivityStore(db).finalizeRecording(broken, "keep"); fail() } catch (_: android.database.sqlite.SQLiteException) {}
        assertEquals(1, count(db, "recording_sessions", "id='keep'"))
        db.close()
    }
}
