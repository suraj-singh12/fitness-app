package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.TrainingUi
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.domain.CalendarDay
import com.recoveredfitness.core.domain.EntryAdherence
import com.recoveredfitness.core.domain.PlanCalendar
import com.recoveredfitness.core.domain.PlanEdits
import com.recoveredfitness.core.domain.RecoveryThresholds
import com.recoveredfitness.core.domain.RecoveryWeeks
import com.recoveredfitness.core.domain.Workout
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

fun statusLabel(e: EntryAdherence): String = when (e.status) {
    AdherenceStatus.COMPLETED -> "Completed"
    AdherenceStatus.PARTIAL -> "Partly done (${"%.0f".format(Locale.ROOT, (e.achievedFraction ?: 0.0) * 100)}% of plan)"
    AdherenceStatus.MISSED -> "Missed"; AdherenceStatus.TODAY -> "Due today"; AdherenceStatus.UPCOMING -> "Upcoming"; AdherenceStatus.SKIPPED -> "Skipped"
}

private fun marker(e: EntryAdherence) = when (e.status) {
    AdherenceStatus.COMPLETED -> "\u2713"; AdherenceStatus.PARTIAL -> "\u00bd"; AdherenceStatus.MISSED -> "\u2717"
    AdherenceStatus.TODAY -> "\u25cf"; AdherenceStatus.UPCOMING -> "\u25cb"; AdherenceStatus.SKIPPED -> "\u2013"
}

