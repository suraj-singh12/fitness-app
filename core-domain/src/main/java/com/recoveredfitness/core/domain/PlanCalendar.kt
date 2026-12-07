package com.recoveredfitness.core.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Moving a missed or upcoming session, skipping it, and marking recovery weeks. Every function returns a new plan and changes nothing else. */
object PlanEdits {
    fun reschedule(plan: TrainingPlan, entryId: String, newDate: LocalDate): TrainingPlan =
        plan.copy(entries = plan.entries.map { if (it.id == entryId) it.copy(date = newDate, skipped = false) else it })

    fun setSkipped(plan: TrainingPlan, entryId: String, skipped: Boolean): TrainingPlan =
        plan.copy(entries = plan.entries.map { if (it.id == entryId) it.copy(skipped = skipped) else it })

    fun mondayOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun setRecoveryWeek(plan: TrainingPlan, anyDayOfWeek: LocalDate, recovery: Boolean): TrainingPlan {
        val monday = mondayOf(anyDayOfWeek)
        return plan.copy(recoveryWeekStarts = if (recovery) plan.recoveryWeekStarts + monday else plan.recoveryWeekStarts - monday)
    }
}

data class CalendarDay(
    val date: LocalDate, val inMonth: Boolean, val isToday: Boolean,
    /** Activities that started on this local day, newest first. */
    val activities: List<ActivitySummary>,
    val planned: List<EntryAdherence>
)

/** One calendar row, Monday to Sunday. Minutes are moving time of activities and planned duration of non-skipped entries. */
data class CalendarWeek(val start: LocalDate, val days: List<CalendarDay>, val isRecovery: Boolean, val plannedMinutes: Int, val actualMinutes: Int)

data class CalendarMonth(val month: YearMonth, val weeks: List<CalendarWeek>)

/** A suggestion to make a week easier, with the reason. It is never applied on its own. */
data class RecoverySuggestion(val weekStart: LocalDate, val reason: String, val targetMinutes: Int)

/** A recovery week that plans more than [ratio] of the recent build average. */
data class RecoveryWarning(val weekStart: LocalDate, val plannedMinutes: Int, val buildAverageMinutes: Int, val ratio: Double)

object PlanCalendar {
    const val VERSION = "calendar/1"

    fun month(month: YearMonth, adherence: AdherenceSummary, activities: List<ActivitySummary>, recoveryWeeks: Set<LocalDate>, today: LocalDate, zone: ZoneId): CalendarMonth {
        val first = month.atDay(1)
        val gridStart = PlanEdits.mondayOf(first)
        val gridEnd = PlanEdits.mondayOf(month.atEndOfMonth()).plusDays(6)
        val byDay = activities.groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
        val plannedByDay = adherence.entries.groupBy { it.entry.date }
        val weeks = generateSequence(gridStart) { it.plusDays(7) }.takeWhile { !it.isAfter(gridEnd) }.map { start ->
            val days = (0..6).map { start.plusDays(it.toLong()) }.map { d ->
                CalendarDay(d, YearMonth.from(d) == month, d == today, byDay[d].orEmpty().sortedByDescending { it.startedAtMillis }, plannedByDay[d].orEmpty())
            }
            CalendarWeek(start, days, start in recoveryWeeks, plannedMinutes(days), days.sumOf { d -> d.activities.sumOf { it.metrics.movingMillis } / 60_000 }.toInt())
        }.toList()
        return CalendarMonth(month, weeks)
    }

    private fun plannedMinutes(days: List<CalendarDay>): Int = days.sumOf { d -> d.planned.filter { it.status != AdherenceStatus.SKIPPED }.sumOf { (it.workout?.plannedDurationSeconds ?: 0) / 60 } }

    /**
     * Weekly moving minutes for the [weeks] Mondays before [beforeWeek], oldest first.
     * A week with nothing recorded is 0, which is real information here: the athlete did not train.
     */
    fun actualMinutesByWeek(activities: List<ActivitySummary>, beforeWeek: LocalDate, weeks: Int, zone: ZoneId): List<Pair<LocalDate, Int>> {
        val perWeek = activities.groupBy { PlanEdits.mondayOf(Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()) }
            .mapValues { (_, a) -> (a.sumOf { it.metrics.movingMillis } / 60_000).toInt() }
        return (weeks downTo 1).map { beforeWeek.minusWeeks(it.toLong()) }.map { it to (perWeek[it] ?: 0) }
    }
}

/**
 * Recovery week rules. They follow the common 3 build weeks then 1 easier week pattern. This is a convention of coaching practice, not a
 * result from a study, and it does not know the athlete's age, fitness or life stress, so it only suggests.
 */
object RecoveryWeeks {
    const val BUILD_WEEKS = 3
    const val TARGET_FRACTION = 0.7
    const val WARNING_FRACTION = 0.85
    const val MIN_BUILD_MINUTES = 60

    /**
     * Suggests an easier week for the week of [thisWeek] when the [BUILD_WEEKS] weeks before it were all trained (at least [MIN_BUILD_MINUTES] each)
     * and none was marked as recovery. [history] is the last weeks oldest first, as from [PlanCalendar.actualMinutesByWeek]. Returns null otherwise,
     * including when the week is already a recovery week.
     */
    fun suggest(history: List<Pair<LocalDate, Int>>, recoveryWeeks: Set<LocalDate>, thisWeek: LocalDate): RecoverySuggestion? {
        if (thisWeek in recoveryWeeks) return null
        val recent = history.filter { it.first < thisWeek }.takeLast(BUILD_WEEKS)
        if (recent.size < BUILD_WEEKS || recent.any { it.second < MIN_BUILD_MINUTES || it.first in recoveryWeeks }) return null
        val average = recent.sumOf { it.second } / BUILD_WEEKS
        val target = Math.round(average * TARGET_FRACTION).toInt()
        return RecoverySuggestion(thisWeek, "The last $BUILD_WEEKS weeks were all training weeks (average $average minutes) and none was a recovery week. An easier week of about $target minutes is the usual next step.", target)
    }

    /** Warns when a week marked as recovery still plans more than [WARNING_FRACTION] of the average of the build weeks before it. */
    fun warning(week: CalendarWeek, history: List<Pair<LocalDate, Int>>, recoveryWeeks: Set<LocalDate>): RecoveryWarning? {
        if (!week.isRecovery) return null
        val build = history.filter { it.first < week.start && it.first !in recoveryWeeks && it.second >= MIN_BUILD_MINUTES }.takeLast(BUILD_WEEKS)
        if (build.isEmpty()) return null
        val average = build.sumOf { it.second } / build.size
        val ratio = week.plannedMinutes.toDouble() / average
        return if (ratio > WARNING_FRACTION) RecoveryWarning(week.start, week.plannedMinutes, average, ratio) else null
    }
}
