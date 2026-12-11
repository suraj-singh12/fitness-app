package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.GeoPoint
import java.security.MessageDigest

/** Builds the audit record for a calculation: method version, policy parameters and a hash of the exact input. */
object ActivityProvenance {
    /** Bump when any rule in [ActivityAccumulator] changes in a way that alters results. */
    const val METHOD_VERSION = "activity-calc/3"

    const val PREVIOUS_VERSION = "activity-calc/2"

    fun create(type: ActivityType, policy: CalculationPolicy, points: List<GeoPoint>, breakBeforeSourceIndices: Set<Int>): CalculationProvenance =
        CalculationProvenance(
            if (policy.adaptive) METHOD_VERSION else PREVIOUS_VERSION,
            linkedMapOf(
                "activityType" to type.name,
                "breakIndices" to breakBeforeSourceIndices.sorted().joinToString(","),
                "maximumAcceptedAccuracyMeters" to policy.maximumAcceptedAccuracyMeters.toString(),
                "maximumPlausibleSpeedMetersPerSecond" to policy.maximumPlausibleSpeedMetersPerSecond.toString(),
                "movingSpeedThresholdMetersPerSecond" to policy.movingSpeedThresholdMetersPerSecond.toString(),
                "elevationNoiseThresholdMeters" to policy.elevationNoiseThresholdMeters.toString(),
                "splitDistanceMeters" to policy.splitDistanceMeters.toString()
            ),
            inputHash(points, breakBeforeSourceIndices)
        )

    fun inputHash(points: List<GeoPoint>, breakBeforeSourceIndices: Set<Int>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        points.forEach { p ->
            digest.update("${p.timestampMillis},${p.latitudeDegrees},${p.longitudeDegrees},${p.altitudeMeters},${p.horizontalAccuracyMeters},${p.sensorSpeedMetersPerSecond}\n".toByteArray())
        }
        digest.update("breaks:${breakBeforeSourceIndices.sorted().joinToString(",")}".toByteArray())
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
