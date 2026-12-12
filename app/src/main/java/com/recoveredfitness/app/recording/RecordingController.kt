package com.recoveredfitness.app.recording

import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.app.data.RecoveryResult
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.LiveValues
import com.recoveredfitness.core.domain.WorkoutCueProgress
import com.recoveredfitness.core.recording.FinalizeOutcome
import com.recoveredfitness.core.recording.Lap
import com.recoveredfitness.core.recording.LapRecorder
import com.recoveredfitness.core.recording.RecordingEvent
import com.recoveredfitness.core.recording.RecordingFinalizer
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import com.recoveredfitness.core.recording.RecordingStateMachine
import com.recoveredfitness.core.recording.toActivityLap

sealed interface StopOutcome {
    data class Saved(val activityId: String) : StopOutcome
    /** Nothing was saved and the user has been told why. */
    data class NotSaved(val reason: String) : StopOutcome
    /** Persistence failed; the recording is still intact and stop can be retried. */
    data class Failed(val error: Throwable) : StopOutcome
    data object NeedsLocations : StopOutcome
}

/**
 * Owns the state machine and its durable checkpoint. RecordingService only forwards Android callbacks to it,
 * so all lifecycle rules (paused samples, recovery, finalization, discard) are testable on the JVM with a synthetic clock.
 *
 * Every state-changing entry point is synchronized. RecordingService calls them only from [RecordingWorker]'s single persistence thread (OI-148),
 * so every checkpoint write, the finalization transaction and recovery stay off the main thread and the lock is uncontended. It stays so a sample
 * can never slip in between the staged snapshot that [stop] finalizes and the moment the machine is replaced, which would write a sample to the
 * checkpoint that the saved activity lacks. These methods block on SQLite: never call them from the main thread.
 */
