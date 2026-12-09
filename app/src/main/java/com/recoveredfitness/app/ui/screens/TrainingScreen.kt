package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.TrainingUi
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.EmptyState
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

/** Builds a warm-up, repeated work and recovery intervals, and a cool-down from plain numbers. Returns an error message instead of a workout when the input is unusable. */
object WorkoutForm {
    fun build(name: String, sport: ActivityType, warmupMin: String, repeats: String, workMin: String, recoveryMin: String, cooldownMin: String,
              targetKind: TargetKind, low: String, high: String, id: String = UUID.randomUUID().toString()): Pair<Workout?, String?> {
        if (name.isBlank()) return null to "Give the workout a name"
        fun minutes(s: String): Int? = if (s.isBlank()) 0 else s.trim().toIntOrNull()?.takeIf { it in 0..600 }
        val w = minutes(warmupMin); val r = repeats.trim().toIntOrNull()?.takeIf { it in 1..100 } ?: 1; val work = minutes(workMin); val rec = minutes(recoveryMin); val c = minutes(cooldownMin)
        if (w == null || work == null || rec == null || c == null) return null to "Minutes must be whole numbers from 0 to 600"
        if (work == 0) return null to "The work interval needs at least 1 minute"
        val lo = low.trim().toDoubleOrNull(); val hi = high.trim().toDoubleOrNull()
        if (targetKind != TargetKind.NONE && (lo == null || hi == null || lo <= 0 || lo > hi)) return null to "Enter a target range from low to high"
        val workStep = if (targetKind == TargetKind.NONE) WorkoutStep(StepKind.WORK, durationSeconds = work * 60) else WorkoutStep(StepKind.WORK, durationSeconds = work * 60, targetKind = targetKind, targetLow = lo, targetHigh = hi)
        val blocks = buildList {
            if (w > 0) add(WorkoutBlock(1, listOf(WorkoutStep(StepKind.WARMUP, durationSeconds = w * 60))))
            add(WorkoutBlock(r, listOfNotNull(workStep, if (rec > 0) WorkoutStep(StepKind.RECOVERY, durationSeconds = rec * 60) else null)))
            if (c > 0) add(WorkoutBlock(1, listOf(WorkoutStep(StepKind.COOLDOWN, durationSeconds = c * 60))))
        }
        return Workout(id, name.trim(), sport, blocks) to null
    }
}

