package com.recoveredfitness.core.recording

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.Split
import java.util.UUID
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

enum class RecordingState { IDLE, RECORDING, PAUSED, STOPPED }

/**
 * Every event carries a wall-clock time (for display and anchors) and a monotonic time (for durations).
 * The monotonic clock is only comparable within one boot; [Restore] handles process restarts and reboots.
 */
sealed interface RecordingEvent {
    data class Start(val type: ActivityType, val atMillis: Long, val monotonicAtMillis: Long = atMillis, val bootId: String? = null) : RecordingEvent
    data class Pause(val atMillis: Long, val monotonicAtMillis: Long = atMillis, val type: PauseType = PauseType.MANUAL) : RecordingEvent
    data class Resume(val atMillis: Long, val monotonicAtMillis: Long = atMillis) : RecordingEvent
    data class Stop(val atMillis: Long, val monotonicAtMillis: Long = atMillis) : RecordingEvent
    data class Sample(val point: GeoPoint, val monotonicAtMillis: Long? = null, val receivedAtMillis: Long = point.timestampMillis) : RecordingEvent
    /** Recovery after the process or device restarted. [bootId] identifies the current boot, null when unknown. */
    data class Restore(val atMillis: Long, val monotonicAtMillis: Long, val bootId: String?) : RecordingEvent
    object RestoreInterrupted : RecordingEvent
}

data class RecordingSnapshot(
    val state: RecordingState,
    val activityType: ActivityType? = null,
    val startedAtMillis: Long? = null,
    val endedAtMillis: Long? = null,
    /** Sum of closed pause intervals of every type. */
    val pausedAccumulatedMillis: Long = 0,
    val pauseStartedAtMillis: Long? = null,
    val pauseStartedAtElapsedRealtimeMillis: Long? = null,
    val points: List<GeoPoint> = persistentListOf(),
    val breakBeforeSourceIndices: Set<Int> = emptySet(),
    val sessionId: String? = null,
    val interruptionRecoverable: Boolean = false,
    val segments: List<RecordingSegment> = emptyList(),
    val pauses: List<PauseInterval> = emptyList(),
    val discontinuities: List<Discontinuity> = emptyList(),
    /** Boot in which the monotonic values of the open segment or pause were taken. Null means unknown. */
    val bootId: String? = null,
    /** Last event or sample seen, used to bound the gap when the process dies. */
    val anchorAtMillis: Long? = null,
    val anchorMonotonicMillis: Long? = null,
    val measurementVersion: String = ActivityProvenance.METHOD_VERSION
) {
    private val openSegment: RecordingSegment? get() = segments.lastOrNull()?.takeIf { it.activeMillis == null }
    private val openPause: PauseInterval? get() = pauses.lastOrNull()?.takeIf { it.durationMillis == null }

    val timing: ActivityTiming get() = ActivityTiming(segments, pauses, discontinuities)

    /** Time spent advancing, from monotonic durations. */
    fun activeMillisAt(monotonicNowMillis: Long): Long {
        val closed = segments.sumOf { it.activeMillis ?: 0L }
        val open = if (state == RecordingState.RECORDING) openSegment?.let { (monotonicNowMillis - it.startedMonotonicMillis).coerceAtLeast(0) } ?: 0L else 0L
        return closed + open
    }

    fun pausedMillisAt(monotonicNowMillis: Long): Long {
        val open = if (state == RecordingState.PAUSED) openPause?.let { (monotonicNowMillis - it.startedMonotonicMillis).coerceAtLeast(0) } ?: 0L else 0L
        return pausedAccumulatedMillis + open
    }

    /** Elapsed recording time (active plus paused) from monotonic durations. A wall clock jump does not change it. */
    fun elapsedMillisAt(nowMillis: Long, monotonicNowMillis: Long = nowMillis): Long {
        if (startedAtMillis == null) return 0
        return activeMillisAt(monotonicNowMillis) + pausedMillisAt(monotonicNowMillis)
    }
}

internal fun RecordingSnapshot.calculationPolicy(): CalculationPolicy =
    CalculationPolicy.forActivity(activityType ?: ActivityType.OTHER).copy(adaptive = measurementVersion == ActivityProvenance.METHOD_VERSION)

class RecordingStateMachine(initial: RecordingSnapshot = RecordingSnapshot(RecordingState.IDLE)) {
    var snapshot: RecordingSnapshot = initial
        private set
    private var accumulator = rebuildAccumulator(initial)

