package com.recoveredfitness.core.analytics

import kotlin.math.floor
import kotlin.math.pow

data class NormalizedPowerResult(val normalizedPower: Double, val averagePower: Double, val variabilityIndex: Double, val windowSeconds: Int)

/**
 * Cycling power analysis over held power segments (`power/1`). Pauses must already be removed from the segments, so a rolling window never spans a pause.
 */
object PowerMetrics {
    const val VERSION = "power/1"
    const val ROLLING_SEC = 30
    /** Normalized power is not defined for short efforts, so fewer valid rolling windows than this gives no number (Coggan and Allen 2010 use 20 minute scale rides). */
    const val MIN_WINDOWS = 1200

    /**
     * Normalized power: the 30 s rolling mean of 1 s power, raised to the 4th power, averaged, and the 4th root taken. Each 1 s bin must be fully
     * covered by data. A window with a missing bin is skipped, never filled with zero. Variability index is NP divided by the time-weighted mean power.
     */
    fun normalizedPower(segments: List<Seg>, minWindows: Int = MIN_WINDOWS): Metric<NormalizedPowerResult> {
        if (segments.isEmpty()) return insufficient("no power recorded", "power samples")
        val end = floor(segments.maxOf { it.end }).toInt()
        val bins = arrayOfNulls<Double>(end.coerceAtLeast(0))
        val sorted = segments.sortedBy { it.start }
        var j = 0
        for (k in bins.indices) {
            var covered = 0.0; var sum = 0.0
            while (j < sorted.size && sorted[j].end <= k) j++
            var i = j
            while (i < sorted.size && sorted[i].start < k + 1) {
                val lo = maxOf(sorted[i].start, k.toDouble()); val hi = minOf(sorted[i].end, k + 1.0)
                if (hi > lo) { covered += hi - lo; sum += sorted[i].a * (hi - lo) }
                i++
            }
            if (covered >= 1.0 - 1e-9) bins[k] = sum / covered
        }
        var windows = 0; var fourth = 0.0
        var run = 0; var runSum = 0.0
        val window = ArrayDeque<Double>()
        for (b in bins) {
            if (b == null) { window.clear(); runSum = 0.0; run = 0; continue }
            window.addLast(b); runSum += b
            if (window.size > ROLLING_SEC) runSum -= window.removeFirst()
            if (window.size == ROLLING_SEC) { val mean = runSum / ROLLING_SEC; fourth += mean.pow(4); windows++ }
        }
        if (windows < minWindows) return insufficient("only $windows s of gap-free 30 s windows, at least $minWindows s are needed", "continuous power for $minWindows s")
        val np = (fourth / windows).pow(0.25)
        val avg = Streams.weightedMean(segments) ?: return insufficient("no power recorded", "power samples")
        if (avg <= 0.0) return insufficient("average power is zero", "power above zero")
        val totalSec = Streams.covered(segments)
        val coverage = (windows.toDouble() / totalSec).coerceAtMost(1.0)
        return Metric.Value(NormalizedPowerResult(np, avg, np / avg, windows), Quality(coverage, confidenceFromCoverage(coverage), VERSION,
            listOf("rolling windows never span a gap or a pause; windows with missing seconds are skipped")))
    }
}
