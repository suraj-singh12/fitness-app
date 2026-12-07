package com.recoveredfitness.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.recording.ManualActivityBuilder
import com.recoveredfitness.core.recording.ManualActivityInput
import com.recoveredfitness.core.recording.ManualActivityOutcome
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the manual entry screen holds. Everything is text until [parse], so the screen never rejects a half-typed value. */
data class ManualEntryForm(
    val type: ActivityType = ActivityType.WORKOUT,
    val date: String = "", val time: String = "", val hours: String = "", val minutes: String = "",
    val distanceKm: String = "", val climbMeters: String = "", val name: String = "", val notes: String = "", val rpe: Int? = null
) {
    /** Returns the validated input, or a message for the athlete. Blank optional fields mean not entered. */
    fun parse(zone: ZoneId): Pair<ManualActivityInput?, String?> {
        val day = try { LocalDate.parse(date.trim()) } catch (e: DateTimeParseException) { return null to "Date must look like 2025-03-31" }
        val clock = try { LocalTime.parse(time.trim().padStart(5, '0')) } catch (e: DateTimeParseException) { return null to "Start time must look like 07:30" }
        val h = if (hours.isBlank()) 0L else hours.trim().toLongOrNull() ?: return null to "Hours must be a whole number"
        val m = if (minutes.isBlank()) 0L else minutes.trim().toLongOrNull() ?: return null to "Minutes must be a whole number"
        if (h < 0 || m < 0) return null to "Duration cannot be negative"
        fun optional(text: String, label: String): Pair<Double?, String?> {
            if (text.isBlank()) return null to null
            val v = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null to "$label must be a number"
            return v to null
        }
        val (km, kmProblem) = optional(distanceKm, "Distance"); if (kmProblem != null) return null to kmProblem
        val (climb, climbProblem) = optional(climbMeters, "Climb"); if (climbProblem != null) return null to climbProblem
        val start = LocalDateTime.of(day, clock).atZone(zone).toInstant().toEpochMilli()
        return ManualActivityInput(type, start, (h * 60 + m) * 60_000L, km?.times(1000.0), climb, name, notes, rpe) to null
    }

    companion object {
        /** A starting form one hour ago, so an activity that just finished can be saved without editing the time. */
        fun starting(now: Long, zone: ZoneId): ManualEntryForm {
            val t = java.time.Instant.ofEpochMilli(now - 3_600_000L).atZone(zone)
            return ManualEntryForm(date = t.toLocalDate().toString(), time = "%02d:%02d".format(t.hour, t.minute))
        }
    }
}

data class ManualEntryUi(val message: String? = null, val savedId: String? = null)

class ManualEntryViewModel(private val c: AppContainer, private val nowMillis: () -> Long = System::currentTimeMillis, private val zone: ZoneId = ZoneId.systemDefault()) : ViewModel() {
    private val mutable = MutableStateFlow(ManualEntryUi())
    val state: StateFlow<ManualEntryUi> = mutable

    fun starting() = ManualEntryForm.starting(nowMillis(), zone)

    fun save(form: ManualEntryForm) = viewModelScope.launch {
        val (input, problem) = form.parse(zone)
        if (input == null) { mutable.update { it.copy(message = problem) }; return@launch }
        when (val outcome = ManualActivityBuilder.build(input, nowMillis())) {
            is ManualActivityOutcome.Invalid -> mutable.update { it.copy(message = outcome.reason) }
            is ManualActivityOutcome.Ready -> {
                val id = outcome.activity.summary.id
                withContext(c.io) { c.activities.saveActivity(outcome.activity); runCatching { c.sync.onActivitySaved(id) } }
                mutable.update { it.copy(message = "Activity saved", savedId = id) }
            }
        }
    }

    fun clear() = mutable.update { ManualEntryUi() }
}
