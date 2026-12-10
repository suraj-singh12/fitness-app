package com.recoveredfitness.app.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.recoveredfitness.app.export.ActivityFileExporter
import com.recoveredfitness.app.export.ExportFormat
import com.recoveredfitness.app.maps.TrackMaps
import com.recoveredfitness.app.ui.ActivitiesUi
import com.recoveredfitness.app.ui.DetailUi
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.SortOrder
import com.recoveredfitness.app.ui.TodayUi
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.EmptyState
import com.recoveredfitness.app.ui.components.InteractiveChart
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.app.ui.components.StatTile
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState

@Composable
fun TodayScreen(ui: TodayUi, recording: RecordingSnapshot, onRecord: () -> Unit, onOpenActivity: (String) -> Unit, onOpenTraining: () -> Unit,
                onMoveMissed: (String, String, java.time.LocalDate) -> Unit = { _, _, _ -> }, onSkipMissed: (String, String) -> Unit = { _, _ -> }) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("today"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Today", style = MaterialTheme.typography.headlineMedium)
        if (recording.state == RecordingState.RECORDING || recording.state == RecordingState.PAUSED) {
            AppCard {
                Text(if (recording.state == RecordingState.PAUSED) "Recording paused" else "Recording in progress", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onRecord) { Text("Open recording") }
            }
        }
        SectionTitle("Planned for today")
        if (ui.todayWorkouts.isEmpty()) EmptyState("Nothing planned", "Schedule a workout in the Training tab and it will show here.")
        else ui.todayWorkouts.forEach { w ->
            AppCard {
                Text(w.name, style = MaterialTheme.typography.titleMedium)
                Text(Fmt.sportLabel(w.sport.name) + " \u2022 " + planned(w.plannedDurationSeconds, w.plannedDistanceMeters))
                Text(if (ui.todayDone) "Done" else "Not done yet")
                if (!ui.todayDone && recording.state == RecordingState.IDLE) Button(onClick = onRecord) { Text("Go to Record") }
            }
        }
        if (ui.missed.isNotEmpty()) {
            SectionTitle("Missed sessions")
            ui.missed.take(3).forEach { m ->
                AppCard(Modifier.testTag("missed-${m.entryId}")) {
                    Text(m.workoutName + ", planned " + m.date, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onMoveMissed(m.planId, m.entryId, java.time.LocalDate.now()) }, modifier = Modifier.testTag("missed-move-${m.entryId}")) { Text("Move to today") }
                        OutlinedButton(onClick = { onSkipMissed(m.planId, m.entryId) }, modifier = Modifier.testTag("missed-skip-${m.entryId}")) { Text("Skip it") }
                    }
                }
            }
        }
        SectionTitle("Last 7 days")
        AppCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatTile("Activities", "${ui.weekActivities}"); StatTile("Distance", Fmt.kilometres(ui.weekMeters), "km"); StatTile("Moving", Fmt.duration(ui.weekMovingMillis))
            }
            ui.goalMeters?.let { goal ->
                Text("Weekly goal ${Fmt.kilometres(goal)} km", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { (ui.weekMeters / goal).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth())
            }
        }
        ui.adherence?.adherenceFraction?.let { f ->
            SectionTitle("Plan adherence")
            AppCard { Text("%.0f%% of due sessions completed".format(f * 100)); TextButton(onClick = onOpenTraining) { Text("Open Training") } }
        }
        SectionTitle("Latest activity")
        val latest = ui.latest
        if (latest == null) EmptyState("No activities yet", "Record one, or import GPX, TCX or FIT files from You, classic tools.") else ActivityRow(latest) { onOpenActivity(latest.id) }
    }
}

private fun planned(seconds: Int, meters: Double): String = listOfNotNull(
    if (seconds > 0) "${seconds / 60} min" else null, if (meters > 0) "${Fmt.kilometres(meters)} km" else null).joinToString(" + ").ifEmpty { "open" }

@Composable
fun ActivityRow(a: ActivitySummary, onClick: () -> Unit) {
    AppCard(Modifier.clickable(onClick = onClick).testTag("activity-${a.id}")) {
        Text(a.name ?: Fmt.sportLabel(a.type.name), style = MaterialTheme.typography.titleMedium)
        Text(Fmt.dateTime(a.startedAtMillis) + " \u2022 " + Fmt.sportLabel(a.type.name), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatTile("Distance", Fmt.kilometres(a.metrics.distanceMeters), "km"); StatTile("Moving", Fmt.duration(a.metrics.movingMillis))
            StatTile("Pace", Fmt.pace(a.metrics.averagePaceSecondsPerKilometer), "/km")
        }
    }
}

