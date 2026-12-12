package com.recoveredfitness.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.recoveredfitness.app.recording.SaveState
import com.recoveredfitness.core.domain.PauseType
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
import com.recoveredfitness.app.ui.components.FocusPanel
import com.recoveredfitness.app.ui.components.ScreenTitle
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.app.ui.components.StatTile
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetStatus
import androidx.compose.runtime.DisposableEffect
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.WorkoutStep
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.delay

enum class LocationAccess { READY, PERMISSION, APP_SETTINGS, DEVICE_SETTINGS }

/** Commands only. The foreground service publishes the recording and save outcomes. */
interface RecordActions {
    fun start(type: ActivityType, workoutId: String?)
    fun pause()
    fun resume()
    fun stop()
    fun discardConfirmed()
    fun gpsStatus(): String
    fun locationAccess(): LocationAccess = LocationAccess.READY
    fun openLocationSettings() {}
    fun markLap() {}
}

data class LiveHr(val bpm: Int, val timestampMillis: Long)
data class LiveCadencePower(val cadence: Int?, val cadenceAtMillis: Long, val powerWatts: Int?, val powerAtMillis: Long,
    val speedReading: com.recoveredfitness.core.sensors.LiveSensorReading? = null,
    val stepCadence: Boolean = false) {
    companion object { const val STALE_MILLIS = 5_000L }
    fun cadenceNow(now: Long): Int? = cadence?.takeIf { now - cadenceAtMillis in 0..STALE_MILLIS }
    fun cadenceFor(now: Long, sport: ActivityType): Int? = cadenceNow(now)?.takeIf {
        if (stepCadence) sport.family in listOf(ActivityType.RUN, ActivityType.WALK, ActivityType.HIKE)
        else sport.family == ActivityType.RIDE
    }
    fun powerNow(now: Long): Int? = powerWatts?.takeIf { now - powerAtMillis in 0..STALE_MILLIS }
}

