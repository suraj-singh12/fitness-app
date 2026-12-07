package com.recoveredfitness.core.recording

data class Lap(val index: Int, val startActiveMillis: Long, val activeMillis: Long, val distanceMeters: Double) {
    val averageSpeedMetersPerSecond: Double get() = if (activeMillis > 0) distanceMeters / (activeMillis / 1000.0) else 0.0
    val averagePaceSecondsPerKilometer: Double? get() = averageSpeedMetersPerSecond.takeIf { it > 0.0 }?.let { 1000.0 / it }
}

fun Lap.toActivityLap() = com.recoveredfitness.core.domain.ActivityLap(index, activeMillis, distanceMeters)

/**
 * Manual laps measured on active time and distance, so paused time never counts. A mark that arrives with no progress since the
 * previous mark (a double tap) is ignored, and the final partial lap can be closed at stop.
 */
class LapRecorder {
    private val closed = mutableListOf<Lap>()
    private var startMillis = 0L
    private var startMeters = 0.0
    val laps: List<Lap> get() = closed.toList()

    fun mark(activeMillis: Long, distanceMeters: Double): Lap? {
        val duration = activeMillis - startMillis
        if (duration < MIN_LAP_MILLIS || distanceMeters < startMeters) return null
        val lap = Lap(closed.size + 1, startMillis, duration, distanceMeters - startMeters)
        closed += lap; startMillis = activeMillis; startMeters = distanceMeters
        return lap
    }

    /** The lap in progress, or null when it has no length yet. */
    fun current(activeMillis: Long, distanceMeters: Double): Lap? =
        (activeMillis - startMillis).takeIf { it > 0 && distanceMeters >= startMeters }?.let { Lap(closed.size + 1, startMillis, it, distanceMeters - startMeters) }

    /** Continues after laps saved earlier (for example after the process restarted): the next lap starts where the last one ended. */
    fun restore(saved: List<Lap>) {
        reset()
        closed += saved.sortedBy { it.index }
        startMillis = closed.sumOf { it.activeMillis }
        startMeters = closed.sumOf { it.distanceMeters }
    }

    fun reset() { closed.clear(); startMillis = 0; startMeters = 0.0 }

    companion object { const val MIN_LAP_MILLIS = 2_000L }
}
