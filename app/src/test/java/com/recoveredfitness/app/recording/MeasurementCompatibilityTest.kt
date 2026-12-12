package com.recoveredfitness.app.recording

import com.recoveredfitness.app.data.TimingJson
import com.recoveredfitness.app.ui.ChartSeriesBuilder
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.ActivityProvenance
import com.recoveredfitness.core.recording.FinalizeOutcome
import com.recoveredfitness.core.recording.RecordedMeasurements
import com.recoveredfitness.core.recording.RecordingFinalizer
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import com.recoveredfitness.core.recording.RecordingStateMachine
import com.recoveredfitness.core.sensors.LiveSensorReading
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class MeasurementCompatibilityTest {
    private val points = (0..10).map {
        GeoPoint(it * 1000L, 0.0, if (it % 2 == 0) 0.0 else 0.00002, horizontalAccuracyMeters = 8f, sensorSpeedMetersPerSecond = 0f)
    }
    private val snapshot = RecordingSnapshot(RecordingState.PAUSED, ActivityType.RUN, 0, endedAtMillis = 10_000,
        points = points, sessionId = "test", breakBeforeSourceIndices = setOf(5))

    @Test fun legacyWorkoutKeepsTheDistanceUsedForItsMarksAndCheckpoint() {
        val oldEnvelope = JSONObject(TimingJson.encode(snapshot)).apply { remove("measurementVersion") }
        val restored = TimingJson.decode(snapshot, oldEnvelope.toString())
        val machine = RecordingStateMachine(restored)
        val saved = (RecordingFinalizer.finalize(restored) as FinalizeOutcome.Ready).activity
        assertEquals(ActivityProvenance.PREVIOUS_VERSION, saved.provenance!!.methodVersion)
        assertTrue(machine.liveMetrics().distanceMeters > 10)
        assertEquals(machine.liveMetrics(), saved.summary.metrics)
        val modern = (RecordingFinalizer.finalize(snapshot) as FinalizeOutcome.Ready).activity
        assertEquals(0.0, modern.summary.metrics.distanceMeters, 0.0)
        for (activity in listOf(saved, modern)) {
            val recorded = RecordedMeasurements(activity.summary.type, activity.provenance)
            val charts = ChartSeriesBuilder.build(points, emptyList(), policy = recorded.policy, breaks = recorded.breaks(points, emptyList()))
            assertEquals(activity.summary.metrics.distanceMeters, charts.distanceMeters.last(), 1e-8)
            assertTrue(5 in charts.breaks)
            assertNull(charts.series.single { it.key == "speed" }.values[5])
        }
    }

    @Test fun speedRequiresAFreshSportCompatibleSource() {
        val live = LiveRecording(RecordingStateMachine(snapshot).liveMetrics(), 0, points.size,
            speedMetersPerSecond = 2.0, speedAtMillis = 1_000)
        val footpod = LiveSensorReading(1_000, speedMetersPerSecond = 3.0, source = "rsc")
        assertEquals(3.0, live.speedAt(2_000, ActivityType.RUN, footpod)!!, 0.0)
        assertEquals(2.0, live.speedAt(2_000, ActivityType.RIDE, footpod)!!, 0.0)
        assertEquals(2.0, live.speedAt(7_000, ActivityType.RUN, footpod)!!, 0.0)
        assertNull(live.speedAt(12_000, ActivityType.RUN, footpod))
    }
}
