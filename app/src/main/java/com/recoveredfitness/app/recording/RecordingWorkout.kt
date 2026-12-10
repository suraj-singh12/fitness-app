package com.recoveredfitness.app.recording

import com.recoveredfitness.core.domain.Cue
import com.recoveredfitness.core.domain.LiveValues
import com.recoveredfitness.core.domain.TargetStatus
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutCueEngine
import com.recoveredfitness.core.domain.WorkoutCueProgress
import com.recoveredfitness.core.domain.WorkoutGuidance
import com.recoveredfitness.core.domain.WorkoutProgress

data class RecordingWorkout(val workout: Workout, val owner: String)

internal data class WorkoutCheckpoint(
    val plan: RecordingWorkout,
    val progress: WorkoutProgress = WorkoutProgress(),
    val cues: WorkoutCueProgress = WorkoutCueProgress()
) {
    fun evaluate(seconds: Double, meters: Double, advance: Boolean, live: LiveValues): WorkoutUpdate {
        val tracker = WorkoutGuidance(plan.workout.expandedSteps(), progress)
        val guide = if (advance) tracker.update(seconds, meters) else tracker.stateAt(seconds, meters)
        val target = if (advance) com.recoveredfitness.core.domain.WorkoutTargetCheck.evaluate(guide.step, live) else TargetStatus.NO_DATA
        val engine = WorkoutCueEngine(initial = cues) { step ->
            val length = step.durationSeconds?.let { "$it seconds" } ?: "${step.distanceMeters!!.toInt()} metres"
            "${step.kind.name.lowercase()}, $length"
        }
        val cue = if (advance) engine.onUpdate(guide, target, seconds) else null
        var stepInBlock = guide.stepIndex
        val block = plan.workout.blocks.firstOrNull { candidate ->
            val expandedSize = candidate.steps.size * candidate.repeats
            if (stepInBlock < expandedSize) true else {
                stepInBlock -= expandedSize
                false
            }
        }
        val repetition = block?.takeIf { it.repeats > 1 }?.let { (stepInBlock / it.steps.size + 1) to it.repeats }
        return WorkoutUpdate(
            copy(progress = tracker.progress, cues = engine.progress),
            LiveWorkout(plan.owner, guide, target, plan.workout.name, repetition),
            cue
        )
    }
}

internal data class WorkoutUpdate(val checkpoint: WorkoutCheckpoint, val live: LiveWorkout, val cue: Cue?)
