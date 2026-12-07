package com.recoveredfitness.core.analytics

/** One maximal effort: [durationSec] and the [amount] done in it (distance in metres for CS, work in joules for CP). */
data class MaxEffort(val durationSec: Double, val amount: Double)

/** Linear amount-time model amount = rate * t + reserve. For CS: rate = CS (m/s), reserve = D' (m). For CP: rate = CP (W), reserve = W' (J). */
data class TwoParameterFit(val rate: Double, val reserve: Double, val r2: Double, val effortCount: Int)

object CriticalModels {
    const val VERSION = "critical/1"

    private fun fit(efforts: List<MaxEffort>, minSec: Double, maxSec: Double, what: String): Metric<TwoParameterFit> {
        if (efforts.size < 3) return insufficient("need at least 3 maximal efforts, got ${efforts.size}", "$what efforts")
        val outside = efforts.filter { it.durationSec < minSec || it.durationSec > maxSec }
        if (outside.isNotEmpty()) return insufficient("efforts outside the $minSec to $maxSec s validity range", "$what efforts within range")
        if (efforts.maxOf { it.durationSec } / efforts.minOf { it.durationSec } < 1.5) return insufficient("effort durations too similar (longest/shortest < 1.5)", "efforts of differing duration")
        val n = efforts.size
        val mt = efforts.sumOf { it.durationSec } / n; val md = efforts.sumOf { it.amount } / n
        val sxx = efforts.sumOf { (it.durationSec - mt) * (it.durationSec - mt) }
        val sxy = efforts.sumOf { (it.durationSec - mt) * (it.amount - md) }
        val syy = efforts.sumOf { (it.amount - md) * (it.amount - md) }
        val rate = sxy / sxx; val reserve = md - rate * mt
        val r2 = if (syy == 0.0) 1.0 else sxy * sxy / (sxx * syy)
        if (rate <= 0 || reserve < 0) return insufficient("fit is physically implausible (rate=$rate, reserve=$reserve); efforts likely not maximal", "maximal efforts")
        val conf = when { r2 >= 0.995 && n >= 4 -> Confidence.HIGH; r2 >= 0.98 -> Confidence.MEDIUM; else -> Confidence.LOW }
        return Metric.Value(TwoParameterFit(rate, reserve, r2, n), Quality(1.0, conf, VERSION, listOf("two-parameter linear model; estimate depends on chosen durations")))
    }

    /** 2-parameter critical speed model, d = CS * t + D'. Not a critical power model (Monod and Scherrer 1965; Jones et al. 2019). Default validity 120 to 1200 s. */
    fun criticalSpeed(efforts: List<MaxEffort>, minSec: Double = 120.0, maxSec: Double = 1200.0) = fit(efforts, minSec, maxSec, "distance-time")

    /** Critical power from the linear work-time model W = CP * t + W'. Requires power-duration data; efforts are mean power * duration. */
    fun criticalPower(efforts: List<MaxEffort>, minSec: Double = 120.0, maxSec: Double = 1200.0) = fit(efforts, minSec, maxSec, "power-duration")
}
