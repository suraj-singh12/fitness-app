package com.recoveredfitness.app.ui

import com.recoveredfitness.core.domain.GeoPoint
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One plotted quantity. A null entry is a gap (no reading), which the chart draws as a break and never as zero. */
data class Series(val key: String, val label: String, val unit: String, val values: List<Float?>) {
    val hasData: Boolean get() = values.count { it != null } >= 2
}

/** Chart data for one activity. Index i of every series refers to the same track point, so a chart cursor maps straight to a map position. */
data class ActivityCharts(val distanceMeters: List<Double>, val series: List<Series>, val points: List<GeoPoint>) {
    fun formatDistance(i: Int): String = Fmt.kilometres(distanceMeters[i.coerceIn(0, distanceMeters.lastIndex)]) + " km"
}

object ChartSeriesBuilder {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun haversine(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.latitudeDegrees - a.latitudeDegrees); val dLon = Math.toRadians(b.longitudeDegrees - a.longitudeDegrees)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.latitudeDegrees)) * cos(Math.toRadians(b.latitudeDegrees)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h))
    }

    /**
     * Elevation comes from recorded altitude, speed from the distance between neighbouring points over their time gap (mean over [speedWindow] points),
     * and heart rate from the stored sensor sample nearest in time within [hrToleranceMillis]. Series without enough data are returned with hasData=false
     * so the screen can say so instead of drawing an empty chart.
     */
    fun build(points: List<GeoPoint>, heartRates: List<Pair<Long, Int>>, speedWindow: Int = 5, hrToleranceMillis: Long = 5_000): ActivityCharts {
        val distance = ArrayList<Double>(points.size)
        var total = 0.0
        points.forEachIndexed { i, p -> if (i > 0) total += haversine(points[i - 1], p); distance += total }
        val elevation = points.map { it.altitudeMeters?.toFloat() }
        val raw = points.mapIndexed { i, p ->
            if (i == 0) null else { val dt = (p.timestampMillis - points[i - 1].timestampMillis) / 1000.0; if (dt <= 0) null else (haversine(points[i - 1], p) / dt).toFloat() }
        }
        val speed = raw.indices.map { i ->
            val window = raw.subList(maxOf(0, i - speedWindow + 1), i + 1).filterNotNull()
            if (window.isEmpty()) null else window.average().toFloat() * 3.6f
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
            Series("elevation", "Elevation", "m", elevation), Series("speed", "Speed", "km/h", speed), Series("hr", "Heart rate", "bpm", hr)), points)
    }
}
