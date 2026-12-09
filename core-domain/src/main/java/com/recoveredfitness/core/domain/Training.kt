package com.recoveredfitness.core.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class StepKind { WARMUP, WORK, RECOVERY, COOLDOWN, STEADY }

/** What the athlete is asked to hold during a step. [NONE] means the step has a length but no intensity target. */
enum class TargetKind { NONE, HEART_RATE_BPM, PACE_SECONDS_PER_KM, POWER_WATTS }

/** One step ends after [durationSeconds] or after [distanceMeters]; exactly one of them is set. */
data class WorkoutStep(
    val kind: StepKind,
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
    val targetKind: TargetKind = TargetKind.NONE,
    val targetLow: Double? = null,
    val targetHigh: Double? = null
) {
    init {
        require((durationSeconds != null) != (distanceMeters != null)) { "a step needs exactly one of duration or distance" }
        require(durationSeconds == null || durationSeconds > 0) { "duration must be positive" }
        require(distanceMeters == null || (distanceMeters > 0.0 && distanceMeters.isFinite())) { "distance must be positive" }
        if (targetKind == TargetKind.NONE) require(targetLow == null && targetHigh == null) { "a target range needs a target kind" }
        else require(targetLow != null && targetHigh != null && targetLow <= targetHigh && targetLow > 0.0) { "target range must be positive and ordered" }
    }
}

/** [steps] are performed in order and the whole group is performed [repeats] times. */
data class WorkoutBlock(val repeats: Int, val steps: List<WorkoutStep>) {
    init { require(repeats in 1..100) { "repeats must be 1..100" }; require(steps.isNotEmpty()) { "a block needs at least one step" } }
}

data class Workout(val id: String, val name: String, val sport: ActivityType, val blocks: List<WorkoutBlock>, val notes: String? = null) {
    init { require(name.isNotBlank() && name.length <= 200) { "name must be 1 to 200 characters" }; require(blocks.isNotEmpty()) { "a workout needs at least one block" } }

    /** Steps in the order they are performed, with repeated blocks written out. */
    fun expandedSteps(): List<WorkoutStep> = blocks.flatMap { b -> List(b.repeats) { b.steps }.flatten() }
    val plannedDurationSeconds: Int get() = expandedSteps().sumOf { it.durationSeconds ?: 0 }
    val plannedDistanceMeters: Double get() = expandedSteps().sumOf { it.distanceMeters ?: 0.0 }
}

/** [skipped] is the athlete's decision not to do this session. It is kept for history but is not held against adherence. */
data class PlanEntry(val id: String, val date: LocalDate, val workoutId: String, val skipped: Boolean = false)

/** [recoveryWeekStarts] holds the Monday of each week the athlete marked as a recovery week. */
data class TrainingPlan(val id: String, val name: String, val entries: List<PlanEntry>, val startDate: LocalDate? = null, val recoveryWeekStarts: Set<LocalDate> = emptySet(),
                        val recoveryThresholds: RecoveryThresholds? = null) {
    init {
        require(name.isNotBlank() && name.length <= 200) { "name must be 1 to 200 characters" }
        require(recoveryWeekStarts.all { it.dayOfWeek == java.time.DayOfWeek.MONDAY }) { "a recovery week is identified by its Monday" }
    }
}

enum class AdherenceStatus { COMPLETED, PARTIAL, MISSED, TODAY, UPCOMING, SKIPPED }

data class EntryAdherence(val entry: PlanEntry, val workout: Workout?, val status: AdherenceStatus, val activityId: String? = null, val achievedFraction: Double? = null)

data class AdherenceSummary(val entries: List<EntryAdherence>) {
    val completed get() = entries.count { it.status == AdherenceStatus.COMPLETED }
    val partial get() = entries.count { it.status == AdherenceStatus.PARTIAL }
    val missed get() = entries.count { it.status == AdherenceStatus.MISSED }
    val skipped get() = entries.count { it.status == AdherenceStatus.SKIPPED }
    /** Completed share of entries that are already due. Null when nothing is due yet, so the UI shows no figure instead of a made-up zero. */
    val adherenceFraction: Double? get() = (completed + partial + missed).takeIf { it > 0 }?.let { completed.toDouble() / it }
}

