package com.recoveredfitness.app.recording

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CueKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.LiveValues
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import com.recoveredfitness.core.recording.RecordingState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutRecoveryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val noSensors = LiveValues(null, null, null)
    private val workout = Workout("w", "Repeats", ActivityType.RUN, listOf(WorkoutBlock(2, listOf(
        WorkoutStep(StepKind.WORK, durationSeconds = 10),
        WorkoutStep(StepKind.RECOVERY, distanceMeters = 5.0)
    ))))

    private fun controller(db: RecoveredFitnessDatabase, clock: FakeClock) =
        RecordingController(RecordingCheckpointStore(db), ActivityStore(db), RecoveryDiagnosticsStore(db), clock,
            publisher = { _, _ -> }, notifier = {})

    @Test fun restoresRepeatedMixedStepsAndCompletionWithoutReplayingCues() {
        val name = "mixed-workout.db"
        context.deleteDatabase(name)
        val clock = FakeClock(1_700_000_000_000, 1_000, "boot")
        RecoveredFitnessDatabase(context, name).use { db ->
            val recorder = controller(db, clock)
            assertTrue(recorder.start(ActivityType.RUN, RecordingWorkout(workout, "scope")))
            assertNull(recorder.updateWorkout(noSensors)!!.cue)
            clock.advance(10_000)
            val first = recorder.updateWorkout(noSensors)!!
            assertEquals(CueKind.STEP_CHANGED, first.cue?.kind)
            assertEquals(1, first.live.guidance.stepIndex)
            assertTrue(recorder.pause(PauseType.MANUAL))
        }
        clock.advance(600_000)
        RecoveredFitnessDatabase(context, name).use { db ->
            val recorder = controller(db, clock)
            recorder.recover()
            val paused = recorder.updateWorkout(noSensors)!!
            assertEquals(RecordingState.PAUSED, recorder.snapshot.state)
            assertEquals(PauseType.MANUAL, recorder.snapshot.pauses.last().type)
            assertEquals(1, paused.live.guidance.stepIndex)
            assertEquals(5.0, paused.live.guidance.remainingMeters!!, 0.0)
            assertNull(paused.cue)
            assertTrue(recorder.resume())
            for (offset in listOf(0.0, 0.00007)) {
                clock.advance(3_000)
                assertTrue(recorder.onSample(GeoPoint(clock.wall, 51.0 + offset, 0.0)))
            }
            assertEquals(2, recorder.updateWorkout(noSensors)!!.live.guidance.stepIndex)
            clock.advance(10_000)
            assertEquals(3, recorder.updateWorkout(noSensors)!!.live.guidance.stepIndex)
            clock.advance(3_000)
            recorder.onSample(GeoPoint(clock.wall, 51.00014, 0.0))
            assertEquals(CueKind.WORKOUT_COMPLETE, recorder.updateWorkout(noSensors)!!.cue?.kind)
        }
        RecoveredFitnessDatabase(context, name).use { db ->
            val recorder = controller(db, clock)
            recorder.recover()
            val finished = recorder.updateWorkout(noSensors)!!
            assertEquals("scope", finished.live.owner)
            assertTrue(finished.live.guidance.finished)
            assertNull(finished.cue)
            assertTrue(recorder.discard(true))
            assertEquals(0, db.readableDatabase.rawQuery("SELECT 1 FROM recording_workout", null).use { it.count })
        }
    }

    @Test fun failedCueCheckpointLeavesIntervalUnclaimedAndRetryAdvancesExactlyOnce() {
        val name = "workout-fault.db"
        context.deleteDatabase(name)
        val clock = FakeClock(1_700_000_000_000, 1_000, "boot")
        RecoveredFitnessDatabase(context, name).use { db ->
            val recorder = controller(db, clock)
            recorder.start(ActivityType.RUN, RecordingWorkout(workout, ""))
            assertNull(recorder.updateWorkout(noSensors)?.cue)
            clock.advance(10_000)
            db.writableDatabase.execSQL("CREATE TRIGGER fail_progress BEFORE UPDATE ON recording_workout BEGIN SELECT RAISE(ABORT,'test fault'); END")
            assertTrue(runCatching { recorder.updateWorkout(noSensors) }.isFailure)
            val stored = RecordingCheckpointStore(db).load()!!
            assertEquals(1_000L, stored.anchorMonotonicMillis)
            assertEquals(0, RecordingCheckpointStore(db).loadWorkout(stored.sessionId!!)!!.progress.stepIndex)
            db.writableDatabase.execSQL("DROP TRIGGER fail_progress")
            assertEquals(CueKind.STEP_CHANGED, recorder.updateWorkout(noSensors)!!.cue?.kind)
            assertNull(recorder.updateWorkout(noSensors)!!.cue)
        }
    }

    @Test fun aFailedSampleCannotAdvanceADistanceIntervalBeforeOrAfterRecovery() {
        val name = "workout-sample-fault.db"
        context.deleteDatabase(name)
        val clock = FakeClock(1_700_000_000_000, 1_000, "boot")
        RecoveredFitnessDatabase(context, name).use { db ->
            val recorder = controller(db, clock)
            recorder.start(ActivityType.RUN, RecordingWorkout(workout, ""))
            clock.advance(10_000)
            assertEquals(1, recorder.updateWorkout(noSensors)!!.live.guidance.stepIndex)
            assertTrue(recorder.onSample(GeoPoint(clock.wall, 51.0, 0.0)))
            clock.advance(3_000)
            db.writableDatabase.execSQL("CREATE TRIGGER fail_sample BEFORE INSERT ON recording_samples BEGIN SELECT RAISE(ABORT,'test fault'); END")
            assertFalse(recorder.onSample(GeoPoint(clock.wall, 51.00007, 0.0)))
            assertEquals(5.0, recorder.updateWorkout(noSensors)!!.live.guidance.remainingMeters!!, 0.0)
            db.writableDatabase.execSQL("DROP TRIGGER fail_sample")
            val restored = controller(db, clock)
            restored.recover()
            assertEquals(1, restored.snapshot.points.size)
            assertEquals(5.0, restored.updateWorkout(noSensors)!!.live.guidance.remainingMeters!!, 0.0)
        }
    }
}
