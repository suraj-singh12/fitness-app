package com.recoveredfitness.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.recoveredfitness.app.maps.TrackMaps
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.RecordViewModel
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.app.ui.components.StatTile
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.LiveValues
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetStatus
import com.recoveredfitness.core.domain.WorkoutTargetCheck
import androidx.compose.runtime.DisposableEffect
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.WorkoutStep
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.delay

/** What the screen asks of the host. The service stays authoritative: these only send commands, the screen then shows what the service publishes. */
interface RecordActions {
    fun start(type: ActivityType, workoutId: String?)
    fun pause()
    fun resume()
    fun stop()
    fun discardConfirmed()
    fun gpsStatus(): String
    /** Plays an audio tone and a short vibration for a workout cue. The host decides how. */
    fun cue(cue: com.recoveredfitness.core.domain.Cue)
}

data class LiveHr(val bpm: Int, val timestampMillis: Long)
/** Latest cadence and power from paired sensors. Values older than the stale window are shown as no data. */
data class LiveCadencePower(val cadence: Int?, val cadenceAtMillis: Long, val powerWatts: Int?, val powerAtMillis: Long) {
    companion object { const val STALE_MILLIS = 5_000L }
    fun cadenceNow(now: Long): Int? = cadence?.takeIf { now - cadenceAtMillis <= STALE_MILLIS }
    fun powerNow(now: Long): Int? = powerWatts?.takeIf { now - powerAtMillis <= STALE_MILLIS }
}

