package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.recording.CalculationPolicy
import com.recoveredfitness.core.recording.GeoMath
import kotlin.math.abs

/** Flat-equivalent pace for outdoor running, using the running energy-cost curve of Minetti et al. (2002). */
object GradeAdjustedPace {
    const val VERSION = "gap-minetti/1"
    private const val TARGET_WINDOW_METERS = 50.0
    private const val MIN_WINDOW_METERS = 30.0
    private const val MIN_TOTAL_METERS = 200.0
    private const val MIN_COVERAGE = 0.8
    private const val MAX_GAP_MILLIS = 10_000L
    private const val MAX_GRADE = 0.30
    private const val FLAT_COST = 3.6

    fun estimate(activity: InsightInput): Metric<Double> {
        if (activity.manual || activity.type.indoor || activity.type.family != ActivityType.RUN)
            return insufficient("available for outdoor runs with recorded elevation", "outdoor running track")
        if (activity.activeSec <= 0.0) return insufficient("no active time", "run duration")
        val policy = CalculationPolicy.forActivity(activity.type)
        val pauses = activity.pauseRanges().sortedBy { it.start }
        var pause = 0
        var distance = 0.0
        var duration = 0.0
        var rise = 0.0
        var coveredMeters = 0.0
        var coveredSeconds = 0.0
        var flatSeconds = 0.0

        fun finishWindow() {
            if (distance >= MIN_WINDOW_METERS) {
                val grade = rise / distance
                if (abs(grade) <= MAX_GRADE) {
                    coveredMeters += distance
                    coveredSeconds += duration
                    flatSeconds += duration * FLAT_COST / runningCost(grade)
                }
            }
            distance = 0.0
            duration = 0.0
            rise = 0.0
        }

        val points = activity.points()
        var lastTimestamp = activity.startedAtMillis
        for (index in 1 until points.size) {
            val a = points[index - 1]
            val b = points[index]
            val millis = b.timestampMillis - a.timestampMillis
            val start = (a.timestampMillis - activity.startedAtMillis) / 1000.0
            val end = (b.timestampMillis - activity.startedAtMillis) / 1000.0
            val altitudeA = a.altitudeMeters
            val altitudeB = b.altitudeMeters
            if (a.timestampMillis < lastTimestamp || millis !in 1..MAX_GAP_MILLIS || end > activity.elapsedSec) {
                finishWindow()
                continue
            }
            lastTimestamp = b.timestampMillis
            while (pause < pauses.size && pauses[pause].endInclusive <= start) pause++
            val crossesPause = pause < pauses.size && pauses[pause].start < end
            if (crossesPause || altitudeA == null || altitudeB == null ||
                (a.horizontalAccuracyMeters ?: 0f) > policy.maximumAcceptedAccuracyMeters ||
                (b.horizontalAccuracyMeters ?: 0f) > policy.maximumAcceptedAccuracyMeters) {
                finishWindow()
                continue
            }
            val meters = GeoMath.distanceMeters(a, b)
            val seconds = millis / 1000.0
            val speed = meters / seconds
            if (speed < policy.movingSpeedThresholdMetersPerSecond || speed > policy.maximumPlausibleSpeedMetersPerSecond) {
                finishWindow()
                continue
            }
            distance += meters
            duration += seconds
            rise += altitudeB - altitudeA
            if (distance >= TARGET_WINDOW_METERS) finishWindow()
        }
        finishWindow()
        val coverage = (coveredSeconds / activity.activeSec).coerceAtMost(1.0)
        if (coveredMeters < MIN_TOTAL_METERS || coverage < MIN_COVERAGE)
            return insufficient("needs at least 200 m and elevation for 80% of active time", "usable GPS and elevation")
        return Metric.Value(flatSeconds * 1000.0 / coveredMeters,
            Quality(coverage, confidenceFromCoverage(coverage), VERSION, listOf("Terrain estimate from the recorded elevation. Actual pace is unchanged.")))
    }

    private fun runningCost(grade: Double): Double =
        (((((155.4 * grade - 30.4) * grade - 43.3) * grade + 46.3) * grade + 19.5) * grade + FLAT_COST)
}
