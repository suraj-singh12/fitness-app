package com.recoveredfitness.core.analytics

/** Position-derived distance sample: [distM] is cumulative gated distance and [tSec] is active (pause-compressed) time. */
data class DistancePoint(val tSec: Double, val distM: Double)

data class TimeInterval(val startSec: Double, val endSec: Double) { val durationSec: Double get() = endSec - startSec }

object Smoothing {
    const val VERSION = "smoothing/1"

    /** Centered time-window mean: output i averages non-missing samples with |t - t_i| <= windowSec / 2. Missing input stays missing when the window holds no reading. */
    fun movingAverage(samples: List<Sample>, windowSec: Double): List<Sample> {
        require(windowSec > 0) { "windowSec must be positive" }
        val half = windowSec / 2
        return samples.map { c ->
            val vals = samples.filter { kotlin.math.abs(it.tSec - c.tSec) <= half + 1e-9 }.mapNotNull { it.value }
            Sample(c.tSec, if (vals.isEmpty()) null else vals.sum() / vals.size)
        }
    }
}

object StationaryDetector {
    const val VERSION = "stationary/1"

    /**
     * Finds periods where interval speed stays below [speedThresholdMps] for at least [minDurationSec]. Intervals longer
     * than [maxGapSec] are unknown, break a run and are never reported as stationary.
     */
    fun detect(points: List<DistancePoint>, speedThresholdMps: Double = 0.3, minDurationSec: Double = 10.0, maxGapSec: Double = 10.0): List<TimeInterval> {
        val out = ArrayList<TimeInterval>()
        var runStart: Double? = null
        var runEnd = 0.0
        fun flush() { runStart?.let { if (runEnd - it >= minDurationSec) out += TimeInterval(it, runEnd) }; runStart = null }
        for (i in 1 until points.size) {
            val dt = points[i].tSec - points[i - 1].tSec
            require(dt > 0) { "times must be strictly increasing" }
            val still = dt <= maxGapSec && (points[i].distM - points[i - 1].distM) / dt < speedThresholdMps
            if (still) { if (runStart == null) runStart = points[i - 1].tSec; runEnd = points[i].tSec } else flush()
        }
        flush()
        return out
    }
}
