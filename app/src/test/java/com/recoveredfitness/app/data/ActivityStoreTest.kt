package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `editing metadata preserves original observations and activity identity`() {
        val database = RecoveredFitnessDatabase(context)
        val store = ActivityStore(database)
        val metrics = ActivityMetrics(10_000, 9_000, 1_000.0, 5.0, 2.0, 0.1, 0.11, 1.0, 9_000)
        val activity = RecordedActivity(
            ActivitySummary("activity-a", ActivityType.RUN, 1_000, 11_000, metrics, emptyList()),
            listOf(GeoPoint(1_000, 51.5, 0.0), GeoPoint(11_000, 51.5001, 0.0))
        )
        store.saveActivity(activity)
        assertTrue(store.editActivityMetadata("activity-a", "Morning run", "felt steady", 99_000))
        val loaded = store.loadActivity("activity-a")!!
        assertEquals("Morning run", loaded.summary.name)
        assertEquals("felt steady", loaded.summary.notes)
        assertEquals(99_000L, loaded.summary.editedAtMillis)
        assertEquals(activity.points, loaded.points)
        database.close()
    }

    @Test
    fun `saving same finalized activity twice is idempotent`() {
        val database = RecoveredFitnessDatabase(context)
        val store = ActivityStore(database)
        val metrics = ActivityMetrics(10_000, 10_000, 1_000.0, 0.0, 0.0, 0.1, 0.1, 1.0, 10_000)
        val activity = RecordedActivity(ActivitySummary("same-id", ActivityType.RUN, 0, 10_000, metrics, emptyList()), listOf(GeoPoint(0, 51.5, 0.0), GeoPoint(10_000, 51.5001, 0.0)))
        store.saveActivity(activity)
        store.saveActivity(activity)
        assertEquals(1, store.listActivities().count { it.id == "same-id" })
        assertEquals(2, store.loadActivity("same-id")!!.points.size)
        database.close()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun cleanDatabase() { context.deleteDatabase("recovered-fitness.db") }

    @Test
    fun `legacy version one database migrates to current schema without destructive failure`() {
        val file = context.getDatabasePath("recovered-fitness.db")
        file.parentFile?.mkdirs()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE activities(id TEXT PRIMARY KEY NOT NULL, type TEXT NOT NULL, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, elapsed_ms INTEGER NOT NULL, moving_ms INTEGER NOT NULL, distance_m REAL NOT NULL, elevation_gain_m REAL NOT NULL, elevation_loss_m REAL NOT NULL, average_speed_mps REAL NOT NULL, average_moving_speed_mps REAL NOT NULL, max_speed_mps REAL NOT NULL)")
            db.execSQL("CREATE TABLE activity_points(activity_id TEXT NOT NULL, sequence INTEGER NOT NULL, timestamp_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, altitude_m REAL, accuracy_m REAL, speed_mps REAL, PRIMARY KEY(activity_id, sequence), FOREIGN KEY(activity_id) REFERENCES activities(id) ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE recording_checkpoint(id INTEGER PRIMARY KEY CHECK(id = 1), state TEXT NOT NULL, payload TEXT NOT NULL, updated_at INTEGER NOT NULL)")
            db.version = 1
        }
        val helper = RecoveredFitnessDatabase(context)
        val names = mutableSetOf<String>()
        helper.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            while (c.moveToNext()) names += c.getString(0)
        }
        org.junit.Assert.assertTrue(names.contains("recording_sessions"))
        org.junit.Assert.assertTrue(names.contains("recording_samples"))
        org.junit.Assert.assertTrue(names.contains("sensor_samples"))
        org.junit.Assert.assertTrue(names.contains("integration_exports"))
        helper.close()
    }
}
