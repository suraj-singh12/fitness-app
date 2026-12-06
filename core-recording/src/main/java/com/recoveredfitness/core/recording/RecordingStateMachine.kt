package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import java.util.UUID
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

enum class RecordingState { IDLE, RECORDING, PAUSED, STOPPED }

sealed interface RecordingEvent {
    data class Start(val type: ActivityType, val atMillis: Long) : RecordingEvent
    data class Pause(val atMillis: Long, val monotonicAtMillis: Long = atMillis) : RecordingEvent
    data class Resume(val atMillis: Long, val monotonicAtMillis: Long = atMillis) : RecordingEvent
    data class Stop(val atMillis: Long, val monotonicAtMillis: Long = atMillis) : RecordingEvent
    data class Sample(val point: GeoPoint) : RecordingEvent
    object RestoreInterrupted : RecordingEvent
}

data class RecordingSnapshot(
    val state: RecordingState,
    val activityType: ActivityType? = null,
    val startedAtMillis: Long? = null,
    val endedAtMillis: Long? = null,
    val pausedAccumulatedMillis: Long = 0,
    val pauseStartedAtMillis: Long? = null,
    val pauseStartedAtElapsedRealtimeMillis: Long? = null,
    val points: List<GeoPoint> = persistentListOf(),
    val breakBeforeSourceIndices: Set<Int> = emptySet(),
    val sessionId: String? = null,
    val interruptionRecoverable: Boolean = false
) {
    fun elapsedMillisAt(nowMillis: Long): Long {
        val start = startedAtMillis ?: return 0
        val end = when (state) {
            RecordingState.STOPPED -> endedAtMillis ?: nowMillis
            RecordingState.PAUSED -> pauseStartedAtMillis ?: nowMillis
            else -> nowMillis
        }
        return (end - start).coerceAtLeast(0)
    }
}

class RecordingStateMachine(initial: RecordingSnapshot = RecordingSnapshot(RecordingState.IDLE)) {
    var snapshot: RecordingSnapshot = initial
        private set

    fun transition(event: RecordingEvent): RecordingSnapshot {
        snapshot = when (event) {
            is RecordingEvent.Start -> {
                require(snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED) { "recording already active" }
                RecordingSnapshot(RecordingState.RECORDING, event.type, event.atMillis, sessionId = UUID.randomUUID().toString())
            }
            is RecordingEvent.Pause -> {
                require(snapshot.state == RecordingState.RECORDING) { "only an active recording can pause" }
                snapshot.copy(state = RecordingState.PAUSED, pauseStartedAtMillis = event.atMillis, pauseStartedAtElapsedRealtimeMillis = event.monotonicAtMillis)
            }
            is RecordingEvent.Resume -> {
                require(snapshot.state == RecordingState.PAUSED) { "only a paused recording can resume" }
                val pauseStart = snapshot.pauseStartedAtElapsedRealtimeMillis ?: snapshot.pauseStartedAtMillis ?: event.monotonicAtMillis
                snapshot.copy(
                    state = RecordingState.RECORDING,
                    pausedAccumulatedMillis = snapshot.pausedAccumulatedMillis + (event.monotonicAtMillis - pauseStart).coerceAtLeast(0),
                    pauseStartedAtMillis = null,
                    pauseStartedAtElapsedRealtimeMillis = null,
                    breakBeforeSourceIndices = snapshot.breakBeforeSourceIndices + snapshot.points.size
                )
            }
            is RecordingEvent.Stop -> {
                require(snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED) { "no active recording to stop" }
                val pauseEnd = if (snapshot.state == RecordingState.PAUSED) event.atMillis else snapshot.pauseStartedAtMillis
                val paused = if (snapshot.state == RecordingState.PAUSED && pauseEnd != null) {
                    snapshot.pausedAccumulatedMillis + (event.monotonicAtMillis - (snapshot.pauseStartedAtElapsedRealtimeMillis ?: snapshot.pauseStartedAtMillis ?: event.monotonicAtMillis)).coerceAtLeast(0)
                } else snapshot.pausedAccumulatedMillis
                snapshot.copy(state = RecordingState.STOPPED, endedAtMillis = event.atMillis, pausedAccumulatedMillis = paused, pauseStartedAtMillis = null, pauseStartedAtElapsedRealtimeMillis = null, interruptionRecoverable = false)
            }
            is RecordingEvent.Sample -> {
                if (snapshot.state == RecordingState.RECORDING) snapshot.copy(points = snapshot.points.toPersistentList().add(event.point)) else snapshot
            }
            RecordingEvent.RestoreInterrupted -> {
                require(snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED) { "no interrupted recording to restore" }
                snapshot.copy(interruptionRecoverable = true)
            }
        }
        return snapshot
    }
}
