package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.RecordedActivity
import java.security.MessageDigest
import java.util.UUID

/** What the athlete typed for an activity done without the recorder. Distance and climb are optional because many indoor sessions have neither. */
data class ManualActivityInput(
    val type: ActivityType,
    val startedAtMillis: Long,
    val durationMillis: Long,
    val distanceMeters: Double? = null,
    val elevationGainMeters: Double? = null,
    val name: String? = null,
    val notes: String? = null,
    val sessionRpe: Int? = null
)

sealed interface ManualActivityOutcome {
    data class Ready(val activity: RecordedActivity) : ManualActivityOutcome
    /** Nothing is built. [reason] is written for the athlete. */
    data class Invalid(val reason: String) : ManualActivityOutcome
}

/**
 * Builds a finished activity from typed values. The result has no track and is flagged `manual`, so analytics that need samples
 * report insufficient data instead of inventing any. Implausible speeds are rejected with the same limits the recorder uses.
 */
object ManualActivityBuilder {
    const val METHOD_VERSION = "manual-entry/1"
    const val MIN_DURATION_MILLIS = 60_000L
    const val MAX_DURATION_MILLIS = 72L * 3_600_000
    const val MAX_DISTANCE_METERS = 5_000_000.0
    /** A small allowance so a clock that is a little fast does not reject an activity entered right after it ended. */
    const val FUTURE_TOLERANCE_MILLIS = 5L * 60_000

    fun build(input: ManualActivityInput, nowMillis: Long, id: String = UUID.randomUUID().toString()): ManualActivityOutcome {
        fun bad(reason: String) = ManualActivityOutcome.Invalid(reason)
        if (input.durationMillis < MIN_DURATION_MILLIS) return bad("Duration must be at least 1 minute")
        if (input.durationMillis > MAX_DURATION_MILLIS) return bad("Duration must be at most 72 hours")
        if (input.startedAtMillis < 0) return bad("Start time is not valid")
        val end = input.startedAtMillis + input.durationMillis
        if (end > nowMillis + FUTURE_TOLERANCE_MILLIS) return bad("The activity would end in the future")
        val distance = input.distanceMeters ?: 0.0
        if (!distance.isFinite() || distance < 0) return bad("Distance must be zero or more")
        if (distance > MAX_DISTANCE_METERS) return bad("Distance is larger than 5000 km")
        val climb = input.elevationGainMeters ?: 0.0
        if (!climb.isFinite() || climb < 0) return bad("Climb must be zero or more")
        if (climb > 30_000.0) return bad("Climb is larger than 30000 m")
        if (input.sessionRpe != null && input.sessionRpe !in 1..10) return bad("Effort must be 1 to 10")
        val seconds = input.durationMillis / 1000.0
        val speed = distance / seconds
        val limit = CalculationPolicy.forActivity(input.type).maximumPlausibleSpeedMetersPerSecond
        if (speed > limit) return bad("That distance in that time is faster than %.0f km/h, which is not plausible for %s".format(limit * 3.6, input.type.label.lowercase()))
        val metrics = ActivityMetrics(input.durationMillis, input.durationMillis, distance, climb, 0.0, speed, speed, speed, input.durationMillis)
        val summary = ActivitySummary(id, input.type, input.startedAtMillis, end, metrics, emptyList(), input.name?.trim()?.ifEmpty { null }, input.notes?.trim()?.ifEmpty { null }, null, input.sessionRpe, manual = true)
        val hash = MessageDigest.getInstance("SHA-256").digest("${input.type.name},${input.startedAtMillis},${input.durationMillis},$distance,$climb".toByteArray()).joinToString("") { "%02x".format(it) }
        return ManualActivityOutcome.Ready(RecordedActivity(summary, emptyList(), provenance = CalculationProvenance(METHOD_VERSION, linkedMapOf("source" to "manual", "activityType" to input.type.name), hash)))
    }
}