/**
 * Compares plan entries with recorded activities. An activity of the entry's sport that starts on the entry's local date satisfies it
 * when it reaches [completionThreshold] of the planned duration or distance (whichever the workout defines). Each activity satisfies at most one entry.
 */
object PlanAdherence {
    const val VERSION = "adherence/1"

    fun evaluate(entries: List<PlanEntry>, workouts: Map<String, Workout>, activities: List<ActivitySummary>, today: LocalDate, zone: ZoneId, completionThreshold: Double = 0.8): AdherenceSummary {
        require(completionThreshold in 0.1..1.0)
        val used = HashSet<String>()
        val byDate = activities.groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
        val result = entries.sortedWith(compareBy({ it.date }, { it.id })).map { entry ->
            val workout = workouts[entry.workoutId]
            val candidates = if (workout == null) emptyList() else byDate[entry.date].orEmpty().filter { it.type == workout.sport && it.id !in used }
            val best = candidates.maxByOrNull { fraction(workout!!, it) }
            when {
                best != null -> {
                    used += best.id
                    val f = fraction(workout!!, best)
                    EntryAdherence(entry, workout, if (f >= completionThreshold) AdherenceStatus.COMPLETED else AdherenceStatus.PARTIAL, best.id, f)
                }
                entry.skipped -> EntryAdherence(entry, workout, AdherenceStatus.SKIPPED)
                entry.date.isBefore(today) -> EntryAdherence(entry, workout, AdherenceStatus.MISSED)
                entry.date == today -> EntryAdherence(entry, workout, AdherenceStatus.TODAY)
                else -> EntryAdherence(entry, workout, AdherenceStatus.UPCOMING)
            }
        }
        return AdherenceSummary(result)
    }

    private fun fraction(workout: Workout, a: ActivitySummary): Double {
        val d = workout.plannedDurationSeconds; val m = workout.plannedDistanceMeters
        val fd = if (d > 0) a.metrics.movingMillis / 1000.0 / d else null
        val fm = if (m > 0.0) a.metrics.distanceMeters / m else null
        return listOfNotNull(fd, fm).minOrNull() ?: 1.0
    }
}

data class GuidanceState(val stepIndex: Int, val step: WorkoutStep?, val next: WorkoutStep?, val remainingSeconds: Int?, val remainingMeters: Double?, val finished: Boolean)

/**
 * Follows a recording through a workout. Feed it elapsed active time and distance; it advances when the current step's own length is reached,
 * measured from where that step started. It never skips steps and never moves backwards.
 */
class WorkoutGuidance(private val steps: List<WorkoutStep>) {
    private var index = 0
    private var stepStartSeconds = 0.0
    private var stepStartMeters = 0.0

    fun update(activeSeconds: Double, distanceMeters: Double): GuidanceState {
        // At most one step finishes per call, so a late sample cannot skip a step. The next step starts at the current reading.
        steps.getOrNull(index)?.let { s ->
            val doneByTime = s.durationSeconds != null && activeSeconds - stepStartSeconds >= s.durationSeconds
            val doneByDistance = s.distanceMeters != null && distanceMeters - stepStartMeters >= s.distanceMeters
            if (doneByTime || doneByDistance) { index++; stepStartSeconds = activeSeconds; stepStartMeters = distanceMeters }
        }
        val s = steps.getOrNull(index)
        return GuidanceState(index, s, steps.getOrNull(index + 1),
            s?.durationSeconds?.let { (it - (activeSeconds - stepStartSeconds)).toInt().coerceAtLeast(0) },
            s?.distanceMeters?.let { (it - (distanceMeters - stepStartMeters)).coerceAtLeast(0.0) },
            s == null)
    }
}

/** The 1 to 10 session RPE scale (Foster's session-RPE method uses the modified Borg CR10 wording). */
object RpeScale {
    fun describe(rpe: Int): String = when (rpe) {
        1 -> "Very easy"; 2 -> "Easy"; 3 -> "Moderate"; 4 -> "Somewhat hard"; 5 -> "Hard"
        6 -> "Hard+"; 7 -> "Very hard"; 8 -> "Very hard+"; 9 -> "Near maximal"; 10 -> "Maximal"
        else -> throw IllegalArgumentException("RPE must be 1 to 10")
    }

    /** Foster session load in arbitrary units: RPE times duration in minutes. */
    fun sessionLoad(rpe: Int, durationMillis: Long): Double = rpe * (durationMillis / 60_000.0)
}
