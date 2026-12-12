package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.contentDescription
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Surface
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.recoveredfitness.core.domain.Workout
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
import com.recoveredfitness.app.ui.components.FocusPanel
import com.recoveredfitness.app.ui.components.ScreenTitle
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
fun TodayScreen(
    ui: TodayUi, recording: RecordingSnapshot, onRecord: () -> Unit, onOpenActivity: (String) -> Unit, onOpenTraining: () -> Unit,
    onMoveMissed: (String, String, java.time.LocalDate) -> Unit = { _, _, _ -> }, onSkipMissed: (String, String) -> Unit = { _, _ -> },
    onImport: (() -> Unit)? = null, onWorkout: ((Workout) -> Unit)? = null, onViewWorkout: ((Workout) -> Unit)? = null, interrupted: Boolean = false
) {
    val running = recording.state == RecordingState.RECORDING || recording.state == RecordingState.PAUSED
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("today"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle("Today", java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.getDefault())))
        if (!ui.loaded) { Text("Loading activities…"); return@Column }
        val upcoming = ui.todayWorkouts.firstOrNull()?.takeUnless { ui.todayDone }
        val firstLaunch = ui.latest == null && ui.goalMeters == null && ui.todayWorkouts.isEmpty() && ui.missed.isEmpty()
        if (interrupted && !running) {
            FocusPanel {
                Text("Unfinished activity", style = MaterialTheme.typography.headlineLarge)
                FilledTonalButton(onClick = onRecord, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open interrupted recording") }
            }
        } else if (firstLaunch && !running) {
            FocusPanel {
                Text("Your first activity starts here.", style = MaterialTheme.typography.headlineLarge)
                Text("Record a run, walk or ride.", style = MaterialTheme.typography.bodyLarge)
                FilledTonalButton(onClick = onRecord, modifier = Modifier.heightIn(min = 48.dp)) { Text("Record an activity") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onImport != null) TextButton(onClick = onImport, modifier = Modifier.weight(1f)) { Text("Import an activity") }
                TextButton(onClick = onOpenTraining, modifier = Modifier.weight(1f)) { Text("Train with a plan") }
            }
            return@Column
        }

        if (upcoming != null) {
            AppCard {
                Text("Next workout · Today", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(upcoming.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                Text(workoutSummary(upcoming), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!running && upcoming.sport.recordable && onWorkout != null) {
                    Button(onClick = { onWorkout(upcoming) }, modifier = Modifier.fillMaxWidth()) { Text("Start workout") }
                }
                OutlinedButton(onClick = { if (onViewWorkout != null) onViewWorkout(upcoming) else onOpenTraining() }, modifier = Modifier.fillMaxWidth()) {
                    Text("View workout")
                }
            }
        } else if (!running) {
            Button(onClick = onRecord, modifier = Modifier.fillMaxWidth()) { Text("Record an activity") }
        }
        if (ui.weekActivities > 0 || ui.goalMeters != null) {
            SectionTitle("Last 7 days")
            if (ui.weekActivities > 0) {
                Text("${Fmt.kilometres(ui.weekMeters)} km", style = MaterialTheme.typography.headlineMedium)
                if (ui.dailyDistance.any { it.second > 0 }) WeekDistance(ui.dailyDistance)
                Text("${ui.weekActivities} ${if (ui.weekActivities == 1) "activity" else "activities"} · ${Fmt.duration(ui.weekMovingMillis)} moving time")
            }
            ui.goalMeters?.takeIf { it > 0 }?.let { goal ->
                Text("${Fmt.kilometres(goal)} km weekly goal", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { (ui.weekMeters / goal).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth())
            }
        }
        ui.latest?.let { latest -> SectionTitle("Latest activity"); ActivityRow(latest) { onOpenActivity(latest.id) } }
        if (ui.missed.isNotEmpty()) {
            SectionTitle("Missed sessions")
            ui.missed.take(3).forEach { session ->
                AppCard(Modifier.testTag("missed-${session.entryId}")) {
                    Text(session.workoutName, style = MaterialTheme.typography.titleSmall)
                    Text("Planned for ${session.date}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onMoveMissed(session.planId, session.entryId, java.time.LocalDate.now()) }, modifier = Modifier.testTag("missed-move-${session.entryId}")) { Text("Move to today") }
                    TextButton(onClick = { onSkipMissed(session.planId, session.entryId) }, modifier = Modifier.testTag("missed-skip-${session.entryId}")) { Text("Skip it") }
                }
            }
        }
        ui.adherence?.adherenceFraction?.let { fraction ->
            SectionTitle("Plan adherence")
            Text("%.0f%% of due sessions completed".format(fraction * 100))
            TextButton(onClick = onOpenTraining) { Text("Open Training") }
        }
    }
}

@Composable
private fun WeekDistance(days: List<Pair<java.time.LocalDate, Double>>) {
    val peak = days.maxOf { it.second }.coerceAtLeast(1.0)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { (date, metres) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {
                contentDescription = "$date, ${Fmt.kilometres(metres)} kilometres"
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height(if (metres > 0) (50 * metres / peak).dp.coerceAtLeast(3.dp) else 1.dp)
                        .background(if (metres > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.shapes.small))
                }
                Text(date.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun ActivityRow(a: ActivitySummary, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("activity-${a.id}"),
        color = MaterialTheme.colorScheme.background, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(a.name ?: Fmt.sportLabel(a.type.name), style = MaterialTheme.typography.titleMedium)
            val day = Fmt.dateTime(a.startedAtMillis)
            val distance = a.metrics.distanceMeters.takeIf { it > 0 }?.let { "${Fmt.kilometres(it)} km" }
            Text(day, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(listOfNotNull(distance, Fmt.duration(a.metrics.activeMillis), a.type.label.takeIf { a.name != null }).joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ActivitiesScreen(
    ui: ActivitiesUi, onFilter: (ActivityType?) -> Unit, onQuery: (String) -> Unit, onSort: (SortOrder) -> Unit,
    onOpen: (String) -> Unit, onAddManual: (() -> Unit)? = null, onImport: (() -> Unit)? = null,
    onRecord: (() -> Unit)? = null, onInsights: (() -> Unit)? = null
) {
    var filters by rememberSaveable { mutableStateOf(false) }
    var add by rememberSaveable { mutableStateOf(false) }
    if (filters) {
        androidx.activity.compose.BackHandler { filters = false }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { filters = false }) { Text("Back") }
            Text("Find activities", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(ui.query, onQuery, label = { Text("Search name or notes") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("activity-query"))
            Text("Sport", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(ui.filter == null, { onFilter(null) }, label = { Text("All") })
                ActivityType.entries.forEach { sport -> FilterChip(ui.filter == sport, { onFilter(sport) }, label = { Text(Fmt.sportLabel(sport.name)) }) }
            }
            Text("Sort by", style = MaterialTheme.typography.labelLarge)
            SortOrder.entries.forEach { sort ->
                FilterChip(ui.sort == sort, { onSort(sort) }, label = { Text(sort.name.lowercase().replaceFirstChar { it.uppercase() }) })
            }
            Button(onClick = { filters = false }, modifier = Modifier.fillMaxWidth()) { Text("Show results") }
        }
        return
    }
    val rows = ui.visible
    val filtered = ui.query.isNotBlank() || ui.filter != null || ui.sort != SortOrder.NEWEST
    Column(Modifier.fillMaxSize().padding(16.dp).testTag("activities"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenTitle("Activities")
        if (filtered && ui.all.isNotEmpty()) Text("${rows.size} of ${ui.all.size} activities", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = { filters = true }, modifier = Modifier.weight(1f)) { Text(if (filtered) "Filters applied" else "Search & filter") }
            if (onAddManual != null || onImport != null) FilledTonalButton(onClick = { add = true }, modifier = Modifier.weight(1f)) { Text("Add activity") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!ui.loaded) item { Text("Loading activities…") }
            else if (rows.isEmpty()) item {
                if (ui.all.isEmpty()) {
                    EmptyState("Your activity library", "Record, enter or import an activity. Your history will appear here.")
                    if (onRecord != null) Button(onClick = onRecord, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Record an activity") }
                } else {
                    EmptyState("No matching activities", "Try another search or clear your filters.")
                    TextButton(onClick = { onFilter(null); onQuery(""); onSort(SortOrder.NEWEST) }) { Text("Clear filters") }
                }
            }
            items(rows, key = { it.id }) { activity ->
                ActivityRow(activity) { onOpen(activity.id) }
                HorizontalDivider()
            }
            if (onInsights != null) item { TextButton(onClick = onInsights) { Text("Totals and personal bests") } }
        }
    }
    if (add) AlertDialog(onDismissRequest = { add = false }, title = { Text("Add activity") },
        text = {
            Column {
                if (onAddManual != null) TextButton(onClick = { add = false; onAddManual() }, modifier = Modifier.testTag("add-manual")) { Text("Add manually") }
                if (onImport != null) TextButton(onClick = { add = false; onImport() }) { Text("Import GPX, TCX or FIT") }
            }
        }, confirmButton = { TextButton(onClick = { add = false }) { Text("Cancel") } }
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ActivityDetailScreen(ui: DetailUi, onBack: () -> Unit, onCursor: (Int?) -> Unit, onSave: (String, String) -> Unit, onDelete: () -> Unit, onExport: ((hideEnds: Boolean) -> Unit)?, onRpe: (Int?) -> Unit = {},
                       onSaveRoute: () -> Unit = {}, onShare: ((ExportFormat, hideEnds: Boolean) -> Unit)? = null, onHealthPermissions: () -> Unit = {}, onHealthExport: () -> Unit = {}, justSaved: Boolean = false) {
    val context: Context = LocalContext.current
    val activity = ui.activity
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("activity-detail"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to activities") }
        if (activity == null) { Text(if (ui.loaded) "This activity no longer exists." else "Loading"); return@Column }
        val s = activity.summary
        if (justSaved) Text("Saved on this device", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text(s.name ?: Fmt.sportLabel(s.type.name), style = MaterialTheme.typography.headlineMedium)
        Text(Fmt.dateTime(s.startedAtMillis) + " \u2022 " + Fmt.sportLabel(s.type.name) + if (s.manual) " \u2022 Entered manually" else "")
        val routePosition = remember { BringIntoViewRequester() }
        val scope = rememberCoroutineScope()
        val hasTrack = activity.points.isNotEmpty()
        var interactive by rememberSaveable(s.id) { mutableStateOf(TrackMaps.onlineTilesEnabled(context)) }
        val map = remember(s.id, interactive) { if (hasTrack) TrackMaps.create(context, interactive) else null }
        if (map != null) androidx.compose.runtime.key(interactive) {
            AndroidView(factory = { map.view.also { map.setTrack(activity.points, breaks = ui.charts?.breaks.orEmpty()) } },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(205.dp).bringIntoViewRequester(routePosition).testTag("route-map"))
            TextButton(onClick = { interactive = !interactive }) { Text(if (interactive) "Show route only" else "Open interactive map") }
        }
        else Text(if (s.manual) "Entered by hand, so there is no track, map or chart." else "This activity has no location track.", modifier = Modifier.testTag("no-track"))
        HorizontalDivider()
        val metrics = s.metrics
        val cycling = s.type.family == ActivityType.RIDE
        val recordedActive = activity.timing.segments.takeIf { it.isNotEmpty() && it.all { segment -> segment.activeMillis != null } }
            ?.sumOf { it.activeMillis ?: 0L }
        val recordedElapsed = recordedActive?.plus(activity.timing.pauses.sumOf { it.durationMillis ?: 0L })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Distance", if (metrics.distanceMeters > 0) Fmt.kilometres(metrics.distanceMeters) else Fmt.NONE, if (metrics.distanceMeters > 0) "km" else "", Modifier.weight(1f))
            StatTile("Active time", Fmt.duration(recordedActive ?: metrics.activeMillis), modifier = Modifier.weight(1f))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(if (cycling) "Moving speed" else "Moving pace", if (metrics.distanceMeters <= 0) Fmt.NONE else if (cycling) Fmt.speedKmh(metrics.averageMovingSpeedMetersPerSecond) else Fmt.pace(metrics.averagePaceSecondsPerKilometer),
                if (metrics.distanceMeters <= 0) "" else if (cycling) "km/h" else "/km", Modifier.weight(1f))
            StatTile("Elapsed time", Fmt.duration(recordedElapsed ?: metrics.elapsedMillis), modifier = Modifier.weight(1f))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Moving time", Fmt.duration(metrics.movingMillis), modifier = Modifier.weight(1f))
            val elevationAvailable = activity.points.any { it.altitudeMeters != null } || metrics.elevationGainMeters > 0
            StatTile("Elevation gain", if (elevationAvailable) Fmt.metres(metrics.elevationGainMeters) else Fmt.NONE, if (elevationAvailable) "m" else "", Modifier.weight(1f))
        }
        if (metrics.maxSpeedMetersPerSecond > 0) StatTile("Max speed", Fmt.speedKmh(metrics.maxSpeedMetersPerSecond), "km/h")
        val charts = ui.charts
        val cursorPoint = ui.cursor?.let { activity.points.getOrNull(it) }
        androidx.compose.runtime.LaunchedEffect(map, cursorPoint) { map?.setCursor(cursorPoint) }
        SectionTitle("Splits")
        if (s.splits.isEmpty()) Text("No complete split data.") else s.splits.forEach {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (it.complete) "Split ${it.index}" else "Partial split", style = MaterialTheme.typography.titleSmall)
                Text("${Fmt.kilometres(it.distanceMeters)} km  ·  ${Fmt.duration(it.durationMillis)}")
            }
        }
        if (activity.laps.isNotEmpty()) {
            SectionTitle("Laps")
            activity.laps.forEach { l ->
                val pace = l.averageSpeedMetersPerSecond.takeIf { it > 0 }?.let { 1000.0 / it }
                val rate = if (cycling) "${Fmt.speedKmh(l.averageSpeedMetersPerSecond)} km/h" else "${Fmt.pace(pace)} /km"
                Text("Lap ${l.index}  ·  ${Fmt.duration(l.activeMillis)}  ·  ${Fmt.kilometres(l.distanceMeters)} km  ·  $rate", modifier = Modifier.testTag("lap-${l.index}"))
            }
        }
        SectionTitle("Effort")
        Text(s.sessionRpe?.let { "Session RPE $it of 10: " + com.recoveredfitness.core.domain.RpeScale.describe(it) + ". Load " + "%.0f".format(com.recoveredfitness.core.domain.RpeScale.sessionLoad(it, s.metrics.activeMillis)) + " AU" } ?: "Not rated", modifier = Modifier.testTag("rpe-value"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..10).forEach { n -> FilterChip(s.sessionRpe == n, { onRpe(n) }, label = { Text("$n") }, modifier = Modifier.testTag("detail-rpe-$n")) }
            if (s.sessionRpe != null) TextButton(onClick = { onRpe(null) }) { Text("Clear") }
        }
        var analysisOpen by rememberSaveable(s.id) { mutableStateOf(false) }
        OutlinedButton(onClick = { analysisOpen = !analysisOpen }, modifier = Modifier.fillMaxWidth()) {
            Text(if (analysisOpen) "Hide full analysis" else "Full analysis")
        }
        if (analysisOpen) {
            if (hasTrack) SectionTitle("Charts")
            if (!hasTrack) {} else if (charts == null || charts.series.none { it.hasData }) EmptyState("No chart data", "This activity has no altitude, speed or heart-rate readings to plot.")
            else charts.series.filter { it.hasData }.forEach { InteractiveChart(it, charts, ui.cursor, onCursor, Modifier.padding(bottom = 8.dp)) }
            if (hasTrack) charts?.series?.filter { !it.hasData }?.forEach { Text("${it.label}: no readings recorded", style = MaterialTheme.typography.bodySmall) }
            if (hasTrack && ui.cursor != null) TextButton(onClick = { scope.launch { routePosition.bringIntoView() } }) { Text("Show selected point on route") }
            ActivityAnalysis(ui.analysis)
            ActivityZonesAndPower(ui.analysis)
        }
        var manageOpen by rememberSaveable(s.id) { mutableStateOf(false) }
        TextButton(onClick = { manageOpen = !manageOpen }, modifier = Modifier.fillMaxWidth()) {
            Text(if (manageOpen) "Hide activity options" else "Edit, export and share")
        }
        if (manageOpen) {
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
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete activity?") },
        text = { Text("This deletes the saved activity and its sensor data from this device. It cannot be undone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