class RecordingController(
    private val checkpointStore: RecordingCheckpointStore,
    private val activityStore: ActivityStore,
    private val diagnostics: RecoveryDiagnosticsStore,
    private val clock: RecordingClock,
    private val publisher: (RecordingSnapshot, LiveRecording) -> Unit = { s, l -> RecordingStateCenter.publish(s, l) },
    private val notifier: (String) -> Unit = { RecordingStateCenter.postNotice(it) },
    private val beforeFinalizeCommit: () -> Unit = {},
    private val onActivitySaved: (String) -> Unit = {},
    private val savedAnnouncer: (String) -> Unit = { RecordingStateCenter.announceSaved(it) }
) {
    @Volatile private var machine = RecordingStateMachine()
    private var workout: WorkoutCheckpoint? = null
    private val lapRecorder = LapRecorder()
    internal val hasWorkout: Boolean get() = workout != null
    val snapshot: RecordingSnapshot get() = machine.snapshot
    fun accepts(point: GeoPoint) = machine.accepts(point)
    val isActive: Boolean get() = snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED

    /** Loads an interrupted recording, records the interruption with a discontinuity marker and persists that marker. */
    @Synchronized
    fun recover(): RecoveryResult {
        if (isActive) return RecoveryResult.Recovered(snapshot)
        val result = checkpointStore.recover()
        when (result) {
            RecoveryResult.None -> {}
            is RecoveryResult.Recovered -> {
                val restored = RecordingStateMachine(result.snapshot)
                restored.transition(RecordingEvent.Restore(clock.wallMillis(), clock.monotonicMillis(), clock.bootId()))
                val savedWorkout = runCatching { checkpointStore.loadWorkout(result.snapshot.sessionId!!) }.getOrElse {
                    diagnostics.record("workout-recovery", result.snapshot.sessionId, "workout checkpoint could not be read")
                    notifier("Workout guidance could not be restored. The recording is still available.")
                    null
                }
                // Fresh sensor observations must establish any unfinished target warning after a restart.
                workout = savedWorkout?.copy(cues = savedWorkout.cues.copy(outSince = null))
                checkpointStore.save(restored.snapshot)
                machine = restored
                val savedLaps = activityStore.loadRecordingLaps(checkNotNull(snapshot.sessionId))
                var start = 0L
                lapRecorder.restore(savedLaps.map { lap -> Lap(lap.index, start, lap.activeMillis, lap.distanceMeters).also { start += lap.activeMillis } })
                RecordingStateCenter.publishLaps(savedLaps)
                publish()
            }
            is RecoveryResult.Failed -> notifier("An interrupted recording could not be restored and was set aside for inspection: ${result.reason}")
        }
        return if (result is RecoveryResult.Recovered) RecoveryResult.Recovered(snapshot) else result
    }

    @Synchronized
    fun start(type: ActivityType, guided: RecordingWorkout? = null): Boolean {
        if (isActive) return false
        val next = RecordingStateMachine()
        next.transition(RecordingEvent.Start(type, clock.wallMillis(), clock.monotonicMillis(), clock.bootId()))
        require(guided == null || guided.workout.sport == type)
        val initial = guided?.let { WorkoutCheckpoint(it, cues = WorkoutCueProgress(lastStepIndex = 0)) }
        if (initial == null) checkpointStore.save(next.snapshot) else checkpointStore.start(next.snapshot, initial)
        machine = next
        lapRecorder.reset()
        RecordingStateCenter.publishLaps(emptyList())
        workout = initial
        publish()
        return true
    }

    @Synchronized
    internal fun updateWorkout(live: LiveValues): WorkoutUpdate? {
        val previous = workout ?: return null
        if (!isActive) return null
        val now = clock.monotonicMillis()
        val advancing = snapshot.state == RecordingState.RECORDING
        val result = previous.evaluate(snapshot.activeMillisAt(now) / 1_000.0, machine.liveMetrics().distanceMeters, advancing, live)
        if (advancing) {
            // Persist before emitting. A crash between commit and playback can omit a cue, but cannot repeat it.
            val anchored = snapshot.copy(anchorAtMillis = clock.wallMillis(), anchorMonotonicMillis = now)
            checkpointStore.saveWorkoutProgress(anchored, result.checkpoint)
            workout = result.checkpoint
        }
        return result
    }

    @Synchronized
    fun pause(type: com.recoveredfitness.core.domain.PauseType = com.recoveredfitness.core.domain.PauseType.MANUAL): Boolean =
        guarded(RecordingState.RECORDING) { machine.transition(RecordingEvent.Pause(clock.wallMillis(), clock.monotonicMillis(), type)) }
    @Synchronized
    fun resume(): Boolean = guarded(RecordingState.PAUSED) { machine.transition(RecordingEvent.Resume(clock.wallMillis(), clock.monotonicMillis())) }

    private fun guarded(required: RecordingState, block: () -> Unit): Boolean {
        if (snapshot.state != required) return false
        val before = snapshot
        block()
        try {
            checkpointStore.save(machine.snapshot)
        } catch (e: Exception) {
            machine = RecordingStateMachine(before)
            throw e
        }
        publish()
        return true
    }

    /** Returns true when the sample was accepted into the recording and made durable. Samples while paused or idle are dropped. */
    @Synchronized
    fun onSample(point: GeoPoint): Boolean {
        if (snapshot.state != RecordingState.RECORDING) return false
        val before = snapshot
        machine.transition(RecordingEvent.Sample(point, clock.monotonicMillis(), clock.wallMillis()))
        val durable = try {
            checkpointStore.appendSample(machine.snapshot, machine.snapshot.points.last())
        } catch (e: Exception) {
            notifier("A location sample could not be saved: ${e.message}")
            false
        }
        // A guided workout's distance and step origins must be reproducible from the saved track.
        if (!durable && workout != null) machine = RecordingStateMachine(before)
        publish()
        return durable
    }

    /** Lap boundaries are read and committed on the same worker as finalization. */
    @Synchronized
    fun markLap(): Boolean {
        val id = snapshot.sessionId ?: return false
        if (snapshot.state != RecordingState.RECORDING) return false
        val before = lapRecorder.laps.toList()
        val lap = lapRecorder.mark(snapshot.activeMillisAt(clock.monotonicMillis()), machine.liveMetrics().distanceMeters) ?: return false
        try {
            check(activityStore.saveRecordingLap(id, lap.toActivityLap())) { "The recording is no longer available for this lap" }
        } catch (error: Exception) {
            lapRecorder.restore(before)
            throw error
        }
        RecordingStateCenter.publishLaps(lapRecorder.laps.map { it.toActivityLap() })
        return true
    }

    /** Stops, calculates and persists in one transaction. Failure leaves the recording intact. */
    @Synchronized
    fun stop(keepWithoutEnoughLocations: Boolean = false): StopOutcome {
        if (!isActive) return StopOutcome.NotSaved("no active recording")
        val before = machine
        val beforeSnapshot = machine.snapshot
        val staged = RecordingStateMachine(beforeSnapshot)
        staged.transition(RecordingEvent.Stop(clock.wallMillis(), clock.monotonicMillis()))
        return when (val outcome = RecordingFinalizer.finalize(staged.snapshot)) {
            is FinalizeOutcome.Insufficient -> {
                if (keepWithoutEnoughLocations) return StopOutcome.NeedsLocations
                val reason = "Recording not saved: ${outcome.reason}."
                try {
                    checkpointStore.discard(beforeSnapshot.sessionId!!)
                    diagnostics.record("finalize", beforeSnapshot.sessionId, outcome.reason)
                } catch (e: Exception) {
                    return StopOutcome.Failed(e)
                }
                machine = staged
                workout = null
                notifier(reason)
                publish()
                StopOutcome.NotSaved(outcome.reason)
            }
            is FinalizeOutcome.Ready -> try {
                activityStore.finalizeRecording(outcome.activity, beforeSnapshot.sessionId!!, beforeFinalizeCommit)
                machine = staged
                workout = null
                publish()
                savedAnnouncer(outcome.activity.summary.id)
                runCatching { onActivitySaved(outcome.activity.summary.id) } // sync queuing must never undo a saved activity
                StopOutcome.Saved(outcome.activity.summary.id)
            } catch (e: Exception) {
                machine = before
                notifier("Saving the recording failed and it was kept so you can try again: ${e.message}")
                StopOutcome.Failed(e)
            }
        }
    }

    /** Discarding loses data, so the caller must pass the user's explicit confirmation. */
    @Synchronized
    fun discard(confirmed: Boolean): Boolean {
        if (!isActive) return false
        if (!confirmed) { notifier("Discard needs confirmation in the app"); return false }
        val sessionId = snapshot.sessionId
        if (sessionId != null) checkpointStore.discard(sessionId)
        machine.transition(RecordingEvent.Stop(clock.wallMillis(), clock.monotonicMillis()))
        workout = null
        publish()
        return true
    }

    private fun publish() {
        val live = LiveRecording(machine.liveMetrics(), machine.liveRejectedPointCount, machine.snapshot.points.size, machine.liveAcceptedPointCount, machine.liveSpeed, snapshot.points.lastOrNull()?.timestampMillis, machine.routeBreaks)
        publisher(machine.snapshot, live)
    }
}
