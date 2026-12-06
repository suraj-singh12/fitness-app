package com.recoveredfitness.core.sensors

data class TimedHeartRate(val timestampMillis: Long, val beatsPerMinute: Int)
data class HeartRateSummary(
    val sampleCount: Int,
    val averageBeatsPerMinute: Double,
    val maximumBeatsPerMinute: Int,
    val timeInZoneMillis: Map<Int, Long>,
    val referenceMaximumBeatsPerMinute: Int
)

object HeartRateAnalytics {
    /**
     * Zone boundaries are simple fractions of a caller-supplied or configurable reference maximum.
     * The default 190 bpm is a conservative engineering default, not a medical or proprietary estimate.
     */
    fun summarize(samples: List<TimedHeartRate>, referenceMaximumBeatsPerMinute: Int = 190): HeartRateSummary {
        if (samples.isEmpty()) return HeartRateSummary(0, 0.0, 0, emptyMap(), referenceMaximumBeatsPerMinute)
        val zones = mutableMapOf(1 to 0L, 2 to 0L, 3 to 0L, 4 to 0L, 5 to 0L)
        val sorted = samples.sortedBy { it.timestampMillis }
        for (i in sorted.indices) {
            val end = sorted.getOrNull(i + 1)?.timestampMillis ?: sorted[i].timestampMillis + 1_000
            val duration = (end - sorted[i].timestampMillis).coerceIn(0, 10_000)
            val fraction = sorted[i].beatsPerMinute.toDouble() / referenceMaximumBeatsPerMinute
            val zone = when {
                fraction < 0.60 -> 1; fraction < 0.70 -> 2; fraction < 0.80 -> 3; fraction < 0.90 -> 4; else -> 5
            }
            zones[zone] = (zones[zone] ?: 0L) + duration
        }
        return HeartRateSummary(samples.size, samples.map { it.beatsPerMinute }.average(), samples.maxOf { it.beatsPerMinute }, zones.filterValues { it > 0 }, referenceMaximumBeatsPerMinute)
    }
}
