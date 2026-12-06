package com.recoveredfitness.app.recording

import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Authoritative in-process publication of active recording state owned by RecordingService. */
object RecordingStateCenter {
    private val mutableSnapshot = MutableStateFlow(RecordingSnapshot(RecordingState.IDLE))
    val snapshot: StateFlow<RecordingSnapshot> = mutableSnapshot
    fun publish(value: RecordingSnapshot) { mutableSnapshot.value = value }
}
