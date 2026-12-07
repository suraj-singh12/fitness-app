package com.recoveredfitness.core.analytics

data class DriftResult(val firstHalfMean: Double, val secondHalfMean: Double, val driftPercent: Double)
data class DecouplingResult(val firstEfficiency: Double, val secondEfficiency: Double, val decouplingPercent: Double)
data class EfficiencyResult(val efficiency: Double, val meanOutput: Double, val meanHr: Double)

/** Analysis window rules shared by drift, decoupling and efficiency. All times are active seconds. */
data class SteadyWindow(
    val startSec: Double,
    val endSec: Double,
    val warmupSec: Double = 600.0,
    val minAnalysisSec: Double = 1200.0,
    val minCoverage: Double = 0.8,
    val excluded: List<ClosedFloatingPointRange<Double>> = emptyList()
)

object Physiology {
    const val VERSION = "physiology/1"

    private fun bounds(w: SteadyWindow): Triple<Double, Double, Double>? {
        val s = w.startSec + w.warmupSec
        return if (w.endSec - s < w.minAnalysisSec) null else Triple(s, (s + w.endSec) / 2, w.endSec)
    }

    private fun tooShort(w: SteadyWindow) = insufficient("analysis window after ${w.warmupSec.toInt()} s warm-up is shorter than ${w.minAnalysisSec.toInt()} s", "steady-state duration")

    /** Cardiac drift: (mean HR second half - first half) / first half * 100 over [window] after warm-up, halves split at the time midpoint. */
    fun heartRateDrift(hr: List<Seg>, window: SteadyWindow): Metric<DriftResult> {
        val (s, m, e) = bounds(window) ?: return tooShort(window)
        val h1 = Streams.subtract(Streams.clip(hr, s, m), window.excluded); val h2 = Streams.subtract(Streams.clip(hr, m, e), window.excluded)
        val c1 = Streams.covered(h1) / (m - s); val c2 = Streams.covered(h2) / (e - m)
        if (minOf(c1, c2) < window.minCoverage) return insufficient("heart rate coverage ${"%.0f".format(minOf(c1, c2) * 100)}% in a half is below threshold", "heart rate samples")
        val a = Streams.weightedMean(h1)!!; val b = Streams.weightedMean(h2)!!
        val cov = minOf(c1, c2)
        return Metric.Value(DriftResult(a, b, (b - a) / a * 100), Quality(cov, confidenceFromCoverage(cov), VERSION, listOf("assumes steady effort; heat, hydration and terrain also move HR")))
    }

    /** Aerobic efficiency: mean output / mean HR over paired covered time after warm-up (m/s per bpm for speed, W per bpm for power). */
    fun aerobicEfficiency(hr: List<Seg>, output: List<Seg>, window: SteadyWindow): Metric<EfficiencyResult> {
        val (s, _, e) = bounds(window) ?: return tooShort(window)
        val paired = Streams.subtract(Streams.clip(Streams.intersect(output, hr), s, e), window.excluded)
        val cov = Streams.covered(paired) / (e - s)
        if (cov < window.minCoverage) return insufficient("paired heart rate and output cover ${"%.0f".format(cov * 100)}% of the window", "heart rate samples", "output samples")
        val (mo, mh) = pairedMeans(paired)
        return Metric.Value(EfficiencyResult(mo / mh, mo, mh), Quality(cov, confidenceFromCoverage(cov), VERSION))
    }

    /** Aerobic decoupling (Friel): EF per half, decoupling % = (EF1 - EF2) / EF1 * 100. Uses mean output, not normalized power; no terrain correction. */
    fun aerobicDecoupling(hr: List<Seg>, output: List<Seg>, window: SteadyWindow): Metric<DecouplingResult> {
        val (s, m, e) = bounds(window) ?: return tooShort(window)
        val p = Streams.intersect(output, hr)
        val p1 = Streams.subtract(Streams.clip(p, s, m), window.excluded); val p2 = Streams.subtract(Streams.clip(p, m, e), window.excluded)
        val cov = minOf(Streams.covered(p1) / (m - s), Streams.covered(p2) / (e - m))
        if (cov < window.minCoverage) return insufficient("paired heart rate and output cover ${"%.0f".format(cov * 100)}% of a half", "heart rate samples", "output samples")
        val (o1, h1) = pairedMeans(p1); val (o2, h2) = pairedMeans(p2)
        val ef1 = o1 / h1; val ef2 = o2 / h2
        return Metric.Value(DecouplingResult(ef1, ef2, (ef1 - ef2) / ef1 * 100), Quality(cov, confidenceFromCoverage(cov), VERSION, listOf("steady-state assumption; unreliable on variable terrain or intervals")))
    }

    private fun pairedMeans(p: List<Seg>): Pair<Double, Double> {
        val t = Streams.covered(p)
        return Pair(p.sumOf { it.a * it.length } / t, p.sumOf { it.b * it.length } / t)
    }
}
