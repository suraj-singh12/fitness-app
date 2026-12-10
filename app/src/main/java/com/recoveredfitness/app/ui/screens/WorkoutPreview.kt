package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.core.domain.Workout

internal fun workoutSummary(workout: Workout): String = listOfNotNull(
    Fmt.sportLabel(workout.sport.name),
    workout.plannedDurationSeconds.takeIf { it > 0 }?.let { Fmt.duration(it * 1000L) },
    workout.plannedDistanceMeters.takeIf { it > 0 }?.let { "${Fmt.kilometres(it)} km" }
).joinToString(" · ")

@Composable
fun WorkoutPreview(workout: Workout?, onBack: () -> Unit, onStart: (Workout) -> Unit, onReturnToRecording: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack) { Text("Back") }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (workout == null) Text("This workout is no longer available.")
            else {
                Text("Structured workout", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(workout.name, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
                Text(workoutSummary(workout), color = MaterialTheme.colorScheme.onSurfaceVariant)
                workout.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                workout.blocks.forEach { block ->
                    HorizontalDivider()
                    if (block.repeats > 1) Text("Repeat ${block.repeats} times", style = MaterialTheme.typography.titleMedium)
                    block.steps.forEach { Text(stepText(it), style = MaterialTheme.typography.bodyLarge) }
                }
                if (!workout.sport.recordable) Text("Outdoor recording is unavailable for this sport. You can add the activity manually after the workout.")
            }
        }
        if (onReturnToRecording != null) {
            HorizontalDivider()
            Button(onClick = onReturnToRecording, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 54.dp)) {
                Text("Return to recording")
            }
        } else if (workout?.sport?.recordable == true) {
            HorizontalDivider()
            Button(onClick = { onStart(workout) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 54.dp)) { Text("Start workout") }
        }
    }
}