    /** O(1) live metrics maintained incrementally per accepted sample. */
    fun liveMetrics(): ActivityMetrics = accumulator.metrics()
    fun accepts(point: GeoPoint): Boolean = accumulator.accepts(point, snapshot.points.size in snapshot.breakBeforeSourceIndices)
    val routeBreaks: Set<Int> get() = accumulator.routeBreaks
    val liveSpeed: Double? get() = accumulator.liveSpeedMetersPerSecond.takeIf {
        snapshot.state == RecordingState.RECORDING && snapshot.points.size !in snapshot.breakBeforeSourceIndices
    }
    fun liveSplits(): List<Split> = accumulator.splits()
    val liveRejectedPointCount: Int get() = accumulator.rejectedCount
    val liveAcceptedPointCount: Int get() = accumulator.acceptedCount

    fun transition(event: RecordingEvent): RecordingSnapshot {
        snapshot = when (event) {
            is RecordingEvent.Start -> {
                require(snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED) { "recording already active" }
                accumulator = ActivityAccumulator(CalculationPolicy.forActivity(event.type))
                RecordingSnapshot(
                    RecordingState.RECORDING, event.type, event.atMillis, sessionId = UUID.randomUUID().toString(),
                    segments = listOf(RecordingSegment(0, event.atMillis, event.monotonicAtMillis)),
                    bootId = event.bootId, anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis
                )
            }
            is RecordingEvent.Pause -> {
                require(snapshot.state == RecordingState.RECORDING) { "only an active recording can pause" }
                val s = snapshot
                s.copy(
                    state = RecordingState.PAUSED,
                    pauseStartedAtMillis = event.atMillis,
                    pauseStartedAtElapsedRealtimeMillis = event.monotonicAtMillis,
                    segments = closeSegment(s.segments, event.atMillis, event.monotonicAtMillis),
                    pauses = s.pauses + PauseInterval(s.pauses.size, event.type, event.atMillis, event.monotonicAtMillis),
                    anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis
                )
            }
            is RecordingEvent.Resume -> {
                require(snapshot.state == RecordingState.PAUSED) { "only a paused recording can resume" }
                val s = snapshot
                val closed = closePause(s.pauses, event.atMillis, event.monotonicAtMillis)
                s.copy(
                    state = RecordingState.RECORDING,
                    pausedAccumulatedMillis = closed.sumOf { it.durationMillis ?: 0L },
                    pauseStartedAtMillis = null,
                    pauseStartedAtElapsedRealtimeMillis = null,
                    breakBeforeSourceIndices = s.breakBeforeSourceIndices + s.points.size,
                    segments = s.segments + RecordingSegment(s.segments.size, event.atMillis, event.monotonicAtMillis),
                    pauses = closed,
                    anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis
                )
            }
            is RecordingEvent.Stop -> {
                require(snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED) { "no active recording to stop" }
                val s = snapshot
                val segments = if (s.state == RecordingState.RECORDING) closeSegment(s.segments, event.atMillis, event.monotonicAtMillis) else s.segments
                val pauses = if (s.state == RecordingState.PAUSED) closePause(s.pauses, event.atMillis, event.monotonicAtMillis) else s.pauses
                s.copy(
                    state = RecordingState.STOPPED, endedAtMillis = event.atMillis,
                    pausedAccumulatedMillis = pauses.sumOf { it.durationMillis ?: 0L },
                    pauseStartedAtMillis = null, pauseStartedAtElapsedRealtimeMillis = null, interruptionRecoverable = false,
                    segments = segments, pauses = pauses,
                    anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis
                )
            }
            is RecordingEvent.Sample -> {
                val s = snapshot
                if (s.state == RecordingState.RECORDING) {
                    val index = s.points.size
                    accumulator.add(event.point, s.breakBeforeSourceIndices.contains(index))
                    val list = (s.points as? PersistentList<GeoPoint> ?: s.points.toPersistentList()).add(event.point)
                    s.copy(
                        points = list,
                        anchorAtMillis = if (event.monotonicAtMillis != null) maxOf(s.anchorAtMillis ?: 0L, event.receivedAtMillis) else s.anchorAtMillis,
                        anchorMonotonicMillis = event.monotonicAtMillis ?: s.anchorMonotonicMillis
                    )
                } else s
            }
            is RecordingEvent.Restore -> restore(event)
            RecordingEvent.RestoreInterrupted -> {
                require(snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED) { "no interrupted recording to restore" }
                snapshot.copy(interruptionRecoverable = true)
            }
        }
        return snapshot
    }