/** Month view of the plan and the activities, with missed-session handling and recovery weeks. Weeks run Monday to Sunday (the week start is not configurable yet, OI-141). */
@Composable
fun PlanCalendarSection(
    ui: TrainingUi, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(),
    onSchedule: (String?, String, LocalDate) -> Unit, onReschedule: (String, String, LocalDate) -> Unit, onSkip: (String, String, Boolean) -> Unit,
    onRecoveryWeek: (String?, LocalDate, Boolean) -> Unit, onOpenActivity: (String) -> Unit,
    onThresholds: (String?, RecoveryThresholds) -> Unit, onCreatePlan: (String, String) -> Unit
) {
    var offset by rememberSaveable { mutableStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<Pair<String, String>?>(null) }
    var picking by remember { mutableStateOf<LocalDate?>(null) }
    var planId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingPlan by remember { mutableStateOf(false) }
    var newPlan by remember { mutableStateOf<String?>(null) }
    val plan = ui.plans.firstOrNull { it.id == planId } ?: ui.plans.firstOrNull { it.name == "My plan" } ?: ui.plans.firstOrNull()
    val selectedPlanId = plan?.id
    val thresholds = plan?.recoveryThresholds ?: ui.thresholds
    val recoveryWeeks = plan?.recoveryWeekStarts.orEmpty()
    val month = YearMonth.from(today).plusMonths(offset.toLong())
    val entries = plan?.entries.orEmpty().mapTo(HashSet()) { it.id }
    val adherence = com.recoveredfitness.core.domain.AdherenceSummary(ui.adherence?.entries.orEmpty().filter { it.entry.id in entries })
    val calendar = PlanCalendar.month(month, adherence, ui.activities, recoveryWeeks, today, zone)
    val history = PlanCalendar.actualMinutesByWeek(ui.activities, PlanEdits.mondayOf(today).plusWeeks(1), 12, zone)

    Column(Modifier.fillMaxWidth().testTag("month-calendar"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            OutlinedButton(onClick = { choosingPlan = true }, modifier = Modifier.testTag("calendar-plan")) { Text(plan?.name ?: "My plan") }
            DropdownMenu(expanded = choosingPlan, onDismissRequest = { choosingPlan = false }) {
                ui.plans.forEach { candidate ->
                    DropdownMenuItem(text = { Text(candidate.name) }, onClick = {
                        planId = candidate.id
                        selected = null
                        choosingPlan = false
                    })
                }
                DropdownMenuItem(text = { Text("Create plan") }, onClick = { choosingPlan = false; newPlan = "" })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { offset--; selected = null }, modifier = Modifier.testTag("calendar-prev")) { Text("Previous") }
            Text(month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("calendar-title"))
            TextButton(onClick = { offset++; selected = null }, modifier = Modifier.testTag("calendar-next")) { Text("Next") }
        }
        if (offset != 0) TextButton(onClick = { offset = 0; selected = null }) { Text("Back to this month") }
        Row(Modifier.fillMaxWidth()) {
            java.time.DayOfWeek.entries.forEach { d -> Text(d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) }
        }
        calendar.weeks.forEach { week ->
            Row(Modifier.fillMaxWidth().testTag("week-${week.start}")) { week.days.forEach { day -> DayCell(day, selected == day.date.toString(), Modifier.weight(1f)) { selected = day.date.toString() } } }
            if (week.isRecovery) Text("Recovery week, ${week.plannedMinutes} min planned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag("recovery-${week.start}"))
            RecoveryWeeks.warning(week, history, recoveryWeeks, thresholds)?.let { w ->
                Text("This recovery week plans ${w.plannedMinutes} min, ${"%.0f".format(Locale.ROOT, w.ratio * 100)}% of your recent ${w.buildAverageMinutes} min weeks. Remove a session to make it easier.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("recovery-warning-${week.start}"))
            }
        }
        Text("\u2713 done  \u00bd partly  \u2717 missed  \u25cb upcoming  \u2013 skipped  \u2022 recorded", style = MaterialTheme.typography.labelSmall)

        val thisWeek = PlanEdits.mondayOf(today)
        RecoveryWeeks.suggest(history, recoveryWeeks, thisWeek, thresholds)?.let { s ->
            AppCard(Modifier.testTag("recovery-suggestion")) {
                Text("Consider an easier week", style = MaterialTheme.typography.labelMedium)
                Text(s.reason, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { onRecoveryWeek(selectedPlanId, s.weekStart, true) }, modifier = Modifier.testTag("recovery-accept")) { Text("Mark this week as a recovery week") }
            }
        }

        RecoveryRulesCard(thresholds) { onThresholds(selectedPlanId, it) }

        val day = calendar.weeks.flatMap { it.days }.firstOrNull { it.date.toString() == selected }
        if (day != null) {
            val weekStart = PlanEdits.mondayOf(day.date)
            val recovery = weekStart in recoveryWeeks
            AppCard(Modifier.testTag("day-detail")) {
                Text(day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + day.date, style = MaterialTheme.typography.titleMedium)
                if (day.activities.isEmpty() && day.planned.isEmpty()) Text("Nothing recorded or planned.")
                day.activities.forEach { a ->
                    TextButton(onClick = { onOpenActivity(a.id) }, modifier = Modifier.testTag("day-activity-${a.id}")) { Text((a.name ?: a.type.label) + ", " + Fmt.kilometres(a.metrics.distanceMeters) + " km, " + Fmt.duration(a.metrics.movingMillis)) }
                }
                day.planned.forEach { e ->
                    val plan = ui.plans.firstOrNull { p -> p.entries.any { it.id == e.entry.id } }
                    Text((e.workout?.name ?: "Workout no longer exists") + ": " + statusLabel(e), modifier = Modifier.testTag("planned-${e.entry.id}"))
                    if (plan != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (e.status == AdherenceStatus.MISSED || e.status == AdherenceStatus.UPCOMING || e.status == AdherenceStatus.TODAY || e.status == AdherenceStatus.PARTIAL)
                            OutlinedButton(onClick = { moving = plan.id to e.entry.id }, modifier = Modifier.testTag("move-${e.entry.id}")) { Text("Move") }
                        if (e.status == AdherenceStatus.MISSED || e.status == AdherenceStatus.UPCOMING || e.status == AdherenceStatus.TODAY)
                            OutlinedButton(onClick = { onSkip(plan.id, e.entry.id, true) }, modifier = Modifier.testTag("skip-${e.entry.id}")) { Text("Skip") }
                        if (e.status == AdherenceStatus.SKIPPED) OutlinedButton(onClick = { onSkip(plan.id, e.entry.id, false) }, modifier = Modifier.testTag("unskip-${e.entry.id}")) { Text("Restore") }
                    }
                }
                if (ui.workouts.isNotEmpty() && !day.date.isBefore(today)) OutlinedButton(onClick = { picking = day.date }, modifier = Modifier.testTag("schedule-here")) { Text("Schedule a workout here") }
                OutlinedButton(onClick = { onRecoveryWeek(selectedPlanId, weekStart, !recovery) }, modifier = Modifier.testTag("toggle-recovery")) { Text(if (recovery) "Not a recovery week" else "Make this week a recovery week") }
            }
        }
    }
    newPlan?.let { name ->
        AlertDialog(onDismissRequest = { newPlan = null }, title = { Text("Create plan") },
            text = { OutlinedTextField(name, { newPlan = it }, label = { Text("Plan name") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val id = java.util.UUID.randomUUID().toString()
                    onCreatePlan(id, name)
                    planId = id
                    selected = null
                    newPlan = null
                }) { Text("Create") }
            }, dismissButton = { TextButton(onClick = { newPlan = null }) { Text("Cancel") } })
    }
    moving?.let { (planId, entryId) ->
        AlertDialog(onDismissRequest = { moving = null }, modifier = Modifier.testTag("move-dialog"), title = { Text("Move to") }, confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text("Cancel") } },
            text = { Column { (0..6).forEach { d -> val date = today.plusDays(d.toLong()); TextButton(onClick = { moving = null; onReschedule(planId, entryId, date) }, modifier = Modifier.testTag("move-to-$date")) { Text(if (d == 0) "Today ($date)" else date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " $date") } } } })
    }
    picking?.let { date ->
        AlertDialog(onDismissRequest = { picking = null }, title = { Text("Schedule on $date") }, confirmButton = {},
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
            text = { Column { ui.workouts.forEach { w: Workout -> TextButton(onClick = { picking = null; onSchedule(selectedPlanId, w.id, date) }, modifier = Modifier.testTag("pick-${w.id}")) { Text(w.name) } } } })
    }
}

