package com.recoveredfitness.app.data

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrainingStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var db: RecoveredFitnessDatabase
    private var clock = 1_000L
    private lateinit var store: TrainingStore
    private val workout = Workout("w1", "Threshold 3x8", ActivityType.RIDE, listOf(
        WorkoutBlock(1, listOf(WorkoutStep(StepKind.WARMUP, durationSeconds = 600))),
        WorkoutBlock(3, listOf(WorkoutStep(StepKind.WORK, durationSeconds = 480, targetKind = TargetKind.POWER_WATTS, targetLow = 250.0, targetHigh = 270.0), WorkoutStep(StepKind.RECOVERY, distanceMeters = 1000.0)))), "notes")

    @Before fun setUp() { context.deleteDatabase("recovered-fitness.db"); db = RecoveredFitnessDatabase(context); store = TrainingStore(db) { clock++ } }
    @After fun tearDown() { db.close() }

    @Test fun `v11 creates the training tables on a version 10 database and keeps existing data`() {
        db.close(); context.deleteDatabase("recovered-fitness.db")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("recovered-fitness.db").also { it.parentFile?.mkdirs() }, null).use { raw ->
            SchemaMigrations.migrate(raw, 0, 10); raw.version = 10
            raw.execSQL("INSERT INTO goals(id,period,target_type,target_value,created_at) VALUES('weekly-distance','weekly','distance_m',1000,1)")
        }
        db = RecoveredFitnessDatabase(context)
        val names = mutableSetOf<String>()
        db.readableDatabase.rawQuery("SELECT name FROM sqlite_master", null).use { while (it.moveToNext()) names += it.getString(0) }
        assertTrue(names.containsAll(listOf("training_docs", "athlete_profile", "training_docs_dirty")))
        assertEquals(1000.0, GoalStore(db) { "legacy" }.weeklyDistanceGoal()!!.targetValue, 0.0)
        assertEquals(SchemaMigrations.currentVersion, db.readableDatabase.version)
    }

    @Test fun `workouts and plans round trip through their documents`() {
        TrainingStore(db).saveWorkout(workout)
        val plan = TrainingPlan("p1", "Base block", listOf(PlanEntry("e1", LocalDate.of(2025, 3, 3), "w1")), LocalDate.of(2025, 3, 3))
        store.savePlan(plan)
        assertEquals(workout, store.workouts().single())
        assertEquals(plan, store.plans().single())
    }

    @Test fun `edits mark documents dirty and acknowledgement clears them`() {
        store.saveWorkout(workout)
        assertEquals(1, store.pending().size)
        store.markSynced("workout", "w1", 1)
        assertTrue(store.pending().isEmpty())
        store.saveWorkout(workout.copy(name = "Renamed"))
        val p = store.pending().single()
        assertEquals("Renamed", p.name); assertEquals(1, p.serverVersion)
    }

    @Test fun `deleting a synced document leaves a tombstone and an unsynced one disappears`() {
        store.saveWorkout(workout); store.markSynced("workout", "w1", 3)
        store.saveWorkout(workout.copy(id = "w2", name = "Local only"))
        store.deleteWorkout("w1"); store.deleteWorkout("w2")
        assertTrue(store.workouts().isEmpty())
        val tomb = store.pending().single()
        assertTrue(tomb.deleted); assertEquals("w1", tomb.id); assertEquals(3, tomb.serverVersion)
        store.markSynced("workout", "w1", 4, sentDeleted = true)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun `athlete profile saves and validates`() {
        val profiles = AthleteProfileStore(db)
        assertEquals(AthleteProfile(), profiles.load())
        val p = AthleteProfile(190, 50, 250, 300, "FEMALE", 1990)
        assertNull(p.validate(2025)); profiles.save(p)
        assertEquals(p, profiles.load())
        assertNotNull(AthleteProfile(maxHeartRate = 90).validate(2025))
        assertNotNull(AthleteProfile(maxHeartRate = 150, restingHeartRate = 150).validate(2025))
        assertNotNull(AthleteProfile(ftpWatts = 5).validate(2025))
        assertNotNull(AthleteProfile(sex = "X").validate(2025))
        assertNotNull(AthleteProfile(birthYear = 1800).validate(2025))
        profiles.save(AthleteProfile(maxHeartRate = 180)); assertNull(profiles.load().restingHeartRate)
    }
}
