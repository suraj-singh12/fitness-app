package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval

/** Select the algorithm and boundaries used at save time. Legacy activities keep their stored summary. */
class RecordedMeasurements(type: ActivityType, provenance: CalculationProvenance?) {
    val policy = CalculationPolicy.forActivity(type).copy(adaptive = provenance?.methodVersion == ActivityProvenance.METHOD_VERSION)
    private val storedBreaks = provenance?.parameters?.get("breakIndices")?.split(',')?.mapNotNull(String::toIntOrNull)?.toSet()

    fun breaks(points: List<GeoPoint>, pauses: List<PauseInterval>): Set<Int> = storedBreaks ?: pauses.mapNotNull { pause ->
        val end = pause.endedAtMillis ?: return@mapNotNull null
        points.indexOfFirst { it.timestampMillis >= end }.takeIf { it > 0 }
    }.toSet()
}