@Composable
private fun DayCell(day: CalendarDay, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val description = buildString {
        append(day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())).append(' ').append(day.date)
        if (day.isToday) append(", today")
        day.activities.takeIf { it.isNotEmpty() }?.let { append(", ").append(it.size).append(" recorded") }
        day.planned.forEach { append(", ").append(it.workout?.name ?: "workout").append(' ').append(statusLabel(it).lowercase()) }
    }
    Column(modifier.padding(1.dp).height(52.dp).clickable(onClick = onClick).testTag("day-${day.date}")
        .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(day.date.dayOfMonth.toString(), style = if (day.isToday) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            color = when { selected -> MaterialTheme.colorScheme.primary; !day.inMonth -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.onSurface })
        Text((if (day.activities.isNotEmpty()) "\u2022" else "") + day.planned.joinToString("") { marker(it) }, style = MaterialTheme.typography.labelSmall, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** The rules behind recovery week suggestions, with a plain statement that the defaults are unreviewed, and controls to change them. */
@Composable
fun RecoveryRulesCard(t: RecoveryThresholds, onChange: (RecoveryThresholds) -> Unit) {
    fun tryChange(block: () -> RecoveryThresholds) { runCatching(block).onSuccess(onChange) }
    AppCard(Modifier.testTag("recovery-rules")) {
        Text("Recovery week rules", style = MaterialTheme.typography.labelMedium, modifier = Modifier.semantics { heading() })
        Text("Research on pre-race tapering supports reducing training volume in that context. It does not establish a fixed recovery-week schedule. These plan rules use recorded moving time and do not measure intensity or readiness.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recovery-rules-status"))
        Text("Weeks run Monday to Sunday. Suggest an easier week after ${t.buildWeeks} training weeks of at least ${t.minBuildMinutes} minutes, aimed at ${"%.0f".format(Locale.ROOT, t.targetFraction * 100)}% of their average. Warn above ${"%.0f".format(Locale.ROOT, t.warningFraction * 100)}%.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recovery-rules-summary"))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { tryChange { t.copy(buildWeeks = t.buildWeeks - 1) } }, modifier = Modifier.testTag("rules-weeks-minus")) { Text("Fewer build weeks") }
            OutlinedButton(onClick = { tryChange { t.copy(buildWeeks = t.buildWeeks + 1) } }, modifier = Modifier.testTag("rules-weeks-plus")) { Text("More build weeks") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { tryChange { t.copy(targetFraction = Math.round((t.targetFraction - 0.05) * 100) / 100.0) } }, modifier = Modifier.testTag("rules-target-minus")) { Text("Easier target") }
            OutlinedButton(onClick = { tryChange { t.copy(targetFraction = Math.round((t.targetFraction + 0.05) * 100) / 100.0) } }, modifier = Modifier.testTag("rules-target-plus")) { Text("Harder target") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { tryChange { t.copy(warningFraction = (t.warningFraction * 100 - 5).toInt() / 100.0) } }) { Text("Warn sooner") }
            OutlinedButton(onClick = { tryChange { t.copy(warningFraction = (t.warningFraction * 100 + 5).toInt() / 100.0) } }) { Text("Warn later") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { tryChange { t.copy(minBuildMinutes = t.minBuildMinutes - 15) } }) { Text("Lower minimum") }
            OutlinedButton(onClick = { tryChange { t.copy(minBuildMinutes = t.minBuildMinutes + 15) } }) { Text("Raise minimum") }
        }
        if (!t.isDefault) TextButton(onClick = { onChange(RecoveryWeeks.DEFAULTS) }, modifier = Modifier.testTag("rules-reset")) { Text("Reset to defaults") }
    }
}