@Composable
fun ActivitiesScreen(ui: ActivitiesUi, onFilter: (ActivityType?) -> Unit, onQuery: (String) -> Unit, onSort: (SortOrder) -> Unit, onOpen: (String) -> Unit, onAddManual: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("activities")) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Activities", style = MaterialTheme.typography.headlineMedium)
            if (onAddManual != null) OutlinedButton(onClick = onAddManual, modifier = Modifier.testTag("add-manual")) { Text("Add manually") }
        }
        OutlinedTextField(ui.query, onQuery, label = { Text("Search name or notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(ui.filter == null, { onFilter(null) }, label = { Text("All") })
            ActivityType.entries.forEach { t -> FilterChip(ui.filter == t, { onFilter(if (ui.filter == t) null else t) }, label = { Text(Fmt.sportLabel(t.name)) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SortOrder.entries.forEach { s -> FilterChip(ui.sort == s, { onSort(s) }, label = { Text(when (s) { SortOrder.NEWEST -> "Newest"; SortOrder.OLDEST -> "Oldest"; SortOrder.LONGEST -> "Longest" }) }) }
        }
        val items = ui.visible
        if (ui.loaded && items.isEmpty()) EmptyState(if (ui.all.isEmpty()) "No activities yet" else "No match", if (ui.all.isEmpty()) "Recorded and imported activities appear here." else "Change the search or sport filter.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) { items(items, key = { it.id }) { ActivityRow(it) { onOpen(it.id) } } }
    }
}

@Composable
fun ActivityDetailScreen(ui: DetailUi, onBack: () -> Unit, onCursor: (Int?) -> Unit, onSave: (String, String) -> Unit, onDelete: () -> Unit, onExport: ((hideEnds: Boolean) -> Unit)?, onRpe: (Int?) -> Unit = {},
                       onSaveRoute: () -> Unit = {}, onShare: ((ExportFormat, hideEnds: Boolean) -> Unit)? = null, onHealthPermissions: () -> Unit = {}, onHealthExport: () -> Unit = {}) {
    val context: Context = LocalContext.current
    val activity = ui.activity
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("activity-detail"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to activities") }
        if (activity == null) { Text(if (ui.loaded) "This activity no longer exists." else "Loading"); return@Column }
        val s = activity.summary
        Text(s.name ?: Fmt.sportLabel(s.type.name), style = MaterialTheme.typography.headlineMedium)
        Text(Fmt.dateTime(s.startedAtMillis) + " \u2022 " + Fmt.sportLabel(s.type.name) + if (s.manual) " \u2022 Entered manually" else "")
        AppCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { StatTile("Distance", Fmt.kilometres(s.metrics.distanceMeters), "km"); StatTile("Moving", Fmt.duration(s.metrics.movingMillis)); StatTile("Elapsed", Fmt.duration(s.metrics.elapsedMillis)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { StatTile("Pace", Fmt.pace(s.metrics.averagePaceSecondsPerKilometer), "/km"); StatTile("Climb", Fmt.metres(s.metrics.elevationGainMeters), "m"); StatTile("Max speed", Fmt.speedKmh(s.metrics.maxSpeedMetersPerSecond), "km/h") }
        }
        val hasTrack = activity.points.isNotEmpty()
        val map = remember(activity.summary.id) { TrackMaps.create(context) }
        if (hasTrack) AndroidView(factory = { map.view.also { map.setTrack(activity.points) } }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(240.dp).testTag("route-map"))
        else Text(if (s.manual) "Entered by hand, so there is no track, map or chart." else "This activity has no location track.", modifier = Modifier.testTag("no-track"))
        val charts = ui.charts
        val cursorPoint = ui.cursor?.let { activity.points.getOrNull(it) }
        androidx.compose.runtime.LaunchedEffect(cursorPoint) { map.setCursor(cursorPoint) }
        SectionTitle("Effort")
        Text(s.sessionRpe?.let { "Session RPE $it of 10: " + com.recoveredfitness.core.domain.RpeScale.describe(it) + ". Load " + "%.0f".format(com.recoveredfitness.core.domain.RpeScale.sessionLoad(it, s.metrics.activeMillis)) + " AU" } ?: "Not rated", modifier = Modifier.testTag("rpe-value"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..10).forEach { n -> FilterChip(s.sessionRpe == n, { onRpe(n) }, label = { Text("$n") }, modifier = Modifier.testTag("detail-rpe-$n")) }
            if (s.sessionRpe != null) TextButton(onClick = { onRpe(null) }) { Text("Clear") }
        }
        ActivityAnalysis(ui.analysis)
        ActivityZonesAndPower(ui.analysis)
        if (hasTrack) SectionTitle("Charts")
        if (!hasTrack) {} else if (charts == null || charts.series.none { it.hasData }) EmptyState("No chart data", "This activity has no altitude, speed or heart-rate readings to plot.")
        else charts.series.filter { it.hasData }.forEach { InteractiveChart(it, charts, ui.cursor, onCursor, Modifier.padding(bottom = 8.dp)) }
        if (hasTrack) charts?.series?.filter { !it.hasData }?.forEach { Text("${it.label}: no readings recorded", style = MaterialTheme.typography.bodySmall) }
        SectionTitle("Splits")
        if (s.splits.isEmpty()) Text("No complete split data.") else s.splits.forEach {
            Text("Split ${it.index}: ${Fmt.kilometres(it.distanceMeters)} km in ${Fmt.duration(it.durationMillis)}" + if (it.complete) "" else " (partial)")
        }
        if (activity.laps.isNotEmpty()) {
            SectionTitle("Laps")
            activity.laps.forEach { l ->
                val pace = l.averageSpeedMetersPerSecond.takeIf { it > 0 }?.let { 1000.0 / it }
                Text("Lap ${l.index}: ${Fmt.duration(l.activeMillis)}, ${Fmt.kilometres(l.distanceMeters)} km, ${Fmt.pace(pace)} /km", modifier = Modifier.testTag("lap-${l.index}"))
            }
        }
        SectionTitle("Details")
        var name by rememberSaveable(s.id) { mutableStateOf(s.name ?: "") }
        var notes by rememberSaveable(s.id) { mutableStateOf(s.notes ?: "") }
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onSave(name, notes) }) { Text("Save details") }
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (hasTrack) OutlinedButton(onClick = onSaveRoute, modifier = Modifier.testTag("save-route")) { Text("Save track as route") }
        if (onExport != null || onShare != null) {
            SectionTitle("Export")
            var hideEnds by rememberSaveable(s.id) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(hideEnds, { hideEnds = it }, modifier = Modifier.testTag("hide-ends"))
                Text("Hide the start and end of the route (distance set in You > Privacy)")
            }
            ActivityFileExporter.limitation(s.type)?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("export-limitation")) }
            Text(ActivityFileExporter.LIMITS_NOTE, style = MaterialTheme.typography.bodySmall)
            if (onExport != null) OutlinedButton(onClick = { onExport(hideEnds) }, modifier = Modifier.testTag("export-all")) { Text("Export GPX, TCX and FIT") }
            if (onShare != null) {
                OutlinedButton(onClick = { onShare(ExportFormat.GPX, hideEnds) }, modifier = Modifier.testTag("share-gpx")) { Text("Share GPX") }
                OutlinedButton(onClick = { onShare(ExportFormat.FIT, hideEnds) }, modifier = Modifier.testTag("share-fit")) { Text("Share FIT") }
            }
        }
        ui.health?.let { h ->
            SectionTitle("Health Connect")
            AppCard(Modifier.testTag("health")) {
                Text("Provider: ${h.availability}. Permissions: ${if (h.granted) "granted" else "not granted"}. ${if (h.exported) "Already exported from this device." else "Not exported."}")
                Text("Sends this activity, its distance and its heart rate to the Health Connect app on this phone, only when you press the button.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (h.availability == "available" && !h.granted) OutlinedButton(onClick = onHealthPermissions, modifier = Modifier.testTag("health-permissions")) { Text("Grant permissions") }
                    Button(onClick = onHealthExport, enabled = h.availability == "available" && h.granted && !h.exported, modifier = Modifier.testTag("health-export")) { Text("Export") }
                }
            }
        }
        OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete activity") }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete activity?") },
        text = { Text("This deletes the saved activity and its sensor data from this device. It cannot be undone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

