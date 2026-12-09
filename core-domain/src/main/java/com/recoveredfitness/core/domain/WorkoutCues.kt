package com.recoveredfitness.core.domain

enum class TargetStatus { NO_TARGET, NO_DATA, BELOW, IN_RANGE, ABOVE }

/** Live values a step target can be checked against. Pace is seconds per kilometre, null when unknown or stale. */
data class LiveValues(val heartRateBpm: Int?, val paceSecondsPerKm: Double?, val powerWatts: Int?)

object WorkoutTargetCheck {
    /**
     * Compares the live value that matches the step's target kind with its range. For pace, a larger number is slower, so
     * "BELOW" always means below the target effort (too slow for pace, too low for heart rate or power).
     */
    fun evaluate(step: WorkoutStep?, live: LiveValues): TargetStatus {
        if (step == null || step.targetKind == TargetKind.NONE) return TargetStatus.NO_TARGET
        val low = step.targetLow ?: return TargetStatus.NO_TARGET
        val high = step.targetHigh ?: return TargetStatus.NO_TARGET
        return when (step.targetKind) {
            TargetKind.HEART_RATE_BPM -> live.heartRateBpm?.let { range(it.toDouble(), low, high) }
            TargetKind.POWER_WATTS -> live.powerWatts?.let { range(it.toDouble(), low, high) }
            TargetKind.PACE_SECONDS_PER_KM -> live.paceSecondsPerKm?.let { p -> when { p > maxOf(low, high) -> TargetStatus.BELOW; p < minOf(low, high) -> TargetStatus.ABOVE; else -> TargetStatus.IN_RANGE } }
            TargetKind.NONE -> TargetStatus.NO_TARGET
        } ?: TargetStatus.NO_DATA
    }

    private fun range(v: Double, low: Double, high: Double) = when { v < low -> TargetStatus.BELOW; v > high -> TargetStatus.ABOVE; else -> TargetStatus.IN_RANGE }
}

enum class CueKind { STEP_CHANGED, WORKOUT_COMPLETE, TARGET_LOW, TARGET_HIGH }
data class Cue(val kind: CueKind, val message: String)

/**
 * Turns guidance and target status into spoken or haptic cues. A cue fires once per change: a step change once, and a target
 * warning only after the status has stayed out of range for [warnAfterSeconds], then not again until it returned in range.
 */
data class WorkoutCueProgress(
    val lastStepIndex: Int = -1,
    val finishedAnnounced: Boolean = false,
    val outSince: Double? = null,
    val warned: Boolean = false
) {
    init { require(lastStepIndex >= -1 && (outSince == null || outSince.isFinite() && outSince >= 0)) }
}

class WorkoutCueEngine(
    private val warnAfterSeconds: Int = 10,
    initial: WorkoutCueProgress = WorkoutCueProgress(),
    private val describe: (WorkoutStep) -> String = { it.kind.name.lowercase() }
) {
    var progress = initial
        private set

    fun onUpdate(guidance: GuidanceState, status: TargetStatus, activeSeconds: Double): Cue? {
        val previous = progress
        if (guidance.finished) {
            if (previous.finishedAnnounced) return null
            progress = previous.copy(finishedAnnounced = true)
            return Cue(CueKind.WORKOUT_COMPLETE, "Workout complete")
        }
        if (guidance.stepIndex != previous.lastStepIndex) {
            progress = WorkoutCueProgress(lastStepIndex = guidance.stepIndex)
            if (previous.lastStepIndex != -1) return Cue(CueKind.STEP_CHANGED, guidance.step?.let(describe) ?: "Next step")
        }
        if (status != TargetStatus.BELOW && status != TargetStatus.ABOVE) {
            progress = progress.copy(outSince = null, warned = false)
            return null
        }
        val since = progress.outSince ?: activeSeconds
        progress = progress.copy(outSince = since)
        if (!progress.warned && activeSeconds - since >= warnAfterSeconds) {
            progress = progress.copy(warned = true)
            return if (status == TargetStatus.BELOW) Cue(CueKind.TARGET_LOW, "Below target") else Cue(CueKind.TARGET_HIGH, "Above target")
        }
        return null
    }
}
