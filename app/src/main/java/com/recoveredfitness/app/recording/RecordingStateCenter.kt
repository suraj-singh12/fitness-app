package com.recoveredfitness.app.recording

import com.recoveredfitness.core.domain.ActivityLap
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.GuidanceState
import com.recoveredfitness.core.domain.TargetStatus
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live numbers maintained incrementally by the recording controller; the UI never recomputes them from the sample list. */
data class LiveRecording(val metrics: ActivityMetrics, val rejectedPointCount: Int, val sampleCount: Int, val acceptedCount: Int = sampleCount,
    val speedMetersPerSecond: Double? = null, val speedAtMillis: Long? = null, val routeBreaks: Set<Int> = emptySet()) {
    fun speedAt(now: Long, type: com.recoveredfitness.core.domain.ActivityType, sensor: com.recoveredfitness.core.sensors.LiveSensorReading?): Double? {
        val source = when (type.family) {
            com.recoveredfitness.core.domain.ActivityType.RUN -> "rsc"
            com.recoveredfitness.core.domain.ActivityType.RIDE -> "csc"
            else -> null
        }
        val limit = com.recoveredfitness.core.recording.CalculationPolicy.forActivity(type).maximumPlausibleSpeedMetersPerSecond
        val external = sensor?.takeIf { it.source == source && now - it.timestampMillis in 0..5000 }
            ?.speedMetersPerSecond?.takeIf { it in 0.0..limit }
        return external ?: speedMetersPerSecond?.takeIf { speedAtMillis != null && now - speedAtMillis in 0..10_000 }
    }
}

internal data class LiveWorkout(
    val owner: String,
    val guidance: GuidanceState,
    val target: TargetStatus,
    val name: String? = null,
    val repetition: Pair<Int, Int>? = null
)

internal sealed interface SaveState {
    val sessionId: String
    data class Pending(override val sessionId: String) : SaveState
    data class NeedsLocations(override val sessionId: String) : SaveState
    data class Failed(override val sessionId: String) : SaveState
}

/** Authoritative in-process publication of active recording state owned by RecordingService. */
object RecordingStateCenter {
    private val mutableSave = MutableStateFlow<SaveState?>(null)
    internal val saveState: StateFlow<SaveState?> = mutableSave
    internal fun beginSave(id: String): Boolean {
        val old = mutableSave.value
        return old !is SaveState.Pending && mutableSave.compareAndSet(old, SaveState.Pending(id))
    }
    internal fun finishSave(id: String, result: SaveState?) {
        mutableSave.compareAndSet(SaveState.Pending(id), result)
    }
    internal fun dismissSave(id: String) {
        val old = mutableSave.value
        if (old?.sessionId == id && old !is SaveState.Pending) mutableSave.compareAndSet(old, null)
    }

    private val mutableLaps = MutableStateFlow<List<ActivityLap>>(emptyList())
    val laps: StateFlow<List<ActivityLap>> = mutableLaps
    internal fun publishLaps(laps: List<ActivityLap>) { mutableLaps.value = laps }
    private val mutableSnapshot = MutableStateFlow(RecordingSnapshot(RecordingState.IDLE))
    private val mutableLive = MutableStateFlow(LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
    private val mutableNotices = MutableStateFlow<List<String>>(emptyList())
    val snapshot: StateFlow<RecordingSnapshot> = mutableSnapshot
    val live: StateFlow<LiveRecording> = mutableLive
    private val mutableWorkout = MutableStateFlow<LiveWorkout?>(null)
    internal val workout: StateFlow<LiveWorkout?> = mutableWorkout
    internal fun publishWorkout(workout: LiveWorkout?) { mutableWorkout.value = workout }
    /** Messages for the user that must not be lost when the UI is not in the foreground. Consumed by the UI. */
    val notices: StateFlow<List<String>> = mutableNotices

    fun publish(value: RecordingSnapshot, liveValue: LiveRecording? = null) {
        if (liveValue != null) mutableLive.value = liveValue
        mutableSnapshot.value = value
    }

    private val mutableSaved = MutableStateFlow<String?>(null)
    /** Id of an activity that was just saved and has not yet been acknowledged by the UI, which uses it to ask for the session RPE. */
    val justSaved: StateFlow<String?> = mutableSaved
    fun announceSaved(id: String) { mutableSaved.value = id }
    fun acknowledgeSaved(id: String) { if (mutableSaved.value == id) mutableSaved.value = null }

    fun postNotice(message: String) { mutableNotices.value = mutableNotices.value + message }
    fun consumeNotices(): List<String> { val v = mutableNotices.value; mutableNotices.value = emptyList(); return v }
}