@Composable
fun RecordScreen(
    vm: RecordViewModel, actions: RecordActions, heartRate: LiveHr?, ticking: Boolean = true,
    sensors: LiveCadencePower? = null, onMinimize: (() -> Unit)? = null, onSensors: (() -> Unit)? = null,
    locationRevision: Int = 0, onRecover: (() -> Unit)? = null
) {
    val snapshot by RecordingStateCenter.snapshot.collectAsState()
    val live by RecordingStateCenter.live.collectAsState()
    val save by RecordingStateCenter.saveState.collectAsState()
    val sessionId = snapshot.sessionId
    val active = snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED
    val paused = snapshot.state == RecordingState.PAUSED
    val saving = save is SaveState.Pending && save?.sessionId == sessionId
    val workout by RecordingStateCenter.workout.collectAsState()
    val visibleWorkout = workout?.takeIf { it.owner == vm.documentOwner() }
    val type by vm.selectedType.collectAsState()
    val selectedId by vm.selectedWorkoutId.collectAsState()
    val workouts by vm.workouts.collectAsState()
    val keepOn by vm.keepScreenOn.collectAsState()
    val laps by vm.laps.collectAsState()
    val discardPrompt by vm.discardPrompt.collectAsState()
    var chooser by rememberSaveable { mutableStateOf<String?>(null) }
    var mapMode by rememberSaveable(sessionId) { mutableStateOf(false) }
    var tick by remember { mutableLongStateOf(0) }
    LaunchedEffect(active, ticking) { if (active && ticking) while (true) { delay(1000); tick++ } }
    val mono = SystemClock.elapsedRealtime().also { tick }
    val now = System.currentTimeMillis()
    val view = LocalView.current
    DisposableEffect(keepOn, active) {
        view.keepScreenOn = keepOn && active
        onDispose { view.keepScreenOn = false }
    }
    val location = remember(locationRevision, active) { actions.locationAccess() }
    val currentSport = snapshot.activityType ?: type
    val fresh = snapshot.points.lastOrNull()?.let { now - it.timestampMillis in 0..10_000 } == true
    val recoveredAuto = paused && snapshot.interruptionRecoverable && snapshot.pauses.lastOrNull()?.type == PauseType.AUTO
    val selected = workouts.firstOrNull { it.id == selectedId && it.sport == type }
    val distancesAvailable = live.acceptedCount >= 2
    Column(Modifier.fillMaxSize().testTag("record")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (active && onMinimize != null) IconButton(onClick = onMinimize) {
                Icon(Icons.Filled.KeyboardArrowDown, "Minimize recording")
            }
            Column(Modifier.weight(1f)) {
                val heading = if (!active) "Record" else if (saving) "Saving activity" else if (!paused) "Recording"
                    else if (snapshot.pauses.lastOrNull()?.type == PauseType.AUTO) "Auto-paused (stationary)" else "Paused"
                Text(heading, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
                if (active) Text(sportName(currentSport), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!active && onRecover != null) {
                FocusPanel {
                    Text("Interrupted recording", style = MaterialTheme.typography.headlineSmall)
                    Text("Your activity is still on this device.", style = MaterialTheme.typography.bodyLarge)
                }
                if (location != LocationAccess.READY) Text(actions.gpsStatus())
            } else if (!active) {
                Surface(onClick = { chooser = "sport" }, shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("select-record-sport")) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Sport", style = MaterialTheme.typography.labelLarge)
                            Text(sportName(type), style = MaterialTheme.typography.headlineMedium)
                        }
                        Icon(Icons.Filled.KeyboardArrowDown, "Choose sport")
                    }
                }
                val matching = workouts.filter { it.sport == type }
                if (matching.isNotEmpty()) OutlinedButton(onClick = { chooser = "workout" }, modifier = Modifier.fillMaxWidth()) { Text(selected?.name ?: freeLabel(type)) }
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (location == LocationAccess.READY) "Location is on" else "Location needed", style = MaterialTheme.typography.titleSmall)
                        Text(actions.gpsStatus(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                if (fontScale >= 1.4f) Column {
                    TextButton(onClick = { chooser = "settings" }, modifier = Modifier.fillMaxWidth()) { Text("Recording settings") }
                    if (onSensors != null) TextButton(onClick = onSensors, modifier = Modifier.fillMaxWidth()) { Text("Sensors") }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { chooser = "settings" }, modifier = Modifier.weight(1f)) { Text("Recording settings") }
                    if (onSensors != null) TextButton(onClick = onSensors, modifier = Modifier.weight(1f)) { Text("Sensors") }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!mapMode, { mapMode = false }, label = { Text("Statistics") }, modifier = Modifier.weight(1f))
                    FilterChip(mapMode, { mapMode = true }, label = { Text("Map") }, modifier = Modifier.weight(1f))
                }
                if (snapshot.interruptionRecoverable) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Text(if (visibleWorkout != null) "Workout recovered" else "Recording recovered", Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall)
                }
                if (save is SaveState.Failed && save?.sessionId == sessionId) {
                    Text("Couldn’t save. Your recording was kept. Try Stop and save again.", color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (recoveredAuto) Text("Recording resumes when movement is detected.")
                if (!paused && !fresh) Text(if (live.acceptedCount == 0) "Waiting for GPS" else "Location signal lost. Your recorded route is kept.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mapMode) {
                    if (snapshot.points.isNotEmpty()) {
                        val context = LocalContext.current
                        var interactive by rememberSaveable { mutableStateOf(TrackMaps.onlineTilesEnabled(context)) }
                        val map = remember(context, interactive) { TrackMaps.create(context, interactive) }
                        LaunchedEffect(map, snapshot.points) { map.setTrack(snapshot.points, livePosition = true, breaks = live.routeBreaks) }
                        androidx.compose.runtime.key(interactive) {
                            AndroidView(factory = { map.view }, modifier = Modifier.fillMaxWidth().height(255.dp).testTag("record-map"))
                        }
                        TextButton(onClick = { interactive = !interactive }) { Text(if (interactive) "Show route only" else "Open interactive map") }
                    } else Text("A route will appear after a location is accepted.")
                }
                val cycling = currentSport.family == ActivityType.RIDE
                val speed = if (paused) null else live.speedAt(now, currentSport, sensors?.speedReading)
                FocusPanel {
                    val label = when {
                        paused -> "Elapsed time"
                        cycling -> "Current speed"
                        else -> "Current pace"
                    }
                    val value = when {
                        paused -> Fmt.duration(snapshot.elapsedMillisAt(now, mono))
                        speed == null -> Fmt.NONE
                        cycling -> "${Fmt.speedKmh(speed)} km/h"
                        speed >= 0.3 -> "${Fmt.pace(1000.0 / speed)} /km"
                        else -> Fmt.NONE
                    }
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text(value, style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StatTile("Distance", if (distancesAvailable) Fmt.kilometres(live.metrics.distanceMeters) else Fmt.NONE, "km", Modifier.weight(1f))
                    StatTile("Active time", Fmt.duration(snapshot.activeMillisAt(mono)), modifier = Modifier.weight(1.3f))
                }
                HorizontalDivider()
                if (!paused && snapshot.pauses.isNotEmpty()) Text("Elapsed time  ${Fmt.duration(snapshot.elapsedMillisAt(now, mono))}", style = MaterialTheme.typography.bodyMedium)
                visibleWorkout?.guidance?.let { guide ->
                    AppCard {
                        Text("Workout guidance", style = MaterialTheme.typography.labelLarge)
                        visibleWorkout.name?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        visibleWorkout.repetition?.let { (current, total) -> Text("Repetition $current of $total") }
                        if (guide.finished) Text("Workout complete. You can keep recording or stop.")
                        else {
                            Text(stepText(checkNotNull(guide.step)), style = MaterialTheme.typography.titleMedium)
                            if (!paused) targetStatusText(visibleWorkout.target)?.let { Text(it, modifier = Modifier.testTag("target-status")) }
                            Text(listOfNotNull(guide.remainingSeconds?.let { "${it / 60}:%02d remaining".format(it % 60) },
                                guide.remainingMeters?.let { "${Fmt.metres(it)} m remaining" }).joinToString(" · "))
                            guide.next?.let { Text("Next · " + stepText(it), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                val hr = heartRate?.takeIf { now - it.timestampMillis in 0..10_000 }?.bpm
                val cadence = sensors?.cadenceFor(now, currentSport)
                val power = sensors?.powerNow(now)?.takeIf { currentSport.family == ActivityType.RIDE }
                if (hr != null || cadence != null || power != null) {
                    SectionTitle("Sensors")
                    hr?.let { StatTile("Heart rate", it.toString(), "bpm") }
                    cadence?.let { StatTile("Cadence", it.toString(), if (sensors?.stepCadence == true) "spm" else "rpm") }
                    power?.let { StatTile("Power", it.toString(), "W") }
                }
                if (laps.isNotEmpty()) Text("${laps.size} marked ${if (laps.size == 1) "lap" else "laps"}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.discardPrompt.value = true }, enabled = !saving) { Text("Discard recording", color = MaterialTheme.colorScheme.error) }
            }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (!active) Button(onClick = { if (onRecover != null) onRecover() else actions.start(type, selected?.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("record-start")) {
                Text(when (location) {
                    LocationAccess.APP_SETTINGS -> "Open app settings"
                    LocationAccess.DEVICE_SETTINGS -> "Turn on location"
                    else -> if (onRecover != null) "Recover recording" else "Start"
                })
            } else {
                Button(onClick = { if (paused) actions.resume() else actions.pause() }, enabled = !saving && !recoveredAuto, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                    Text(if (saving) "Saving…" else if (recoveredAuto) "Waiting for movement" else if (paused) "Resume" else "Pause")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!paused) OutlinedButton(onClick = actions::markLap, enabled = !saving, modifier = Modifier.weight(0.8f).testTag("lap-button")) { Text("Lap") }
                    OutlinedButton(onClick = actions::stop, enabled = !saving, modifier = Modifier.weight(1.5f)) { Text("Stop and save") }
                }
            }
        }
    }
    if (chooser == "sport") RecordChoice("Choose sport", { chooser = null }) {
        ActivityType.recordableEntries.forEach { sport -> TextButton(onClick = { vm.selectType(sport); chooser = null }, modifier = Modifier.fillMaxWidth()) { Text(Fmt.sportLabel(sport.name)) } }
    }
    if (chooser == "workout") RecordChoice("Follow a workout", { chooser = null }) {
        TextButton(onClick = { vm.selectWorkout(null); chooser = null }) { Text(freeLabel(type)) }
        workouts.filter { it.sport == type }.forEach { workout -> TextButton(onClick = { vm.selectWorkout(workout.id); chooser = null }) { Text(workout.name) } }
    }
    if (chooser == "settings") RecordChoice("Recording settings", { chooser = null }) { RecordingSettings(vm) }
    val needsLocations = save is SaveState.NeedsLocations && save?.sessionId == sessionId && active
    if ((discardPrompt && active) || needsLocations) {
        val dismiss = { vm.discardPrompt.value = false; if (sessionId != null) RecordingStateCenter.dismissSave(sessionId) }
        AlertDialog(onDismissRequest = dismiss,
            title = { Text(if (needsLocations) "Too little location data" else "Discard recording?") },
            text = { Text(if (needsLocations) "This activity needs at least two usable locations to save. Keep recording while the signal improves, or discard it."
                else "The recording and its sensor data will be deleted and cannot be recovered.") },
            confirmButton = { TextButton(onClick = { dismiss(); actions.discardConfirmed() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = dismiss) { Text("Keep recording") } })
    }
}

private fun sportName(sport: ActivityType) = when (sport) {
    ActivityType.RUN -> "Outdoor run"
    ActivityType.RIDE -> "Outdoor ride"
    ActivityType.WALK -> "Outdoor walk"
    else -> Fmt.sportLabel(sport.name)
}
private fun freeLabel(sport: ActivityType) = when (sport.family) {
    ActivityType.RUN -> "Free run"
    ActivityType.RIDE -> "Free ride"
    else -> "Free recording"
}

@Composable
private fun RecordChoice(title: String, close: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { TextButton(onClick = close) { Text("Done") } })
}

@Composable
fun RecordingSettings(vm: RecordViewModel) {
    val autoPause by vm.autoPause.collectAsState()
    val keepOn by vm.keepScreenOn.collectAsState()
    val cues by vm.cues.collectAsState()
    val spoken by vm.spokenCues.collectAsState()
    ToggleRow("Keep screen on while recording", keepOn, vm::setKeepScreenOn)
    ToggleRow("Auto-pause when stationary", autoPause, vm::setAutoPause)
    ToggleRow("Sound and vibration cues", cues, vm::setCues)
    if (cues) ToggleRow("Speak workout cues", spoken, vm::setSpokenCues)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, null)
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
