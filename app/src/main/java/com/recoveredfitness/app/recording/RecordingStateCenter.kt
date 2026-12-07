package com.recoveredfitness.app.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live numbers maintained incrementally by the recording controller; the UI never recomputes them from the sample list. */
data class LiveRecording(val metrics: ActivityMetrics, val rejectedPointCount: Int, val sampleCount: Int)

/** Authoritative in-process publication of active recording state owned by RecordingService. */
object RecordingStateCenter {
    private val mutableSnapshot = MutableStateFlow(RecordingSnapshot(RecordingState.IDLE))
    private val mutableLive = MutableStateFlow(LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
    private val mutableNotices = MutableStateFlow<List<String>>(emptyList())
    val snapshot: StateFlow<RecordingSnapshot> = mutableSnapshot
    val live: StateFlow<LiveRecording> = mutableLive
    /** Messages for the user that must not be lost when the UI is not in the foreground. Consumed by the UI. */
    val notices: StateFlow<List<String>> = mutableNotices

    fun publish(value: RecordingSnapshot, liveValue: LiveRecording? = null) {
        if (liveValue != null) mutableLive.value = liveValue
        mutableSnapshot.value = value
    }

    fun postNotice(message: String) { mutableNotices.value = mutableNotices.value + message }
    fun consumeNotices(): List<String> { val v = mutableNotices.value; mutableNotices.value = emptyList(); return v }
}
