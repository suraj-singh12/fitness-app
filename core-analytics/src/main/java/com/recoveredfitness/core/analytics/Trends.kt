package com.recoveredfitness.core.analytics

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.sqrt

/** A day with a known load. Days absent from the history map are UNKNOWN (missing history), which is not the same as [Rest]. */
sealed interface DayLoad {
    object Rest : DayLoad
    data class Load(val value: Double) : DayLoad
}

enum class DayStatus { LOAD, REST, UNKNOWN }
data class TrendPoint(val date: LocalDate, val value: Double?, val status: DayStatus)
data class TrendSeries(val points: List<TrendPoint>, val knownDays: Int, val unknownDays: Int, val tauDays: Double)

object LoadTrends {
    const val VERSION = "trend/1"

    /**
     * Exponentially weighted average x_t = x_{t-1} + (L_t - x_{t-1}) * (1 - exp(-1/tau)). Rest days apply L=0. Unknown days
     * carry the state forward unchanged and are flagged, because inventing a zero would understate load. The series starts
     * at the first known day with state [initial]. Descriptive trend only, not a readiness or injury prediction.
     */
    fun ewma(history: Map<LocalDate, DayLoad>, from: LocalDate, to: LocalDate, tauDays: Double, initial: Double = 0.0): Metric<TrendSeries> {
        require(tauDays > 0 && !to.isBefore(from))
        val alpha = 1 - exp(-1 / tauDays)
        var state: Double? = null
        val points = ArrayList<TrendPoint>()
        var known = 0
        var day = from
        while (!day.isAfter(to)) {
            val entry = history[day]
            if (entry == null) points += TrendPoint(day, state, DayStatus.UNKNOWN)
            else {
                val load = if (entry is DayLoad.Load) entry.value else 0.0
                val prev = state ?: initial
                state = prev + (load - prev) * alpha
                known++
                points += TrendPoint(day, state, if (entry is DayLoad.Load) DayStatus.LOAD else DayStatus.REST)
            }
            day = day.plusDays(1)
        }
        if (known == 0) return insufficient("no known training days in range", "daily load history")
        val total = ChronoUnit.DAYS.between(from, to).toInt() + 1
        val coverage = known.toDouble() / total
        val firstKnown = points.first { it.status != DayStatus.UNKNOWN }.date
        val span = ChronoUnit.DAYS.between(firstKnown, to) + 1
        val conf = when {
            coverage >= 0.9 && span >= 2 * tauDays -> Confidence.HIGH
            coverage >= 0.7 && span >= tauDays -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        return Metric.Value(TrendSeries(points, known, total - known, tauDays), Quality(coverage, conf, VERSION, listOf("seeded with initial=$initial at first known day; early values reflect warm-up")))
    }

    /** Acute (tau 7 d) and chronic (tau 42 d) defaults follow common practice; they are parameters, not physiology. */
    const val ACUTE_TAU_DAYS = 7.0
    const val CHRONIC_TAU_DAYS = 42.0

    data class MonotonyStrain(val weeklyLoad: Double, val monotony: Double, val strain: Double)

    /** Foster (2001): monotony = mean / SD (sample SD, n-1) of 7 daily loads, strain = weekly load * monotony. Rest days count as 0; any unknown day makes it insufficient. */
    fun monotonyStrain(history: Map<LocalDate, DayLoad>, lastDay: LocalDate): Metric<MonotonyStrain> {
        val days = (0..6).map { lastDay.minusDays(it.toLong()) }
        val unknown = days.filter { history[it] == null }
        if (unknown.isNotEmpty()) return Metric.Insufficient("${unknown.size} of 7 days have no recorded history", unknown.sorted().map { it.toString() })
        val loads = days.map { (history[it] as? DayLoad.Load)?.value ?: 0.0 }
        val mean = loads.average()
        val sd = sqrt(loads.sumOf { (it - mean) * (it - mean) } / 6)
        if (sd == 0.0) return insufficient("zero variance across the week, monotony undefined", "load variation")
        val m = mean / sd
        return Metric.Value(MonotonyStrain(loads.sum(), m, loads.sum() * m), Quality(1.0, Confidence.HIGH, VERSION))
    }
}
