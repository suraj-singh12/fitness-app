package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.export.ExportedSensorSample
import com.recoveredfitness.core.export.SensorTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityDtoMapperTest {
    @Test fun `stored activity survives dto round trip with sensors timing and hash`() {
        val s = 1_700_000_000_000
        val pts = (0 until 10).map { GeoPoint(s + it * 1000L, 47.0 + it * 1e-5, 8.0 - it * 1e-5, if (it % 2 == 0) 400.0 + it else null, 3.5f, 2.5f) }
        val timing = ActivityTiming(listOf(RecordingSegment(0, s, 0, s + 9000, 9000)), listOf(PauseInterval(0, PauseType.MANUAL, s + 2000, 0, s + 3000, 1000)))
        val rec = RecordedActivity(ActivitySummary("a1", ActivityType.RIDE, s, s + 9000, ActivityMetrics(9000, 8000, 80.0, 5.0, 1.0, 8.9, 10.0, 12.0, 8000), emptyList(), "Ride", "note", s + 10_000), pts, timing)
        val sensors = (0 until 5).map { ExportedSensorSample(s + it * 2000L, SensorTypes.HEART_RATE, 130.0 + it, "bpm") } + ExportedSensorSample(s, SensorTypes.POWER, 210.0, "W")
        val dto = ActivityDtoMapper.toDto(rec, sensors, "dev")
        assertEquals(SyncContractJson.contentHash(dto.copy(contentHash = "")), dto.contentHash)
        val (back, backSensors) = ActivityDtoMapper.fromDto(dto)!!
        assertEquals(pts, back.points); assertEquals(timing, back.timing); assertEquals("Ride", back.summary.name); assertEquals(80.0, back.summary.metrics.distanceMeters, 0.0)
        assertEquals(sensors.toSet(), backSensors.toSet())
        // JSON round trip keeps the hash valid
        val viaJson = SyncContractJson.pushRequest(SyncContractJson.toJson(PushRequest(deviceId = "dev", changes = listOf(ChangeDto(dto.id, "dev", 0, 1, activity = dto))))).changes[0].activity!!
        assertEquals(dto.contentHash, SyncContractJson.contentHash(viaJson))
    }
}
