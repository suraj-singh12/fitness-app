package com.recoveredfitness.app.ui.screens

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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.TrainingUi
import com.recoveredfitness.app.ui.components.FocusPanel
import com.recoveredfitness.app.ui.components.ScreenTitle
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
                   onCreatePlan: (String, String) -> Unit = { _, _ -> }, onWorkoutPreview: ((Workout) -> Unit)? = null, canStartWorkout: Boolean = true) {
    var monthView by rememberSaveable { mutableStateOf(false) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var scheduling by rememberSaveable { mutableStateOf<String?>(null) }
    var manageId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var goalOpen by rememberSaveable { mutableStateOf(false) }
    var km by rememberSaveable(ui.goalMeters) { mutableStateOf(ui.goalMeters?.let { Fmt.kilometres(it) } ?: "") }
    val overviewScroll = rememberScrollState()
    if (editorOpen) {
        val current = editId?.let { id -> ui.workouts.firstOrNull { it.id == id } }
        if (editId == null || current != null) {
            WorkoutEditor(current, onCancel = { editorOpen = false }, onSave = { editorOpen = false; onSaveWorkout(it) })
        } else Column(Modifier.padding(16.dp)) {
            Text("This workout is no longer available.")
            TextButton(onClick = { editorOpen = false }) { Text("Back to Training") }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(overviewScroll).padding(16.dp).testTag("training"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle("Training")
        if (!ui.loaded) { Text("Loading training…"); return@Column }
        if (!goalOpen) ui.message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val entries = ui.adherence?.entries.orEmpty()
        val next = entries.filter {
            it.workout != null && (it.status == AdherenceStatus.TODAY || it.status == AdherenceStatus.UPCOMING ||
                it.status == AdherenceStatus.PARTIAL && it.entry.date == today)
        }.minByOrNull { it.entry.date }
        FocusPanel {
            if (next != null) Text("Next workout", style = MaterialTheme.typography.labelLarge)
            if (next?.workout != null) {
                val workout = checkNotNull(next.workout)
                Text(workout.name, style = MaterialTheme.typography.headlineMedium)
                Text(workoutSummary(workout))
                Text(if (next.entry.date == today) "Today" else next.entry.date.toString(), style = MaterialTheme.typography.bodySmall)
                if (canStartWorkout && workout.sport.recordable) Button(onClick = { onStartWorkout(workout) }, modifier = Modifier.fillMaxWidth()) { Text("Start workout") }
                if (onWorkoutPreview != null) FilledTonalButton(onClick = { onWorkoutPreview(workout) }) { Text("View workout") }
            } else {
                Text("Plan your next session", style = MaterialTheme.typography.headlineSmall)
                Text("Choose the intervals, targets and recovery for your workout.")
                Button(onClick = { editId = null; editorOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("New workout") }
            }
        }

        SectionTitle("Plan")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!monthView, { monthView = false }, label = { Text("List") }, modifier = Modifier.testTag("plan-list-toggle"))
            FilterChip(monthView, { monthView = true }, label = { Text("Month") }, modifier = Modifier.testTag("plan-month-toggle"))
        }
        if (monthView) PlanCalendarSection(ui, today, onSchedule = onScheduleInPlan, onReschedule = onReschedule, onSkip = onSkip, onRecoveryWeek = onPlanRecovery,
            onOpenActivity = onOpenActivity, onThresholds = onPlanThresholds, onCreatePlan = onCreatePlan)
        else if (entries.isEmpty()) Text("No sessions scheduled.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        if (ui.workouts.isNotEmpty()) SectionTitle("Workout library")
        ui.workouts.forEach { workout ->
            AppCard {
                Text(workout.name, style = MaterialTheme.typography.titleMedium)
                Text(workoutSummary(workout), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onWorkoutPreview != null) TextButton(onClick = { onWorkoutPreview(workout) }) { Text("View workout") }
                if (canStartWorkout && workout.sport.recordable) FilledTonalButton(onClick = { onStartWorkout(workout) }, modifier = Modifier.fillMaxWidth()) { Text("Record this") }
                OutlinedButton(onClick = { scheduling = workout.id }, modifier = Modifier.fillMaxWidth()) { Text("Schedule") }
                TextButton(onClick = { manageId = if (manageId == workout.id) null else workout.id }) {
                    Text(if (manageId == workout.id) "Hide options" else "Manage workout")
                }
                if (manageId == workout.id) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editId = workout.id; editorOpen = true }, modifier = Modifier.weight(1f)) { Text("Edit workout") }
                    TextButton(onClick = { deleting = workout.id }, modifier = Modifier.weight(1f)) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        if (next != null) OutlinedButton(onClick = { editId = null; editorOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("New workout") }
        SectionTitle("Progress")
        if (onInsights != null) OutlinedButton(onClick = onInsights, modifier = Modifier.fillMaxWidth().testTag("open-insights")) { Text("Insights") }
        if (ui.goalMeters != null) {
            Text("${Fmt.kilometres(ui.weekMeters)} of ${Fmt.kilometres(ui.goalMeters)} km in the last 7 days")
            LinearProgressIndicator(progress = { (ui.weekMeters / ui.goalMeters).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth())
        }
        TextButton(onClick = { goalOpen = !goalOpen }) {
            Text(if (goalOpen) "Hide weekly distance goal" else if (ui.goalMeters == null) "Set weekly distance goal" else "Edit weekly distance goal")
        }
        if (goalOpen) {
            OutlinedTextField(km, { km = it }, label = { Text("Goal in kilometres") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            Button(onClick = { onGoal(km.replace(',', '.').toDoubleOrNull()) }) { Text("Save goal") }
            ui.message?.let { Text(it, modifier = Modifier.testTag("goal-feedback")) }
        }
    }
    ui.workouts.firstOrNull { it.id == scheduling }?.let { w ->
        AlertDialog(onDismissRequest = { scheduling = null }, title = { Text("Schedule ${w.name}") }, confirmButton = {},
            dismissButton = { TextButton(onClick = { scheduling = null }) { Text("Cancel") } },
            text = { Column { (0..6).forEach { d -> val date = today.plusDays(d.toLong()); TextButton(onClick = { scheduling = null; onSchedule(w.id, date) }) { Text(if (d == 0) "Today ($date)" else "${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} $date") } } } })
    }
    ui.workouts.firstOrNull { it.id == deleting }?.let { w ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${w.name}?") }, text = { Text("Plan entries that use it will show as missing.") },
            confirmButton = { TextButton(onClick = { deleting = null; onDeleteWorkout(w.id) }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
