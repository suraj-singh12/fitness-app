package com.recoveredfitness.app.health

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.recoveredfitness.core.domain.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthConnectMappingTest {
    @Test
    fun `activity types map to public health connect exercise constants`() {
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, HealthConnectMapping.exerciseType(ActivityType.RUN))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_BIKING, HealthConnectMapping.exerciseType(ActivityType.RIDE))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_WALKING, HealthConnectMapping.exerciseType(ActivityType.WALK))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_HIKING, HealthConnectMapping.exerciseType(ActivityType.HIKE))
    }

    @Test
    fun `every sport in the taxonomy maps and indoor variants use their own constants`() {
        ActivityType.entries.forEach { HealthConnectMapping.exerciseType(it) }
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, HealthConnectMapping.exerciseType(ActivityType.TRAIL_RUN))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL, HealthConnectMapping.exerciseType(ActivityType.INDOOR_RUN))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_BIKING, HealthConnectMapping.exerciseType(ActivityType.MOUNTAIN_BIKE))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY, HealthConnectMapping.exerciseType(ActivityType.INDOOR_RIDE))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, HealthConnectMapping.exerciseType(ActivityType.WORKOUT))
    }
}
