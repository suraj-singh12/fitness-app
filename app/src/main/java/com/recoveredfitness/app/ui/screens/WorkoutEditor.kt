package com.recoveredfitness.app.ui.screens

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import java.util.UUID

internal fun paceSeconds(value: String): Double? {
    val parts = value.trim().split(':')
    if (parts.size != 2) return null
    val minutes = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val secondsText = parts[1].replace(',', '.')
    val seconds = secondsText.toDoubleOrNull()?.takeIf {
        it.isFinite() && it >= 0 && it < 60 && secondsText.substringBefore('.').length == 2
    } ?: return null
    return (minutes * 60.0 + seconds).takeIf { it > 0 }
}

private fun timeLabel(seconds: Int) = "${seconds / 60}:%02d".format(seconds % 60)

private data class StepDraft(
    val kind: StepKind = StepKind.STEADY,
    val distance: Boolean = false,
    val length: String = "5:00",
    val target: TargetKind = TargetKind.NONE,
    val low: String = "",
    val high: String = ""
) {
    constructor(step: WorkoutStep) : this(
        step.kind, step.distanceMeters != null, step.durationSeconds?.let(::timeLabel) ?: step.distanceMeters.toString(),
        step.targetKind, inputValue(step.targetKind, step.targetLow), inputValue(step.targetKind, step.targetHigh)
    )

    fun validate(label: String): WorkoutStep {
        val metres = length.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
        val duration = paceSeconds(length)?.takeIf { it <= Int.MAX_VALUE && it == it.toInt().toDouble() }?.toInt()
        require(if (distance) metres != null else duration != null) {
            "$label needs ${if (distance) "a positive distance in metres" else "a time such as 3:30"}."
        }
        fun goal(text: String): Double? = if (target == TargetKind.PACE_SECONDS_PER_KM) paceSeconds(text)
            else text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
        val lower = if (target == TargetKind.NONE) null else goal(low)
        val upper = if (target == TargetKind.NONE) null else goal(high)
        require(target == TargetKind.NONE || lower != null && upper != null && lower <= upper) {
            "$label needs an ordered target range. For pace, enter the faster time first."
        }
        return WorkoutStep(kind, if (distance) null else duration, if (distance) metres else null, target, lower, upper)
    }

    companion object {
        private fun inputValue(target: TargetKind, value: Double?): String = when {
            value == null -> ""
            target == TargetKind.PACE_SECONDS_PER_KM -> {
                val whole = value.toInt()
                timeLabel(whole) + if (value == whole.toDouble()) "" else value.toString().substringAfter('.', "").let { ".$it" }
            }
            value == value.toInt().toDouble() -> value.toInt().toString()
            else -> value.toString()
        }
    }
}

private data class BlockDraft(val repeats: String = "1", val steps: List<StepDraft> = listOf(StepDraft()))

private val workoutDraftSaver = listSaver<List<BlockDraft>, Bundle>(
    save = { blocks ->
        blocks.map { block -> Bundle().apply {
            putString("repeats", block.repeats)
            block.steps.forEachIndexed { index, step ->
                putStringArray("step$index", arrayOf(step.kind.name, step.distance.toString(), step.length, step.target.name, step.low, step.high))
            }
        } }
    },
    restore = { blocks ->
        blocks.map { block -> BlockDraft(block.getString("repeats", "1"), (0 until block.size() - 1).map { index ->
            val step = checkNotNull(block.getStringArray("step$index"))
            StepDraft(StepKind.valueOf(step[0]), step[1].toBoolean(), step[2], TargetKind.valueOf(step[3]), step[4], step[5])
        }) }
    }
)

