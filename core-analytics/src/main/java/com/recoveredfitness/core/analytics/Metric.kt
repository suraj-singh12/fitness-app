package com.recoveredfitness.core.analytics

/** Heuristic confidence label. Thresholds are documented per metric in docs/algorithms/training-analytics.md. */
enum class Confidence { HIGH, MEDIUM, LOW }

/** How trustworthy a computed value is: share of the analysis window backed by data, label, method version and caveats. */
data class Quality(val coverage: Double, val confidence: Confidence, val methodVersion: String, val notes: List<String> = emptyList())

/**
 * Result of every analytics function. Metrics never invent inputs: when required data is absent or too sparse the
 * result is [Insufficient] with a reason and the names of the missing inputs.
 */
sealed interface Metric<out T> {
    data class Value<T>(val value: T, val quality: Quality) : Metric<T>
    data class Insufficient(val reason: String, val missing: List<String> = emptyList()) : Metric<Nothing>
}

fun <T> Metric<T>.valueOrNull(): T? = (this as? Metric.Value<T>)?.value

internal fun insufficient(reason: String, vararg missing: String) = Metric.Insufficient(reason, missing.toList())

internal fun confidenceFromCoverage(coverage: Double): Confidence = when {
    coverage >= 0.95 -> Confidence.HIGH
    coverage >= 0.85 -> Confidence.MEDIUM
    else -> Confidence.LOW
}
