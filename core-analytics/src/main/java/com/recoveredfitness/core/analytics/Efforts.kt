package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.ActivityAccumulator
import com.recoveredfitness.core.recording.CalculationPolicy

data class BestEffort(val targetMeters: Double, val durationSec: Double, val startSec: Double, val endSec: Double)
data class BestMean(val durationSec: Double, val mean: Double, val startSec: Double)

object DistanceSeries {
    /**
     * Builds the quality-gated cumulative distance series from raw fixes using the same [ActivityAccumulator] as live
     * recording, so rejected fixes and pause breaks behave identically. Time is active time (pauses removed).
     */
    fun fromPoints(points: List<GeoPoint>, policy: CalculationPolicy, breakBeforeSourceIndices: Set<Int> = emptySet()): List<DistancePoint> {
        val acc = ActivityAccumulator(policy)
        val out = ArrayList<DistancePoint>()
        var lastCount = 0
        points.forEachIndexed { i, p ->
            acc.add(p, i in breakBeforeSourceIndices)
            if (acc.acceptedCount != lastCount) {
                lastCount = acc.acceptedCount
                val m = acc.metrics()
                if (lastCount >= 2) {
                    if (out.isEmpty()) out += DistancePoint(0.0, 0.0)
                    val t = m.activeMillis / 1000.0
                    if (t > out.last().tSec) out += DistancePoint(t, m.distanceMeters)
                }
            }
        }
        return out
    }
}

object BestEfforts {
    const val VERSION = "best-effort/1"
    val STANDARD_DISTANCES_METERS = listOf(400.0, 1000.0, 1609.344, 3000.0, 5000.0, 10000.0, 21097.5, 42195.0)

    /**
     * Fastest time to cover [targetMeters] inside the series. Window ends or starts are linearly interpolated, so the
     * optimum is found whether it begins or ends on a sample. A window is invalid if it spans a sample gap longer than [maxGapSec].
     */
    fun fastestForDistance(series: List<DistancePoint>, targetMeters: Double, maxGapSec: Double = 10.0): Metric<BestEffort> {
        require(targetMeters > 0)
        if (series.size < 2) return insufficient("fewer than two distance samples", "distance series")
        val total = series.last().distM - series.first().distM
        if (total < targetMeters) return insufficient("recorded distance ${"%.1f".format(total)} m is shorter than the ${targetMeters} m target", "distance >= $targetMeters m")
        val t = series.map { it.tSec }; val d = series.map { it.distM }
        var best: BestEffort? = null
        fun consider(s: Double, e: Double) {
            if (e <= s || !gapFree(t, s, e, maxGapSec)) return
            if (best == null || e - s < best!!.durationSec) best = BestEffort(targetMeters, e - s, s, e)
        }
        for (i in series.indices) {
            val e = earliestTimeAtOrAbove(t, d, d[i] + targetMeters); if (e != null) consider(t[i], e)
            val s = latestTimeAtOrBelow(t, d, d[i] - targetMeters); if (s != null) consider(s, t[i])
        }
        val b = best ?: return insufficient("every window of $targetMeters m spans a data gap longer than $maxGapSec s", "continuous distance samples")
        return Metric.Value(b, Quality(1.0, Confidence.HIGH, VERSION))
    }

    private fun gapFree(t: List<Double>, s: Double, e: Double, maxGap: Double): Boolean {
        for (k in 1 until t.size) if (t[k] > s && t[k - 1] < e && t[k] - t[k - 1] > maxGap + 1e-9) return false
        return true
    }

    private fun earliestTimeAtOrAbove(t: List<Double>, d: List<Double>, v: Double): Double? {
        val k = d.indexOfFirst { it >= v - 1e-9 }
        if (k < 0) return null
        if (k == 0) return t[0]
        return t[k - 1] + (v - d[k - 1]) / (d[k] - d[k - 1]) * (t[k] - t[k - 1])
    }

    private fun latestTimeAtOrBelow(t: List<Double>, d: List<Double>, v: Double): Double? {
        val k = d.indexOfLast { it <= v + 1e-9 }
        if (k < 0 || d.first() > v + 1e-9) return null
        if (k == d.lastIndex || d[k + 1] - d[k] <= 0) return t[k]
        return t[k] + (v - d[k]) / (d[k + 1] - d[k]) * (t[k + 1] - t[k])
    }

    /**
     * Highest mean of a held stream (power, heart rate, speed) over any window of exactly [durationSec] that is fully
     * covered by data. Because the window mean is piecewise linear in the start time, only windows that start or end at
     * a segment boundary need to be evaluated.
     */
    fun bestMean(segments: List<Seg>, durationSec: Double): Metric<BestMean> {
        require(durationSec > 0)
        val runs = contiguousRuns(segments)
        var best: BestMean? = null
        for (run in runs) {
            if (run.last().end - run.first().start < durationSec - 1e-9) continue
            val cum = DoubleArray(run.size + 1)
            for (i in run.indices) cum[i + 1] = cum[i] + run[i].a * run[i].length
            fun integral(x: Double): Double {
                var lo = 0; var hi = run.lastIndex
                while (lo < hi) { val mid = (lo + hi + 1) / 2; if (run[mid].start <= x) lo = mid else hi = mid - 1 }
                return cum[lo] + run[lo].a * (x - run[lo].start)
            }
            val starts = run.map { it.start } + run.map { it.end - durationSec }
            for (s in starts) {
                if (s < run.first().start - 1e-9 || s + durationSec > run.last().end + 1e-9) continue
                val mean = (integral(minOf(s + durationSec, run.last().end)) - integral(maxOf(s, run.first().start))) / durationSec
                if (best == null || mean > best!!.mean) best = BestMean(durationSec, mean, s)
            }
        }
        val b = best ?: return insufficient("no gap-free window of $durationSec s", "continuous samples for $durationSec s")
        return Metric.Value(b, Quality(1.0, Confidence.HIGH, VERSION))
    }

    private fun contiguousRuns(segs: List<Seg>): List<List<Seg>> {
        val runs = ArrayList<MutableList<Seg>>()
        for (s in segs.sortedBy { it.start }) {
            val cur = runs.lastOrNull()
            if (cur != null && kotlin.math.abs(cur.last().end - s.start) < 1e-9) cur += s else runs += mutableListOf(s)
        }
        return runs
    }
}

data class PersonalRecord(val key: String, val value: Double, val previousBest: Double?, val isFirst: Boolean)

object PersonalRecords {
    /** A candidate is a record only if strictly better than the previous best; a key with no history is flagged [PersonalRecord.isFirst]. */
    fun detect(candidates: Map<String, Double>, previousBest: Map<String, Double>, higherIsBetter: Boolean): List<PersonalRecord> =
        candidates.mapNotNull { (k, v) ->
            val prev = previousBest[k]
            when {
                prev == null -> PersonalRecord(k, v, null, true)
                (higherIsBetter && v > prev) || (!higherIsBetter && v < prev) -> PersonalRecord(k, v, prev, false)
                else -> null
            }
        }.sortedBy { it.key }
}