@Composable
internal fun WorkoutEditor(initial: Workout?, onCancel: () -> Unit, onSave: (Workout) -> Unit) {
    val template = remember(initial) { initial ?: checkNotNull(WorkoutForm.build("Intervals", ActivityType.RUN, "10", "4", "3", "2", "10", TargetKind.NONE, "", "").first) }
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var sport by rememberSaveable(initial?.id) { mutableStateOf(template.sport) }
    var notes by rememberSaveable(initial?.id) { mutableStateOf(initial?.notes.orEmpty()) }
    var blocks by rememberSaveable(initial?.id, stateSaver = workoutDraftSaver) {
        mutableStateOf(template.blocks.map { block -> BlockDraft(block.repeats.toString(), block.steps.map(::StepDraft)) })
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize().testTag("workout-builder")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = onCancel) { Text("Back to Training") }
            Text(if (initial == null) "New workout" else "Edit workout", style = MaterialTheme.typography.headlineMedium)
            EditorField(name, { name = it }, "Name")
            EditorChoice("Sport", sport, ActivityType.entries.toList(), { Fmt.sportLabel(it.name) }, { sport = it })
            EditorField(notes, { notes = it }, "Notes (optional)")
            blocks.forEachIndexed { blockIndex, block ->
                fun update(value: BlockDraft) { blocks = blocks.toMutableList().also { it[blockIndex] = value } }
                AppCard {
                    Text("Block ${blockIndex + 1}", style = MaterialTheme.typography.titleMedium)
                    EditorField(block.repeats, { update(block.copy(repeats = it)) }, "Repetitions", KeyboardType.Number)
                    block.steps.forEachIndexed { stepIndex, step ->
                        HorizontalDivider()
                        Text("Step ${stepIndex + 1}", style = MaterialTheme.typography.titleSmall)
                        WorkoutStepFields(step) { changed ->
                            update(block.copy(steps = block.steps.toMutableList().also { it[stepIndex] = changed }))
                        }
                        if (block.steps.size > 1) TextButton(onClick = {
                            update(block.copy(steps = block.steps.filterIndexed { index, _ -> index != stepIndex }))
                        }) { Text("Remove step") }
                    }
                    TextButton(onClick = { update(block.copy(steps = block.steps + StepDraft())) }) { Text("Add step") }
                    if (blocks.size > 1) TextButton(onClick = {
                        blocks = blocks.filterIndexed { index, _ -> index != blockIndex }
                    }) { Text("Remove block") }
                }
            }
            OutlinedButton(onClick = { blocks = blocks + BlockDraft() }, modifier = Modifier.fillMaxWidth()) { Text("Add block") }
        }
        error?.let { Text(it, Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                runCatching {
                    val label = name.trim()
                    require(label.length in 1..200) { "Enter a workout name of 1 to 200 characters." }
                    val ready = blocks.mapIndexed { blockIndex, draft ->
                        val times = requireNotNull(draft.repeats.trim().toIntOrNull()?.takeIf { it in 1..100 }) {
                            "Block ${blockIndex + 1} needs 1 to 100 repetitions."
                        }
                        WorkoutBlock(times, draft.steps.mapIndexed { i, step -> step.validate("Block ${blockIndex + 1}, step ${i + 1}") })
                    }
                    val timedSeconds = ready.sumOf { block -> block.repeats * block.steps.sumOf { it.durationSeconds?.toLong() ?: 0L } }
                    require(timedSeconds <= Int.MAX_VALUE) { "The total workout time is too long." }
                    Workout(initial?.id ?: UUID.randomUUID().toString(), label, sport, ready, notes.trim().ifEmpty { null })
                }.onSuccess(onSave).onFailure { error = it.message ?: "Check the workout fields." }
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp).testTag("workout-save")
        ) { Text("Save workout") }
    }
}

@Composable
private fun WorkoutStepFields(step: StepDraft, update: (StepDraft) -> Unit) {
    EditorChoice("Step type", step.kind, StepKind.entries.toList(), {
        when (it) {
            StepKind.WARMUP -> "Warm-up"
            StepKind.WORK -> "Work"
            StepKind.RECOVERY -> "Recovery"
            StepKind.COOLDOWN -> "Cool-down"
            StepKind.STEADY -> "Steady"
        }
    }, { update(step.copy(kind = it)) })
    EditorChoice("Measured by", step.distance, listOf(false, true), { if (it) "Distance" else "Time" }, {
        if (it != step.distance) update(step.copy(distance = it, length = if (it) "400" else "3:00"))
    })
    EditorField(step.length, { update(step.copy(length = it)) }, if (step.distance) "Distance (m)" else "Duration (minutes:seconds)",
        if (step.distance) KeyboardType.Decimal else KeyboardType.Text)
    EditorChoice("Target", step.target, TargetKind.entries.toList(), {
        when (it) {
            TargetKind.NONE -> "No target"
            TargetKind.HEART_RATE_BPM -> "Heart rate (bpm)"
            TargetKind.PACE_SECONDS_PER_KM -> "Pace (min/km)"
            TargetKind.POWER_WATTS -> "Power (W)"
        }
    }, { if (it != step.target) update(step.copy(target = it, low = "", high = "")) })
    if (step.target != TargetKind.NONE) {
        val pace = step.target == TargetKind.PACE_SECONDS_PER_KM
        EditorField(step.low, { update(step.copy(low = it)) }, if (pace) "Faster pace (m:ss)" else "Lower target", if (pace) KeyboardType.Text else KeyboardType.Decimal)
        EditorField(step.high, { update(step.copy(high = it)) }, if (pace) "Slower pace (m:ss)" else "Upper target", if (pace) KeyboardType.Text else KeyboardType.Decimal)
    }
}

@Composable
private fun EditorField(value: String, onChange: (String) -> Unit, label: String, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), modifier = Modifier.fillMaxWidth())
}

@Composable
private fun <T> EditorChoice(label: String, selected: T, values: List<T>, display: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label · ${display(selected)}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            values.forEach { option -> DropdownMenuItem(text = { Text(display(option)) }, onClick = { open = false; onSelect(option) }) }
        }
    }
}
