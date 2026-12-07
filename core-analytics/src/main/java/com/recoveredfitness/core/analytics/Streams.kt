package com.recoveredfitness.core.analytics

/** One observation of a sensor stream. [value] is null when the sensor reported no reading (missing, never zero-filled). */
data class Sample(val tSec: Double, val value: Double?)

/** A half-open interval [start, end) over which a stream value is held. [b] is the second stream's value for paired segments. */
data class Seg(val start: Double, val end: Double, val a: Double, val b: Double = Double.NaN) {
    val length: Double get() = end - start
}

/**
 * Sample-and-hold semantics shared by all stream metrics (docs/algorithms/training-analytics.md):
 * a sample holds its value from its timestamp until the next sample or [maxGapSec] later, whichever is first, and never
 * past the stream end. Time not covered by a segment is missing data and is excluded, not interpolated.
 */
object Streams {
    fun segments(samples: List<Sample>, maxGapSec: Double, endSec: Double): List<Seg> {
        require(maxGapSec > 0) { "maxGapSec must be positive" }
        val out = ArrayList<Seg>()
        for (i in samples.indices) {
            val s = samples[i]
            if (i > 0) require(s.tSec > samples[i - 1].tSec) { "sample times must be strictly increasing" }
            val v = s.value ?: continue
            if (!v.isFinite()) continue
            val next = if (i + 1 < samples.size) samples[i + 1].tSec else endSec
            val end = minOf(next, s.tSec + maxGapSec, endSec)
            if (end > s.tSec) out += Seg(s.tSec, end, v)
        }
        return out
    }

    fun clip(segs: List<Seg>, from: Double, to: Double): List<Seg> =
        segs.mapNotNull { val st = maxOf(it.start, from); val en = minOf(it.end, to); if (en > st) it.copy(start = st, end = en) else null }

    /** Removes [excluded] intervals (for example pauses) from the segments. */
    fun subtract(segs: List<Seg>, excluded: List<ClosedFloatingPointRange<Double>>): List<Seg> {
        var current = segs
        for (ex in excluded) {
            current = current.flatMap { s ->
                if (ex.endInclusive <= s.start || ex.start >= s.end) listOf(s)
                else listOfNotNull(
                    if (ex.start > s.start) s.copy(end = ex.start) else null,
                    if (ex.endInclusive < s.end) s.copy(start = ex.endInclusive) else null
                )
            }
        }
        return current
    }

    /** Overlap of two stream segment lists; each result carries both held values (a from [x], b from [y]). */
    fun intersect(x: List<Seg>, y: List<Seg>): List<Seg> {
        val out = ArrayList<Seg>()
        var i = 0; var j = 0
        while (i < x.size && j < y.size) {
            val st = maxOf(x[i].start, y[j].start); val en = minOf(x[i].end, y[j].end)
            if (en > st) out += Seg(st, en, x[i].a, y[j].a)
            if (x[i].end < y[j].end) i++ else j++
        }
        return out
    }

    fun covered(segs: List<Seg>): Double = segs.sumOf { it.length }

    fun weightedMean(segs: List<Seg>): Double? {
        val total = covered(segs)
        return if (total > 0) segs.sumOf { it.a * it.length } / total else null
    }
}