@Composable
fun RecordScreen(vm: RecordViewModel, actions: RecordActions, heartRate: LiveHr?, ticking: Boolean = true, sensors: LiveCadencePower? = null) {
    val snapshot by RecordingStateCenter.snapshot.collectAsState()
    val live by RecordingStateCenter.live.collectAsState()
    val type by vm.selectedType.collectAsState()
    val workoutId by vm.selectedWorkoutId.collectAsState()
    val workouts by vm.workouts.collectAsState()
    var tick by remember { mutableLongStateOf(0L) }
    val confirmDiscard by vm.discardPrompt.collectAsState()
    val context = LocalContext.current
    // Refreshes the clock once a second. Tests turn it off because an endless delay loop never lets the test clock go idle.
    LaunchedEffect(ticking) { while (ticking) { delay(1000); tick++ } }
    val idle = snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED
    val mono = SystemClock.elapsedRealtime().also { tick }
    val activeMs = snapshot.activeMillisAt(mono)
    val guide = if (idle) vm.guidance(null, null, 0.0, 0.0) else vm.guidance(snapshot.sessionId ?: snapshot.startedAtMillis?.toString(), workoutId, activeMs / 1000.0, live.metrics.distanceMeters)
    val autoPause by vm.autoPause.collectAsState()
    val keepOn by vm.keepScreenOn.collectAsState()
    val cuesOn by vm.cues.collectAsState()
    val laps by vm.laps.collectAsState()
    val view = androidx.compose.ui.platform.LocalView.current
    // The screen stays on only while a recording is visible and the user allows it.
    DisposableEffect(keepOn, idle) { view.keepScreenOn = keepOn && !idle; onDispose { view.keepScreenOn = false } }
    vm.clearLapsIfNewSession(if (idle) null else snapshot.sessionId)
    val wall = System.currentTimeMillis().also { tick }
    val currentSpeed = snapshot.points.lastOrNull()?.sensorSpeedMetersPerSecond?.takeIf { it > 0.3f && wall - snapshot.points.last().timestampMillis < 10_000 }
    val liveValues = LiveValues(
        heartRate?.takeIf { wall - it.timestampMillis <= 10_000 }?.bpm,
        currentSpeed?.let { 1000.0 / it } ?: live.metrics.averagePaceSecondsPerKilometer?.takeIf { live.sampleCount >= 2 && it > 0 },
        sensors?.powerNow(wall)
    )
    val targetStatus = WorkoutTargetCheck.evaluate(guide?.step, liveValues)
    LaunchedEffect(tick) { vm.cueFor(guide, targetStatus, activeMs / 1000.0)?.let { actions.cue(it) } }
    val map = remember { TrackMaps.create(context) }
    LaunchedEffect(snapshot.points.size) { if (snapshot.points.isNotEmpty()) map.setTrack(snapshot.points, livePosition = true) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("record"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Record", style = MaterialTheme.typography.headlineMedium)
        if (idle) {
            SectionTitle("Sport")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActivityType.recordableEntries.forEach { t -> FilterChip(type == t, { vm.selectType(t) }, label = { Text(Fmt.sportLabel(t.name)) }) }
            }
            val matching = workouts.filter { it.sport == type }
            if (matching.isNotEmpty()) {
                SectionTitle("Follow a workout")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(workoutId == null, { vm.selectWorkout(null) }, label = { Text("Free recording") })
                    matching.forEach { w -> FilterChip(workoutId == w.id, { vm.selectWorkout(w.id) }, label = { Text(w.name) }) }
                }
            }
            AppCard { Text("GPS", style = MaterialTheme.typography.labelMedium); Text(actions.gpsStatus()) }
            AppCard {
                Text("Recording options", style = MaterialTheme.typography.labelMedium)
                ToggleRow("Keep screen on while recording", keepOn, vm::setKeepScreenOn)
                ToggleRow("Auto-pause when stationary", autoPause, vm::setAutoPause)
                ToggleRow("Sound and vibration cues for workout steps", cuesOn, vm::setCues)
            }
        } else {
            Text(when (snapshot.state) { RecordingState.RECORDING -> "Recording " + Fmt.sportLabel((snapshot.activityType ?: type).name); RecordingState.PAUSED -> if (snapshot.pauses.lastOrNull()?.type == com.recoveredfitness.core.domain.PauseType.AUTO) "Auto-paused (stationary)" else "Paused"; else -> "" },
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        AppCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatTile("Time", Fmt.duration(activeMs).takeIf { !idle } ?: Fmt.NONE)
                StatTile("Distance", Fmt.kilometres(live.metrics.distanceMeters).takeIf { live.sampleCount >= 2 } ?: Fmt.NONE, "km")
                StatTile("Pace", if (live.sampleCount >= 2) Fmt.pace(live.metrics.averagePaceSecondsPerKilometer) else Fmt.NONE, "/km")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val stale = heartRate != null && System.currentTimeMillis() - heartRate.timestampMillis > 10_000
                StatTile("Heart rate", if (heartRate == null || stale) Fmt.NONE else "${heartRate.bpm}", "bpm")
                StatTile("Climb", Fmt.metres(live.metrics.elevationGainMeters), "m")
                StatTile("Samples", "${live.sampleCount}")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val nowWall = System.currentTimeMillis().also { tick }
                StatTile("Cadence", sensors?.cadenceNow(nowWall)?.toString() ?: Fmt.NONE, "rpm")
                StatTile("Power", sensors?.powerNow(nowWall)?.toString() ?: Fmt.NONE, "W")
            }
            if (snapshot.interruptionRecoverable) Text("Recording was interrupted and can continue", color = MaterialTheme.colorScheme.error)
        }
        guide?.let { g ->
            AppCard {
                Text("Workout guidance", style = MaterialTheme.typography.labelMedium)
                if (g.finished) Text("Workout complete. You can keep recording or stop.", style = MaterialTheme.typography.titleMedium)
                else {
                    val step = g.step!!
                    Text(stepText(step), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    targetStatusText(targetStatus)?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = if (targetStatus == TargetStatus.IN_RANGE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("target-status")) }
                    Text(listOfNotNull(g.remainingSeconds?.let { "${it / 60}:%02d left".format(it % 60) }, g.remainingMeters?.let { "${Fmt.metres(it)} m left" }).joinToString(" "))
                    g.next?.let { Text("Next: " + stepText(it), style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        AndroidView(factory = { map.view }, modifier = Modifier.fillMaxWidth().height(220.dp).testTag("live-map"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (idle) Button(onClick = { actions.start(type, workoutId) }) { Text("Start") }
            if (snapshot.state == RecordingState.RECORDING) OutlinedButton(onClick = actions::pause) { Text("Pause") }
            if (snapshot.state == RecordingState.PAUSED) Button(onClick = actions::resume) { Text("Resume") }
            if (!idle) Button(onClick = actions::stop) { Text("Stop and save") }
        }
        if (snapshot.state == RecordingState.RECORDING) OutlinedButton(onClick = { vm.markLap(snapshot.sessionId, activeMs, live.metrics.distanceMeters) }, modifier = Modifier.testTag("lap-button")) { Text("Lap") }
        if (!idle && laps.isNotEmpty()) AppCard {
            Text("Laps", style = MaterialTheme.typography.labelMedium)
            laps.forEach { l -> Text("Lap ${l.index}: ${Fmt.duration(l.activeMillis)}, ${Fmt.kilometres(l.distanceMeters)} km, ${Fmt.pace(l.averagePaceSecondsPerKilometer)} /km") }
        }
        if (!idle) OutlinedButton(onClick = { vm.discardPrompt.value = true }) { Text("Discard recording") }
        Text("Controls follow the recording service. Invalid actions are rejected by its state machine.", style = MaterialTheme.typography.bodySmall)
    }
    val toRate by vm.pendingRpe.collectAsState()
    toRate?.let { id -> RpeDialog(onPick = { vm.submitRpe(id, it) }, onSkip = { vm.submitRpe(id, null) }) }
    if (confirmDiscard) AlertDialog(onDismissRequest = { vm.discardPrompt.value = false }, title = { Text("Discard recording?") },
        text = { Text("The recording and its sensor data will be deleted and cannot be recovered.") },
        confirmButton = { TextButton(onClick = { vm.discardPrompt.value = false; actions.discardConfirmed() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { vm.discardPrompt.value = false }) { Text("Keep recording") } })
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); androidx.compose.material3.Switch(checked, onChange)
    }
}

fun targetStatusText(status: TargetStatus): String? = when (status) {
    TargetStatus.BELOW -> "Below target"; TargetStatus.ABOVE -> "Above target"; TargetStatus.IN_RANGE -> "On target"
    TargetStatus.NO_DATA -> "Target set, no live data"; TargetStatus.NO_TARGET -> null
}

fun stepText(s: WorkoutStep): String {
    val length = s.durationSeconds?.let { "${it / 60}:%02d".format(it % 60) } ?: "${Fmt.metres(s.distanceMeters ?: 0.0)} m"
    val target = when (s.targetKind) {
        TargetKind.NONE -> ""
        TargetKind.HEART_RATE_BPM -> " at ${s.targetLow!!.toInt()} to ${s.targetHigh!!.toInt()} bpm"
        TargetKind.POWER_WATTS -> " at ${s.targetLow!!.toInt()} to ${s.targetHigh!!.toInt()} W"
        TargetKind.PACE_SECONDS_PER_KM -> " at ${Fmt.pace(s.targetLow)} to ${Fmt.pace(s.targetHigh)} /km"
    }
    val kind = when (s.kind) { StepKind.WARMUP -> "Warm-up"; StepKind.WORK -> "Work"; StepKind.RECOVERY -> "Recovery"; StepKind.COOLDOWN -> "Cool-down"; StepKind.STEADY -> "Steady" }
    return "$kind $length$target"
}

/** Asks how hard the session felt right after saving. Skipping stores nothing, so the rating is never guessed. */
@Composable
fun RpeDialog(onPick: (Int) -> Unit, onSkip: () -> Unit, initial: Int? = null) {
    var chosen by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onSkip, modifier = Modifier.testTag("rpe-dialog"), title = { Text("How hard was it?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Session effort from 1 (very easy) to 10 (maximal). It feeds your training load.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..10).forEach { n -> FilterChip(chosen == n, { chosen = n }, label = { Text("$n") }, modifier = Modifier.testTag("rpe-$n")) }
                }
                chosen?.let { Text(com.recoveredfitness.core.domain.RpeScale.describe(it), style = MaterialTheme.typography.titleSmall) }
            }
        },
        confirmButton = { TextButton(onClick = { chosen?.let(onPick) }, enabled = chosen != null, modifier = Modifier.testTag("rpe-save")) { Text("Save effort") } },
        dismissButton = { TextButton(onClick = onSkip, modifier = Modifier.testTag("rpe-skip")) { Text("Skip") } })
}
