package com.recoveredfitness.app.recording

import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState

/**
 * A heart-rate sample belongs to a recording only while that recording is advancing. Samples taken while idle,
 * paused or stopped are not stored, so they cannot be attributed to the wrong session.
 */
object HeartRateSessionBinding {
    fun sessionIdFor(snapshot: RecordingSnapshot): String? =
        if (snapshot.state == RecordingState.RECORDING) snapshot.sessionId else null
}