@Composable
fun TrainingScreen(ui: TrainingUi, today: LocalDate, onSaveWorkout: (Workout) -> Unit, onDeleteWorkout: (String) -> Unit, onSchedule: (String, LocalDate) -> Unit,
                   onUnschedule: (String, String) -> Unit, onGoal: (Double?) -> Unit, onStartWorkout: (Workout) -> Unit, onInsights: (() -> Unit)? = null,
                   onReschedule: (String, String, LocalDate) -> Unit = { _, _, _ -> }, onSkip: (String, String, Boolean) -> Unit = { _, _, _ -> },
                   onRecoveryWeek: (LocalDate, Boolean) -> Unit = { _, _ -> }, onOpenActivity: (String) -> Unit = {},
                   onThresholds: (com.recoveredfitness.core.domain.RecoveryThresholds) -> Unit = {},
                   onPlanRecovery: (String?, LocalDate, Boolean) -> Unit = { _, date, value -> onRecoveryWeek(date, value) },
                   onPlanThresholds: (String?, com.recoveredfitness.core.domain.RecoveryThresholds) -> Unit = { _, value -> onThresholds(value) },
                   onScheduleInPlan: (String?, String, LocalDate) -> Unit = { _, workout, date -> onSchedule(workout, date) },
                   onCreatePlan: (String, String) -> Unit = { _, _ -> }) {
    var monthView by rememberSaveable { mutableStateOf(false) }
    var building by rememberSaveable { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf<Workout?>(null) }
    var deleting by remember { mutableStateOf<Workout?>(null) }
    if (building) { WorkoutBuilder(onCancel = { building = false }, onSave = { building = false; onSaveWorkout(it) }); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("training"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Training", style = MaterialTheme.typography.headlineMedium)
        if (onInsights != null) OutlinedButton(onClick = onInsights, modifier = Modifier.testTag("open-insights")) { Text("Insights: load, personal bests, critical speed") }
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

        SectionTitle("Weekly distance goal")
        var km by rememberSaveable(ui.goalMeters) { mutableStateOf(ui.goalMeters?.let { "%.1f".format(Locale.ROOT, it / 1000.0) } ?: "") }
        AppCard {
            if (ui.goalMeters != null) { Text("${Fmt.kilometres(ui.weekMeters)} of ${Fmt.kilometres(ui.goalMeters)} km in the last 7 days"); LinearProgressIndicator(progress = { (ui.weekMeters / ui.goalMeters).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth()) }
            else Text("No goal set")
            OutlinedTextField(km, { km = it }, label = { Text("Goal in kilometres") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            Button(onClick = { onGoal(km.toDoubleOrNull()) }) { Text("Save goal") }
        }

        SectionTitle("Plan")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!monthView, { monthView = false }, label = { Text("List") }, modifier = Modifier.testTag("plan-list-toggle"))
            FilterChip(monthView, { monthView = true }, label = { Text("Month") }, modifier = Modifier.testTag("plan-month-toggle"))
        }
        val entries = ui.adherence?.entries.orEmpty()
        if (monthView) PlanCalendarSection(ui, today, onSchedule = onScheduleInPlan, onReschedule = onReschedule, onSkip = onSkip, onRecoveryWeek = onPlanRecovery,
            onOpenActivity = onOpenActivity, onThresholds = onPlanThresholds, onCreatePlan = onCreatePlan)
        else if (entries.isEmpty()) EmptyState("Nothing scheduled", "Create a workout below, then schedule it on a day.")
        else {
            ui.adherence?.adherenceFraction?.let { Text("Adherence: %.0f%% of due sessions completed (%d completed, %d partial, %d missed)".format(it * 100, ui.adherence.completed, ui.adherence.partial, ui.adherence.missed) + if (ui.adherence.skipped > 0) ", ${ui.adherence.skipped} skipped" else "") }
            entries.filter { !it.entry.date.isBefore(today.minusDays(14)) }.forEach { e ->
                AppCard {
                    Text("${e.entry.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${e.entry.date}: ${e.workout?.name ?: "Workout no longer exists"}", style = MaterialTheme.typography.titleSmall)
                    Text(statusLabel(e))
                    val plan = ui.plans.firstOrNull { p -> p.entries.any { it.id == e.entry.id } }
                    if (plan != null && e.status == AdherenceStatus.MISSED) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onReschedule(plan.id, e.entry.id, today) }, modifier = Modifier.testTag("list-move-${e.entry.id}")) { Text("Move to today") }
                        OutlinedButton(onClick = { onSkip(plan.id, e.entry.id, true) }, modifier = Modifier.testTag("list-skip-${e.entry.id}")) { Text("Skip") }
                    }
                    if (plan != null && e.status == AdherenceStatus.SKIPPED) OutlinedButton(onClick = { onSkip(plan.id, e.entry.id, false) }) { Text("Restore") }
                    if (plan != null && e.status != AdherenceStatus.COMPLETED) TextButton(onClick = { onUnschedule(plan.id, e.entry.id) }) { Text("Remove from plan") }
                }
            }
        }

        SectionTitle("Workouts")
        if (ui.workouts.isEmpty()) EmptyState("No workouts yet", "A workout is a warm-up, repeated intervals and a cool-down.")
        ui.workouts.forEach { w ->
            AppCard {
                Text(w.name, style = MaterialTheme.typography.titleMedium)
                Text(Fmt.sportLabel(w.sport.name) + " \u2022 " + w.expandedSteps().size + " steps \u2022 " + (w.plannedDurationSeconds / 60) + " min")
                w.blocks.forEach { b -> Text((if (b.repeats > 1) "${b.repeats} x " else "") + b.steps.joinToString(", ") { stepText(it) }, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onStartWorkout(w) }) { Text("Record this") }
                    OutlinedButton(onClick = { scheduling = w }) { Text("Schedule") }
                    TextButton(onClick = { deleting = w }) { Text("Delete") }
                }
            }
        }
        Button(onClick = { building = true }) { Text("New workout") }
    }
    scheduling?.let { w ->
        AlertDialog(onDismissRequest = { scheduling = null }, title = { Text("Schedule ${w.name}") }, confirmButton = {},
            dismissButton = { TextButton(onClick = { scheduling = null }) { Text("Cancel") } },
            text = { Column { (0..6).forEach { d -> val date = today.plusDays(d.toLong()); TextButton(onClick = { scheduling = null; onSchedule(w.id, date) }) { Text(if (d == 0) "Today ($date)" else "${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} $date") } } } })
    }
    deleting?.let { w ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${w.name}?") }, text = { Text("Plan entries that use it will show as missing.") },
            confirmButton = { TextButton(onClick = { deleting = null; onDeleteWorkout(w.id) }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun WorkoutBuilder(onCancel: () -> Unit, onSave: (Workout) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var sport by rememberSaveable { mutableStateOf(ActivityType.RUN) }
    var warm by rememberSaveable { mutableStateOf("10") }; var reps by rememberSaveable { mutableStateOf("4") }; var work by rememberSaveable { mutableStateOf("3") }
    var rec by rememberSaveable { mutableStateOf("2") }; var cool by rememberSaveable { mutableStateOf("10") }
    var target by rememberSaveable { mutableStateOf(TargetKind.NONE) }; var low by rememberSaveable { mutableStateOf("") }; var high by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("workout-builder"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("New workout", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { ActivityType.entries.forEach { t -> FilterChip(sport == t, { sport = t }, label = { Text(Fmt.sportLabel(t.name)) }) } }
        OutlinedTextField(warm, { warm = it }, label = { Text("Warm-up minutes") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(reps, { reps = it }, label = { Text("Repeats") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(work, { work = it }, label = { Text("Work minutes") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(rec, { rec = it }, label = { Text("Recovery minutes") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cool, { cool = it }, label = { Text("Cool-down minutes") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        Text("Work target", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TargetKind.entries.forEach { k -> FilterChip(target == k, { target = k }, label = { Text(when (k) { TargetKind.NONE -> "None"; TargetKind.HEART_RATE_BPM -> "Heart rate (bpm)"; TargetKind.PACE_SECONDS_PER_KM -> "Pace (seconds per km)"; TargetKind.POWER_WATTS -> "Power (W)" }) }) }
        }
        if (target != TargetKind.NONE) {
            OutlinedTextField(low, { low = it }, label = { Text("Target low") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(high, { high = it }, label = { Text("Target high") }, singleLine = true, keyboardOptions = number, modifier = Modifier.fillMaxWidth())
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { val (w, e) = WorkoutForm.build(name, sport, warm, reps, work, rec, cool, target, low, high); error = e; if (w != null) onSave(w) }) { Text("Save workout") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}
