package com.recoveredfitness.app.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import com.recoveredfitness.app.data.StoredHeartRateSample
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import java.time.Instant
import java.time.ZoneOffset

object HealthConnectMapping {
    fun exerciseType(type: ActivityType): Int = when (type) {
        ActivityType.RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        ActivityType.RIDE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
        ActivityType.WALK -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        ActivityType.HIKE -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
        ActivityType.OTHER, ActivityType.WORKOUT -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        ActivityType.TRAIL_RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        ActivityType.INDOOR_RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        ActivityType.GRAVEL_RIDE, ActivityType.MOUNTAIN_BIKE, ActivityType.E_BIKE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
        ActivityType.INDOOR_RIDE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
    }
}

/** User-controlled Health Connect exporter using the official AndroidX Health Connect client. */
class HealthConnectManager(private val context: Context) {
    val requiredPermissions = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class)
    )
    val permissionContract = PermissionController.createRequestPermissionResultContract()

    fun availability(): String = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> "available"
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "provider update required"
        else -> "unavailable"
    }

    suspend fun grantedPermissions(): Set<String> =
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) emptySet()
        else HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    suspend fun exportActivity(activity: RecordedActivity, heartRates: List<StoredHeartRateSample>): Result<Unit> = runCatching {
        require(HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) { "Health Connect unavailable" }
        val client = HealthConnectClient.getOrCreate(context)
        val granted = client.permissionController.getGrantedPermissions()
        require(granted.containsAll(requiredPermissions)) { "required Health Connect permissions not granted" }
        val start = Instant.ofEpochMilli(activity.summary.startedAtMillis)
        val end = Instant.ofEpochMilli(activity.summary.endedAtMillis)
        val offset = ZoneOffset.systemDefault().rules.getOffset(start)
        val metadata = Metadata.activelyRecorded(Device(type = Device.TYPE_PHONE), activity.summary.id, 1L)
        val exerciseType = HealthConnectMapping.exerciseType(activity.summary.type)
        val records = mutableListOf<androidx.health.connect.client.records.Record>(
            ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = offset,
                endTime = end,
                endZoneOffset = offset,
                metadata = metadata,
                exerciseType = exerciseType,
                title = activity.summary.name ?: "Recovered Fitness ${activity.summary.type.name.lowercase()}",
                notes = activity.summary.notes
            ),
            DistanceRecord(start, offset, end, offset, Length.meters(activity.summary.metrics.distanceMeters), metadata)
        )
        if (heartRates.isNotEmpty()) {
            records += HeartRateRecord(
                startTime = Instant.ofEpochMilli(heartRates.first().timestampMillis),
                startZoneOffset = offset,
                endTime = Instant.ofEpochMilli(heartRates.last().timestampMillis),
                endZoneOffset = offset,
                samples = heartRates.map { HeartRateRecord.Sample(Instant.ofEpochMilli(it.timestampMillis), it.beatsPerMinute.toLong()) },
                metadata = metadata
            )
        }
        client.insertRecords(records)
    }
}