    private fun restore(event: RecordingEvent.Restore): RecordingSnapshot {
        val s = snapshot
        require(s.state == RecordingState.RECORDING || s.state == RecordingState.PAUSED) { "no interrupted recording to restore" }
        val anchorWall = s.anchorAtMillis ?: s.startedAtMillis ?: event.atMillis
        val anchorMono = s.anchorMonotonicMillis
        val sameBoot = s.bootId != null && s.bootId == event.bootId && anchorMono != null && event.monotonicAtMillis >= anchorMono
        val gap = if (sameBoot) event.monotonicAtMillis - anchorMono!! else (event.atMillis - anchorWall).coerceAtLeast(0)
        val kind = if (sameBoot) DiscontinuityKind.PROCESS_RESTART else DiscontinuityKind.REBOOT
        val detail = if (sameBoot) "process restarted, gap measured on monotonic clock" else "monotonic clock not comparable, gap measured on wall clock and may be inexact"
        val marker = Discontinuity(event.atMillis, kind, gap, detail)
        return if (s.state == RecordingState.RECORDING) {
            val open = s.segments.lastOrNull()?.takeIf { it.activeMillis == null }
            val closedSegments = if (open == null) s.segments else s.segments.dropLast(1) + open.copy(
                endedAtMillis = anchorWall,
                activeMillis = if (anchorMono != null && anchorMono >= open.startedMonotonicMillis)
                    anchorMono - open.startedMonotonicMillis else (anchorWall - open.startedAtMillis).coerceAtLeast(0)
            )
            val pause = PauseInterval(s.pauses.size, PauseType.SYSTEM, anchorWall, anchorMono ?: event.monotonicAtMillis, event.atMillis, gap)
            val pauses = s.pauses + pause
            s.copy(
                pauses = pauses,
                pausedAccumulatedMillis = pauses.sumOf { it.durationMillis ?: 0L },
                segments = closedSegments + RecordingSegment(closedSegments.size, event.atMillis, event.monotonicAtMillis),
                breakBeforeSourceIndices = s.breakBeforeSourceIndices + s.points.size,
                discontinuities = s.discontinuities + marker,
                bootId = event.bootId, anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis,
                interruptionRecoverable = true
            )
        } else {
            val pauses = if (sameBoot) s.pauses else {
                val open = s.pauses.lastOrNull()?.takeIf { it.durationMillis == null }
                if (open == null) s.pauses else s.pauses.dropLast(1) + open.copy(
                    startedMonotonicMillis = event.monotonicAtMillis - (event.atMillis - open.startedAtMillis).coerceAtLeast(0)
                )
            }
            s.copy(
                pauses = pauses,
                pauseStartedAtElapsedRealtimeMillis = pauses.lastOrNull()?.takeIf { it.durationMillis == null }?.startedMonotonicMillis,
                discontinuities = s.discontinuities + marker,
                bootId = event.bootId, anchorAtMillis = event.atMillis, anchorMonotonicMillis = event.monotonicAtMillis,
                interruptionRecoverable = true
            )
        }
    }

    private fun closeSegment(segments: List<RecordingSegment>, atMillis: Long, monotonicAtMillis: Long): List<RecordingSegment> {
        val open = segments.lastOrNull()?.takeIf { it.activeMillis == null } ?: return segments
        return segments.dropLast(1) + open.copy(endedAtMillis = atMillis, activeMillis = (monotonicAtMillis - open.startedMonotonicMillis).coerceAtLeast(0))
    }

    private fun closePause(pauses: List<PauseInterval>, atMillis: Long, monotonicAtMillis: Long): List<PauseInterval> {
        val open = pauses.lastOrNull()?.takeIf { it.durationMillis == null } ?: return pauses
        return pauses.dropLast(1) + open.copy(endedAtMillis = atMillis, durationMillis = (monotonicAtMillis - open.startedMonotonicMillis).coerceAtLeast(0))
    }

    private companion object {
        fun rebuildAccumulator(snapshot: RecordingSnapshot): ActivityAccumulator {
            val acc = ActivityAccumulator(snapshot.calculationPolicy())
            snapshot.points.forEachIndexed { i, p -> acc.add(p, snapshot.breakBeforeSourceIndices.contains(i)) }
            return acc
        }
    }
}
