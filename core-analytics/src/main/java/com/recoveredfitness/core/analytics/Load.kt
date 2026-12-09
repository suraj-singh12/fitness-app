package com.recoveredfitness.core.analytics

import kotlin.math.exp

enum class Sex { MALE, FEMALE }

/** Zone model by ascending upper bounds in the stream's own unit. Index 0 is below the first bound; the last zone is open-ended. */
data class ZoneModel(val name: String, val upperBounds: List<Double>) {
    init { require(upperBounds.isNotEmpty() && upperBounds.zipWithNext().all { (a, b) -> a < b }) { "bounds must be strictly ascending" } }
    val zoneCount: Int get() = upperBounds.size + 1
    fun zoneOf(value: Double): Int = upperBounds.indexOfFirst { value < it }.let { if (it < 0) upperBounds.size else it }

    companion object {
        /** Edwards five-zone scheme: index 0 is under 50% HRmax, indexes 1..5 are 50-60, 60-70, 70-80, 80-90 and 90-100%+ of HRmax. */
        fun heartRateFromMax(hrMax: Double) = ZoneModel("hr-pct-max", listOf(0.5, 0.6, 0.7, 0.8, 0.9).map { it * hrMax })

        /** Coggan seven-level power model: index 0..6 correspond to levels 1..7 (<55, 55-75, 75-90, 90-105, 105-120, 120-150, >150% FTP). */
        fun powerFromFtp(ftp: Double) = ZoneModel("power-pct-ftp", listOf(0.55, 0.75, 0.90, 1.05, 1.20, 1.50).map { it * ftp })

        /** Pace zones as fractions of a user-supplied threshold speed. Default fractions are an engineering default, not a published standard. */
        fun speedFromThreshold(thresholdMps: Double, fractions: List<Double> = listOf(0.75, 0.85, 0.95, 1.05)) =
            ZoneModel("speed-pct-threshold", fractions.map { it * thresholdMps })
    }
}

data class TimeInZones(val secondsPerZone: List<Double>, val coveredSec: Double)

object Zones {
    const val VERSION = "zones/1"
    fun timeInZones(segments: List<Seg>, model: ZoneModel): TimeInZones {
        val out = DoubleArray(model.zoneCount)
        segments.forEach { out[model.zoneOf(it.a)] += it.length }
        return TimeInZones(out.toList(), segments.sumOf { it.length })
    }
}

object TrainingLoad {
    const val VERSION = "load/1"

    /** Session RPE load (Foster 2001): CR10 rating times duration in minutes. */
    fun sessionRpe(rpe: Double?, durationSec: Double): Metric<Double> {
        if (rpe == null) return insufficient("no session RPE entered", "rpe")
        if (rpe !in 0.0..10.0) return insufficient("RPE must be on the 0 to 10 scale", "valid rpe")
        if (durationSec <= 0) return insufficient("no duration", "duration")
        return Metric.Value(rpe * durationSec / 60.0, Quality(1.0, Confidence.HIGH, VERSION, listOf("subjective rating supplied by the athlete")))
    }

    /** Edwards zone-weighted TRIMP (Edwards 1993): minutes in zones 1..5 weighted 1..5. Needs [minCoverage] of the window to have HR data. */
    fun edwardsTrimp(hr: List<Seg>, windowSec: Double, hrMax: Double?, minCoverage: Double = 0.8): Metric<Double> {
        if (hrMax == null) return insufficient("maximum heart rate unknown", "hrMax")
        return gated(hr, windowSec, minCoverage, "heart rate") { cov ->
            val tz = Zones.timeInZones(hr, ZoneModel.heartRateFromMax(hrMax))
            val v = tz.secondsPerZone.withIndex().sumOf { (z, s) -> z * s / 60.0 }
            Metric.Value(v, Quality(cov, confidenceFromCoverage(cov), VERSION, listOf("covers only time with heart rate data; uncovered time contributes zero")))
        }
    }

    const val BANISTER_VERSION = "banister-segment/2"

    /** Segment-weighted adaptation of Banister TRIMP, with the published coefficient pairs. */
    fun banisterTrimp(hr: List<Seg>, windowSec: Double, hrRest: Double?, hrMax: Double?, sex: Sex?, minCoverage: Double = 0.8): Metric<Double> {
        val missing = listOfNotNull("resting heart rate".takeIf { hrRest == null }, "maximum heart rate".takeIf { hrMax == null }, "profile coefficient selection".takeIf { sex == null })
        if (missing.isNotEmpty()) return Metric.Insufficient("Banister TRIMP needs athlete parameters", missing)
        if (!hrMax!!.isFinite() || !hrRest!!.isFinite() || hrRest <= 0.0 || hrMax <= hrRest)
            return insufficient("maximum heart rate must exceed a positive resting heart rate", "valid heart rates")
        val b = if (sex == Sex.MALE) 1.92 else 1.67
        val multiplier = if (sex == Sex.MALE) 0.64 else 0.86
        return gated(hr, windowSec, minCoverage, "heart rate") { cov ->
            val v = hr.sumOf { s ->
                val r = ((s.a - hrRest) / (hrMax - hrRest)).coerceIn(0.0, 1.0)
                s.length / 60.0 * r * multiplier * exp(b * r)
            }
            Metric.Value(v, Quality(cov, confidenceFromCoverage(cov), BANISTER_VERSION, listOf("Segment-weighted heart-rate reserve using the current athlete profile.")))
        }
    }

    private fun gated(segs: List<Seg>, windowSec: Double, minCoverage: Double, what: String, block: (Double) -> Metric<Double>): Metric<Double> {
        if (windowSec <= 0) return insufficient("empty analysis window", "duration")
        val cov = Streams.covered(segs) / windowSec
        if (cov < minCoverage) return insufficient("$what covers ${"%.0f".format(cov * 100)}% of the window, below the ${"%.0f".format(minCoverage * 100)}% threshold", "$what samples")
        return block(cov)
    }
}
