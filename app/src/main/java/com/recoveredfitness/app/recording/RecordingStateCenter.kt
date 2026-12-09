package com.recoveredfitness.app.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.GuidanceState
import com.recoveredfitness.core.domain.TargetStatus
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live numbers maintained incrementally by the recording controller; the UI never recomputes them from the sample list. */
data class LiveRecording(val metrics: ActivityMetrics, val rejectedPointCount: Int, val sampleCount: Int)

internal data class LiveWorkout(val owner: String, val guidance: GuidanceState, val target: TargetStatus)

/** Authoritative in-process publication of active recording state owned by RecordingService. */
object RecordingStateCenter {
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
