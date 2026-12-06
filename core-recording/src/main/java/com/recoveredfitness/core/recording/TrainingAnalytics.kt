package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

data class HistoryStatistics(
    val activityCount: Int,
    val totalDistanceMeters: Double,
    val totalElapsedMillis: Long,
    val totalMovingMillis: Long,
    val totalElevationGainMeters: Double,
    val longestActivityMeters: Double,
    val fastestAverageMovingSpeedMetersPerSecond: Double
)

data class PeriodProgress(val periodKey: String, val activityCount: Int, val distanceMeters: Double, val movingMillis: Long, val elevationGainMeters: Double)

object TrainingAnalytics {
    fun history(activities: List<ActivitySummary>): HistoryStatistics = HistoryStatistics(
        activityCount = activities.size,
        totalDistanceMeters = activities.sumOf { it.metrics.distanceMeters },
        totalElapsedMillis = activities.sumOf { it.metrics.elapsedMillis },
        totalMovingMillis = activities.sumOf { it.metrics.movingMillis },
        totalElevationGainMeters = activities.sumOf { it.metrics.elevationGainMeters },
        longestActivityMeters = activities.maxOfOrNull { it.metrics.distanceMeters } ?: 0.0,
        fastestAverageMovingSpeedMetersPerSecond = activities.maxOfOrNull { it.metrics.averageMovingSpeedMetersPerSecond } ?: 0.0
    )

    fun weekly(activities: List<ActivitySummary>, zoneId: ZoneId = ZoneId.systemDefault()): List<PeriodProgress> {
        val weekFields = WeekFields.of(Locale.ROOT)
        return activities.groupBy {
            val date = Instant.ofEpochMilli(it.startedAtMillis).atZone(zoneId)
            "${date.year}-W${date.get(weekFields.weekOfWeekBasedYear())}"
        }.map { (key, values) -> progress(key, values) }.sortedBy { it.periodKey }
    }

    fun monthly(activities: List<ActivitySummary>, zoneId: ZoneId = ZoneId.systemDefault()): List<PeriodProgress> {
        return activities.groupBy {
            val date = Instant.ofEpochMilli(it.startedAtMillis).atZone(zoneId)
            "${date.year}-${date.monthValue.toString().padStart(2, '0')}"
        }.map { (key, values) -> progress(key, values) }.sortedBy { it.periodKey }
    }

    fun personalRecords(activities: List<ActivitySummary>, type: ActivityType? = null): Map<String, Double> {
        val filtered = if (type == null) activities else activities.filter { it.type == type }
        return mapOf(
            "longestDistanceMeters" to (filtered.maxOfOrNull { it.metrics.distanceMeters } ?: 0.0),
            "longestMovingMillis" to (filtered.maxOfOrNull { it.metrics.movingMillis }?.toDouble() ?: 0.0),
            "fastestAverageMovingSpeedMps" to (filtered.maxOfOrNull { it.metrics.averageMovingSpeedMetersPerSecond } ?: 0.0),
            "mostElevationGainMeters" to (filtered.maxOfOrNull { it.metrics.elevationGainMeters } ?: 0.0)
        )
    }

    private fun progress(key: String, values: List<ActivitySummary>) = PeriodProgress(
        key, values.size, values.sumOf { it.metrics.distanceMeters }, values.sumOf { it.metrics.movingMillis }, values.sumOf { it.metrics.elevationGainMeters }
    )
}
