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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
fun TodayScreen(ui: TodayUi, recording: RecordingSnapshot, onRecord: () -> Unit, onOpenActivity: (String) -> Unit, onOpenTraining: () -> Unit) {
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
fun ActivitiesScreen(ui: ActivitiesUi, onFilter: (ActivityType?) -> Unit, onQuery: (String) -> Unit, onSort: (SortOrder) -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("activities")) {
        Text("Activities", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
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
fun ActivityDetailScreen(ui: DetailUi, onBack: () -> Unit, onCursor: (Int?) -> Unit, onSave: (String, String) -> Unit, onDelete: () -> Unit, onExport: (() -> Unit)?) {
    val context: Context = LocalContext.current
    val activity = ui.activity
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("activity-detail"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to activities") }
        if (activity == null) { Text(if (ui.loaded) "This activity no longer exists." else "Loading"); return@Column }
        val s = activity.summary
        Text(s.name ?: Fmt.sportLabel(s.type.name), style = MaterialTheme.typography.headlineMedium)
        Text(Fmt.dateTime(s.startedAtMillis) + " \u2022 " + Fmt.sportLabel(s.type.name))
        AppCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { StatTile("Distance", Fmt.kilometres(s.metrics.distanceMeters), "km"); StatTile("Moving", Fmt.duration(s.metrics.movingMillis)); StatTile("Elapsed", Fmt.duration(s.metrics.elapsedMillis)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { StatTile("Pace", Fmt.pace(s.metrics.averagePaceSecondsPerKilometer), "/km"); StatTile("Climb", Fmt.metres(s.metrics.elevationGainMeters), "m"); StatTile("Max speed", Fmt.speedKmh(s.metrics.maxSpeedMetersPerSecond), "km/h") }
        }
        val map = remember(activity.summary.id) { TrackMaps.create(context) }
        AndroidView(factory = { map.view.also { map.setTrack(activity.points) } }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(240.dp).testTag("route-map"))
        val charts = ui.charts
        val cursorPoint = ui.cursor?.let { activity.points.getOrNull(it) }
        androidx.compose.runtime.LaunchedEffect(cursorPoint) { map.setCursor(cursorPoint) }
        SectionTitle("Charts")
        if (charts == null || charts.series.none { it.hasData }) EmptyState("No chart data", "This activity has no altitude, speed or heart-rate readings to plot.")
        else charts.series.filter { it.hasData }.forEach { InteractiveChart(it, charts, ui.cursor, onCursor, Modifier.padding(bottom = 8.dp)) }
        charts?.series?.filter { !it.hasData }?.forEach { Text("${it.label}: no readings recorded", style = MaterialTheme.typography.bodySmall) }
        SectionTitle("Splits")
        if (s.splits.isEmpty()) Text("No complete split data.") else s.splits.forEach {
            Text("Split ${it.index}: ${Fmt.kilometres(it.distanceMeters)} km in ${Fmt.duration(it.durationMillis)}" + if (it.complete) "" else " (partial)")
        }
        SectionTitle("Details")
        var name by rememberSaveable(s.id) { mutableStateOf(s.name ?: "") }
        var notes by rememberSaveable(s.id) { mutableStateOf(s.notes ?: "") }
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onSave(name, notes) }) { Text("Save details") }
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (onExport != null) OutlinedButton(onClick = onExport) { Text("Export GPX and TCX") }
        OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete activity") }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete activity?") },
        text = { Text("This deletes the saved activity and its sensor data from this device. It cannot be undone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

