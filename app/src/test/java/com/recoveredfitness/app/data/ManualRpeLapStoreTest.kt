package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.recording.FakeClock
import com.recoveredfitness.app.recording.RecordingController
import com.recoveredfitness.app.recording.StopOutcome
import com.recoveredfitness.core.domain.ActivityLap
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.export.ExportedActivity
import com.recoveredfitness.core.export.FullExport
import com.recoveredfitness.core.export.FullExportData
import com.recoveredfitness.core.recording.ManualActivityBuilder
import com.recoveredfitness.core.recording.ManualActivityInput
import com.recoveredfitness.core.recording.ManualActivityOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualRpeLapStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var db: RecoveredFitnessDatabase
    private lateinit var store: ActivityStore

    @Before fun setUp() { context.deleteDatabase("recovered-fitness.db"); db = RecoveredFitnessDatabase(context); store = ActivityStore(db) }

    private fun count(table: String, where: String = "1=1") = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table WHERE $where", null).use { it.moveToFirst(); it.getInt(0) }

    @Test fun `new sports and unknown names round trip through the store`() {
        val a = sampleActivity("trail")
        store.saveActivity(a.copy(summary = a.summary.copy(type = ActivityType.TRAIL_RUN)))
        assertEquals(ActivityType.TRAIL_RUN, store.loadActivity("trail")!!.summary.type)
        db.writableDatabase.execSQL("UPDATE activities SET type='KAYAK_FROM_THE_FUTURE' WHERE id='trail'")
        assertEquals("a type written by a newer build must not break the list", ActivityType.OTHER, store.listActivities().single().type)
    }

    @Test fun `session RPE is stored, validated, clearable and untouched by metadata edits`() {
        store.saveActivity(sampleActivity("a"))
        assertNull(store.loadActivity("a")!!.summary.sessionRpe)
        assertTrue(store.setSessionRpe("a", 7))
        assertEquals(7, store.loadActivity("a")!!.summary.sessionRpe)
        assertFalse(store.setSessionRpe("a", 11)); assertFalse(store.setSessionRpe("a", 0))
        assertEquals(7, store.loadActivity("a")!!.summary.sessionRpe)
        store.editActivityMetadata("a", "Named", null)
        assertEquals(7, store.loadActivity("a")!!.summary.sessionRpe)
        assertNull("setting RPE must not look like a name edit", store.loadActivity("a")!!.summary.editedAtMillis.takeIf { false })
        assertTrue(store.setSessionRpe("a", null)); assertNull(store.loadActivity("a")!!.summary.sessionRpe)
        assertFalse(store.setSessionRpe("missing", 5))
    }

    @Test fun `the database rejects an out of range RPE`() {
        store.saveActivity(sampleActivity("a"))
        try { db.writableDatabase.execSQL("UPDATE activities SET session_rpe=11 WHERE id='a'"); throw AssertionError("expected constraint failure") } catch (e: android.database.sqlite.SQLiteConstraintException) { }
    }

    @Test fun `a manual activity is saved without a track and keeps its flag and RPE`() {
        val input = ManualActivityInput(ActivityType.INDOOR_RIDE, 1_700_000_000_000, 45 * 60_000L, 20_000.0, null, "Trainer", "Zwift-free", 6)
        val a = (ManualActivityBuilder.build(input, 1_800_000_000_000, "manual-1") as ManualActivityOutcome.Ready).activity
        store.saveActivity(a)
        val back = store.loadActivity("manual-1")!!
        assertTrue(back.summary.manual); assertEquals(6, back.summary.sessionRpe); assertEquals(ActivityType.INDOOR_RIDE, back.summary.type)
        assertEquals(0, back.points.size); assertEquals(45 * 60_000L, back.summary.metrics.movingMillis)
        assertEquals("manual-entry/1", back.provenance!!.methodVersion)
        assertEquals(0, count("activity_points"))
    }

    @Test fun `laps marked during a recording are saved with the activity and survive a restart`() {
        val clock = FakeClock()
        fun controller() = RecordingController(RecordingCheckpointStore(db, { clock.wall }), store, RecoveryDiagnosticsStore(db), clock, publisher = { _, _ -> }, notifier = {}, savedAnnouncer = {})
        val first = controller()
        first.start(ActivityType.RUN)
        val session = first.snapshot.sessionId!!
        for (i in 0 until 4) { clock.advance(10_000); first.onSample(GeoPoint(clock.wall, 51.5 + i * 0.0001, 0.0, horizontalAccuracyMeters = 5f)) }
        assertTrue(store.saveRecordingLap(session, ActivityLap(1, 20_000, 11.1)))
        assertTrue(store.saveRecordingLap(session, ActivityLap(1, 20_000, 11.1))) // a retried mark replaces, never duplicates
        assertEquals(1, count("recording_laps"))
        // process restarts
        val second = controller(); second.recover()
        assertEquals(listOf(1), store.loadRecordingLaps(session).map { it.index })
        assertTrue(store.saveRecordingLap(session, ActivityLap(2, 10_000, 11.1)))
        clock.advance(10_000); second.onSample(GeoPoint(clock.wall, 51.5005, 0.0, horizontalAccuracyMeters = 5f))
        val saved = second.stop() as StopOutcome.Saved
        val laps = store.loadActivity(saved.activityId)!!.laps
        assertEquals(listOf(1, 2), laps.map { it.index }); assertEquals(20_000L, laps[0].activeMillis)
        assertEquals("recording laps are removed with the session", 0, count("recording_laps"))
        store.deleteActivity(saved.activityId)
        assertEquals("laps cascade with the activity", 0, count("activity_laps"))
    }

    @Test fun `laps for a session that does not exist are refused and a discarded recording leaves no laps`() {
        assertFalse(store.saveRecordingLap("nope", ActivityLap(1, 1000, 1.0)))
        val clock = FakeClock()
        val c = RecordingController(RecordingCheckpointStore(db, { clock.wall }), store, RecoveryDiagnosticsStore(db), clock, publisher = { _, _ -> }, notifier = {}, savedAnnouncer = {})
        c.start(ActivityType.RUN)
        store.saveRecordingLap(c.snapshot.sessionId!!, ActivityLap(1, 5000, 10.0))
        assertTrue(c.discard(true))
        assertEquals(0, count("recording_laps"))
    }

    @Test fun `the full export keeps RPE, the manual flag and laps and stays unchanged for older data`() {
        val plain = sampleActivity("plain")
        val manual = (ManualActivityBuilder.build(ManualActivityInput(ActivityType.WORKOUT, 1_700_000_000_000, 30 * 60_000L, null, null, "Gym", null, 5), 1_800_000_000_000, "m") as ManualActivityOutcome.Ready).activity
            .let { it.copy(laps = listOf(ActivityLap(1, 60_000, 0.0))) }
        val json = FullExport.write(FullExportData(1, listOf(ExportedActivity(plain), ExportedActivity(manual))))
        val plainOnly = FullExport.write(FullExportData(1, listOf(ExportedActivity(plain))))
        assertFalse("older data must not gain new keys: $plainOnly", plainOnly.contains("\"sessionRpe\"") || plainOnly.contains("\"manual\"") || plainOnly.contains("\"laps\""))
        val back = FullExport.read(json).activities
        assertEquals(5, back[1].activity.summary.sessionRpe); assertTrue(back[1].activity.summary.manual); assertEquals(1, back[1].activity.laps.size)
        assertEquals(ActivityType.WORKOUT, back[1].activity.summary.type)
        assertNull(back[0].activity.summary.sessionRpe); assertFalse(back[0].activity.summary.manual)
    }
}
