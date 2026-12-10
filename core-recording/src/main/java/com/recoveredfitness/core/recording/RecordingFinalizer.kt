package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.RecordedActivity

sealed interface FinalizeOutcome {
    data class Ready(val activity: RecordedActivity, val rejectedPointCount: Int) : FinalizeOutcome
    /** Nothing worth saving. The caller must tell the user; it must never be silent. */
    data class Insufficient(val sampleCount: Int, val reason: String) : FinalizeOutcome
}

/** Pure finalization of a stopped recording. The activity id is the session id, so repeating it is idempotent. */
object RecordingFinalizer {
    fun finalize(snapshot: RecordingSnapshot): FinalizeOutcome {
        val type = snapshot.activityType
        val started = snapshot.startedAtMillis
        val sessionId = snapshot.sessionId
        if (type == null || started == null || sessionId == null) {
            return FinalizeOutcome.Insufficient(snapshot.points.size, "recording has no identity, type or start time")
        }
        val policy = CalculationPolicy.forActivity(type)
        val result = ActivityCalculator(policy).calculate(snapshot.points, snapshot.breakBeforeSourceIndices)
        if (result.acceptedPoints.size < 2) {
            return FinalizeOutcome.Insufficient(snapshot.points.size, "fewer than 2 usable location samples (${snapshot.points.size} received, ${result.acceptedPoints.size} accepted)")
        }
        val ended = snapshot.endedAtMillis ?: snapshot.anchorAtMillis ?: started
        val summary = ActivitySummary(sessionId, type, started, ended, result.metrics, result.splits)
        return FinalizeOutcome.Ready(
            RecordedActivity(summary, snapshot.points, snapshot.timing, ActivityProvenance.create(type, policy, snapshot.points, snapshot.breakBeforeSourceIndices)),
            result.rejectedPointCount
        )
    }
}
