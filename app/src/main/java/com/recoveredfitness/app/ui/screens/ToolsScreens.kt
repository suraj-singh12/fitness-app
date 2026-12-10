package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.recoveredfitness.app.maps.TrackMaps
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.ImportUi
import com.recoveredfitness.app.ui.RoutesUi
import com.recoveredfitness.app.ui.SensorsAccess
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.EmptyState
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.core.sensors.ReconnectPolicy

@Composable
fun SensorsScreen(access: SensorsAccess?, onBack: () -> Unit, nowMillis: () -> Long = System::currentTimeMillis) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("sensors"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to You") }
        Text("Sensors", style = MaterialTheme.typography.headlineMedium)
        if (access == null) { Text("Bluetooth sensors are not available here."); return@Column }
        val status by access.status.collectAsState()
        val candidates by access.candidates.collectAsState()
        val hr by access.heartRate.collectAsState()
        val live by access.live.collectAsState()
        AppCard(Modifier.testTag("sensor-status")) {
            val connection = when (status.state) {
                "CONNECTED" -> "Connected"
                "CONNECTING" -> "Connecting"
                "RECONNECTING" -> "Reconnecting"
                "FAILED" -> "Connection unavailable"
                "SCANNING" -> "Looking for sensors"
                else -> "No sensor connected"
            }
            Text(connection + (status.deviceName?.let { " · $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
            Text("Heart rate, cadence, cycling power and running speed", style = MaterialTheme.typography.bodySmall)
            status.message?.let { Text(it, modifier = Modifier.testTag("sensor-message")) }
        }
        AppCard(Modifier.testTag("sensor-readings")) {
            Text("Latest readings", style = MaterialTheme.typography.labelMedium)
            val m = hr
            if (m == null) Text("Heart rate: no reading")
            else {
                val age = nowMillis() - m.timestampMillis
                Text("Heart rate: ${m.measurement.heartRateBpm} bpm" + if (age > ReconnectPolicy.STALE_MEASUREMENT_MILLIS) " (stale, ${age / 1000} s old)" else "", modifier = Modifier.testTag("sensor-hr"))
            }
            val l = live?.takeIf { nowMillis() - it.timestampMillis in 0..5_000L }
            Text("Cadence: " + (l?.cadence?.let { "%.0f".format(it) + if (l.source == "rsc") " spm" else " rpm" } ?: "no reading"))
            Text("Power: " + (l?.powerWatts?.let { "$it W" } ?: "no reading"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = access::scan, modifier = Modifier.testTag("sensor-scan")) { Text("Scan for sensors") }
            OutlinedButton(onClick = access::disconnect, modifier = Modifier.testTag("sensor-disconnect")) { Text("Disconnect") }
        }
        if (candidates.isNotEmpty()) {
            SectionTitle("Choose a sensor")
            candidates.forEach { c -> AppCard(Modifier.clickable { access.connect(c.address) }.testTag("sensor-${c.address}")) { Text(c.name ?: "Unnamed sensor", style = MaterialTheme.typography.titleSmall); Text("${c.address}  ${c.rssi} dBm", style = MaterialTheme.typography.bodySmall) } }
        } else Text("Nothing is listed yet. Wake the sensor and press Scan.", style = MaterialTheme.typography.bodySmall)
        Text("Select a sensor to connect. Readings are saved with your active recording.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun RoutesScreen(ui: RoutesUi, onOpen: (String) -> Unit, onClose: () -> Unit, onDelete: (String) -> Unit, onBack: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("routes"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val route = ui.selected
        if (route != null) {
            TextButton(onClick = onClose) { Text("Back to routes") }
            Text(route.name, style = MaterialTheme.typography.headlineMedium)
            val map = remember(route.id) { TrackMaps.create(context) }
            AndroidView(factory = { map.view.also { map.setTrack(route.points) } }, modifier = Modifier.fillMaxWidth().height(260.dp).testTag("route-detail-map"))
            Text("${route.points.size} points \u2022 saved ${Fmt.dateTime(route.createdAtMillis)}")
            Text("A route is geometry only: no times, no sensor data, nothing sent anywhere.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { confirming = true }, modifier = Modifier.testTag("route-delete")) { Text("Delete route") }
        } else {
            TextButton(onClick = onBack) { Text("Back to You") }
            Text("Saved routes", style = MaterialTheme.typography.headlineMedium)
            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (ui.loaded && ui.routes.isEmpty()) EmptyState("No saved routes", "Open an activity and choose Save track as route.")
            ui.routes.forEach { (id, name) -> AppCard(Modifier.clickable { onOpen(id) }.testTag("route-$id")) { Text(name, style = MaterialTheme.typography.titleMedium) } }
        }
    }
    val selected = ui.selected
    if (confirming && selected != null) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Delete route?") },
        text = { Text("This permanently deletes the saved route \"${selected.name}\". Activities are not affected.") },
        confirmButton = { TextButton(onClick = { confirming = false; onDelete(selected.id) }, modifier = Modifier.testTag("route-delete-confirm")) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
}

@Composable
fun ImportScreen(ui: ImportUi, onPick: () -> Unit, onCancel: () -> Unit, onOpenImported: (String) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("import"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back to You") }
        Text("Import a file", style = MaterialTheme.typography.headlineMedium)
        Text("GPX, TCX and FIT files are checked for valid times, coordinates and quality before anything is saved. Files over 25 MB are refused. A file that was imported before is recognised and not added twice.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = onPick, enabled = !ui.busy, modifier = Modifier.testTag("import-pick")) { Text("Choose a file") }
        if (ui.busy) OutlinedButton(onClick = onCancel, modifier = Modifier.testTag("import-cancel")) { Text("Cancel import") }
        ui.message?.let { Text(it, modifier = Modifier.testTag("import-message")) }
        ui.importedId?.let { id -> Button(onClick = { onOpenImported(id) }, modifier = Modifier.testTag("import-open")) { Text("Open the activity") } }
    }
}
