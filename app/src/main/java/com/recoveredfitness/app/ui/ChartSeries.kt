package com.recoveredfitness.app.ui

import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.ActivityAccumulator
import com.recoveredfitness.core.recording.CalculationPolicy

/** One plotted quantity. A null entry is a gap (no reading), which the chart draws as a break and never as zero. */
data class Series(val key: String, val label: String, val unit: String, val values: List<Float?>) {
    val hasData: Boolean get() = values.count { it != null } >= 2
}

/** Chart data for one activity. Index i of every series refers to the same track point, so a chart cursor maps straight to a map position. */
data class ActivityCharts(val distanceMeters: List<Double>, val series: List<Series>, val points: List<GeoPoint>, val breaks: Set<Int> = emptySet()) {
    fun formatDistance(i: Int): String = Fmt.kilometres(distanceMeters[i.coerceIn(0, distanceMeters.lastIndex)]) + " km"
}

object ChartSeriesBuilder {
    fun build(points: List<GeoPoint>, heartRates: List<Pair<Long, Int>>, hrToleranceMillis: Long = 5_000,
              policy: CalculationPolicy = CalculationPolicy(), breaks: Set<Int> = emptySet()): ActivityCharts {
        val trackBreaks = mutableSetOf<Int>()
        val distance = ArrayList<Double>(points.size)
        val speed = ArrayList<Float?>(points.size)
        val elevation = ArrayList<Float?>(points.size)
        val accumulator = ActivityAccumulator(policy)
        points.forEachIndexed { index, point ->
            val accepted = accumulator.add(point, index in breaks)
            if (accepted && accumulator.startsNewTrackSegment && index > 0) trackBreaks += index
            distance += accumulator.metrics().distanceMeters
            speed += accumulator.intervalSpeedMetersPerSecond?.takeIf { accepted }?.let { (it * 3.6).toFloat() }
            elevation += (if (policy.adaptive) accumulator.analysisAltitudeMeters else point.altitudeMeters)?.takeIf { accepted }?.toFloat()
        }
        val sortedHr = heartRates.sortedBy { it.first }
        val hr = points.map { p ->
            if (sortedHr.isEmpty()) null else {
                val idx = sortedHr.binarySearchBy(p.timestampMillis) { it.first }.let { if (it >= 0) it else -it - 1 }
                val best = listOfNotNull(sortedHr.getOrNull(idx - 1), sortedHr.getOrNull(idx)).minByOrNull { kotlin.math.abs(it.first - p.timestampMillis) }
                best?.takeIf { kotlin.math.abs(it.first - p.timestampMillis) <= hrToleranceMillis }?.second?.toFloat()
            }
        }
        return ActivityCharts(distance, listOf(
            Series("elevation", "Elevation", "m", elevation), Series("speed", "Speed", "km/h", speed), Series("hr", "Heart rate", "bpm", hr)), points, trackBreaks)
    }
}
