package com.recoveredfitness.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.maps.OsmTrackMapView
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.data.IntegrationExportStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RouteStore
import com.recoveredfitness.app.health.HealthConnectManager
import com.recoveredfitness.app.recording.RecordingService
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sensors.BleHeartRateClient
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.export.ActivityImportService
import com.recoveredfitness.core.export.GpxCodec
import com.recoveredfitness.core.export.TcxCodec
import com.recoveredfitness.core.recording.ActivityCalculator
import com.recoveredfitness.core.recording.CalculationPolicy
import com.recoveredfitness.core.recording.TrainingAnalytics
import com.recoveredfitness.core.sensors.HeartRateAnalytics
import com.recoveredfitness.core.sensors.TimedHeartRate
import com.recoveredfitness.core.sync.HttpActivitySyncService
import com.recoveredfitness.core.sync.SyncResult
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private enum class Screen { DASHBOARD, RECORD, HISTORY, DETAIL, IMPORT_EXPORT, PROGRESS, ROUTES, SENSORS, SETTINGS }
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private lateinit var root: LinearLayout
    private lateinit var store: ActivityStore
    private lateinit var database: RecoveredFitnessDatabase
    private lateinit var sensorClient: BleHeartRateClient
    private lateinit var sensorStore: SensorSampleStore
    private lateinit var integrationStore: IntegrationExportStore
    private lateinit var healthConnect: HealthConnectManager
    private lateinit var goalStore: GoalStore
    private lateinit var routeStore: RouteStore
    private var selectedActivityId: String? = null
    private var selectedRouteId: String? = null
    private var screen = Screen.DASHBOARD
    private var filter: ActivityType? = null
    private var sortNewestFirst = true
    private var syncToken: String? = null
    private var pendingStartType: ActivityType? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        database = RecoveredFitnessDatabase(this)
        store = ActivityStore(database)
        sensorClient = (application as RecoveredFitnessApplication).sensorClient
        sensorStore = (application as RecoveredFitnessApplication).sensorStore
        integrationStore = IntegrationExportStore(database)
        healthConnect = HealthConnectManager(this)
        goalStore = GoalStore(database)
        routeStore = RouteStore(database)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        root.setBackgroundColor(if (night) Color.rgb(18, 18, 22) else Color.WHITE)
        setContentView(root)
        render()
    }

    override fun onStart() {
        super.onStart()
        stateJob = scope.launch { RecordingStateCenter.snapshot.collect { if (screen == Screen.RECORD || screen == Screen.DASHBOARD) render() } }
    }

    override fun onStop() { stateJob?.cancel(); stateJob = null; super.onStop() }

    private fun render() {
        root.removeAllViews()
        root.addView(TextView(this).apply { text = "Recovered Fitness"; textSize = 24f; setTextColor(Color.rgb(24, 54, 74)) })
        root.addView(navigation())
        val content = ScrollView(this).apply { addView(when (screen) {
            Screen.DASHBOARD -> dashboard()
            Screen.RECORD -> record()
            Screen.HISTORY -> history()
            Screen.DETAIL -> detail()
            Screen.IMPORT_EXPORT -> importExport()
            Screen.PROGRESS -> progress()
            Screen.ROUTES -> routes()
            Screen.SENSORS -> sensors()
            Screen.SETTINGS -> settings()
        }) }
        root.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun navigation(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Home" to Screen.DASHBOARD, "Record" to Screen.RECORD, "History" to Screen.HISTORY, "Files" to Screen.IMPORT_EXPORT, "Progress" to Screen.PROGRESS, "Routes" to Screen.ROUTES, "Sensors" to Screen.SENSORS, "Settings" to Screen.SETTINGS).forEach { (label, target) ->
            row.addView(Button(this).apply {
                text = label; textSize = 12f; minWidth = 0; minimumWidth = 0; setPadding(24, 0, 24, 0)
                contentDescription = "Open $label screen"
                alpha = if (screen == target) 1.0f else 0.72f
                setOnClickListener { screen = target; render() }
            })
        }
        return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun dashboard(): View {
        val box = vertical()
        val snapshot = RecordingStateCenter.snapshot.value
        box += title(if (snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED) "Recording in progress" else "Ready")
        box += text("Independent offline-first activity tracking. Location and health data are stored locally. Export/share/sync occurs only explicitly; online map tiles are disabled by default because tile requests can expose coarse viewport areas.\n\nRecording state: ${snapshot.state.name.lowercase()}\nSamples this session: ${snapshot.points.size}")
        val weekStart = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val week = store.listActivities().filter { it.startedAtMillis >= weekStart }
        box += title("Last 7 days")
        box += text("${week.size} activities • %.2f km • %.1f moving hours".format(week.sumOf { it.metrics.distanceMeters } / 1000.0, week.sumOf { it.metrics.movingMillis } / 3_600_000.0))
        val newest = store.listActivities().firstOrNull()
        if (newest != null) box += button("Open latest activity") { selectedActivityId = newest.id; screen = Screen.DETAIL; render() }
        box += button("Start recording") { screen = Screen.RECORD; render() }
        return box
    }

    private fun record(): View {
        val box = vertical()
        val snapshot = RecordingStateCenter.snapshot.value
        val typeSelector = Spinner(this)
        val types = ActivityType.entries.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }
        typeSelector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, types)
        box += title("Record activity")
        box += text("Activity type")
        box += typeSelector
        val gpsEnabled = getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        val permission = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        box += text("GPS readiness: " + when {
            !permission -> "location permission missing"
            !gpsEnabled -> "GPS provider disabled"
            else -> "GPS provider available; quality depends on live fixes"
        })
        val selectedType = ActivityType.entries[typeSelector.selectedItemPosition.coerceIn(0, ActivityType.entries.size - 1)]
        val liveMap = OsmTrackMapView(this).apply { setTrack(snapshot.points, livePosition = true) }
        box.addView(liveMap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
        box += title(when (snapshot.state) { RecordingState.RECORDING -> "Recording active"; RecordingState.PAUSED -> "Paused"; RecordingState.STOPPED -> "Stopped"; RecordingState.IDLE -> "Idle" })
        val type = snapshot.activityType ?: selectedType
        val live = if (snapshot.points.size >= 2) ActivityCalculator(CalculationPolicy.forActivity(type)).calculate(snapshot.points, snapshot.breakBeforeSourceIndices) else null
        box += text("Samples: ${snapshot.points.size}\nElapsed: ${snapshot.elapsedMillisAt(System.currentTimeMillis()) / 1000}s\nRecoverable interruption: ${snapshot.interruptionRecoverable}" + if (live == null) "" else "\nDistance: %.2f km\nMoving time: %s\nAverage pace: %s\nRejected low-quality points: ${live.rejectedPointCount}".format(live.metrics.distanceMeters / 1000.0, duration(live.metrics.movingMillis), pace(live.metrics.averagePaceSecondsPerKilometer)))
        val start = button("Start") {
            val needed = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
            if (needed.isNotEmpty()) {
                pendingStartType = selectedType
                requestPermissions(needed, 100)
            } else {
                val chosen = ActivityType.entries[typeSelector.selectedItemPosition.coerceIn(0, ActivityType.entries.size - 1)]
                startService(intent(RecordingService.ACTION_START).putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, chosen.name))
            }
        }
        val pause = button("Pause") { startService(intent(RecordingService.ACTION_PAUSE)) }
        val resume = button("Resume") { startService(intent(RecordingService.ACTION_RESUME)) }
        val stop = button("Stop and save") { startService(intent(RecordingService.ACTION_STOP)) }
        val discard = button("Discard recording") { startService(intent(RecordingService.ACTION_DISCARD)) }
        start.isEnabled = snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED
        pause.isEnabled = snapshot.state == RecordingState.RECORDING
        resume.isEnabled = snapshot.state == RecordingState.PAUSED
        stop.isEnabled = snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED
        discard.isEnabled = stop.isEnabled
        box += start; box += pause; box += resume; box += stop; box += discard
        box += text("Controls are enabled by authoritative service state; invalid transitions are rejected by the recording state machine.", small = true)
        return box
    }

    private fun history(): View {
        val box = vertical()
        box += title("Activity history")
        val filterRow = LinearLayout(this)
        filterRow += button(filter?.name ?: "All sports") { val values = listOf(null) + ActivityType.entries; filter = values[(values.indexOf(filter) + 1) % values.size]; render() }
        filterRow += button(if (sortNewestFirst) "Newest first" else "Oldest first") { sortNewestFirst = !sortNewestFirst; render() }
        box += filterRow
        var items = store.listActivities().filter { filter == null || it.type == filter }
        if (!sortNewestFirst) items = items.reversed()
        if (items.isEmpty()) box += text("No activities match this filter.")
        items.forEach { a ->
            box += button("${dateFormat.format(Date(a.startedAtMillis))}  ${a.name ?: a.type.name.lowercase()}  %.2f km".format(a.metrics.distanceMeters / 1000.0)) {
                selectedActivityId = a.id; screen = Screen.DETAIL; render()
            }
        }
        return box
    }

    private fun detail(): View {
        val box = vertical()
        val id = selectedActivityId ?: run { box += text("No activity selected."); return box }
        val activity = store.loadActivity(id) ?: run { box += text("Activity not found."); return box }
        val a = activity.summary
        box += title(a.name ?: a.type.name.lowercase().replaceFirstChar { it.uppercase() })
        box += text("Start: ${dateFormat.format(Date(a.startedAtMillis))}\nDistance: %.2f km\nElapsed: %s\nMoving: %s\nAverage moving pace: %s\nElevation gain/loss: %.0f m / %.0f m\nMax speed: %.1f km/h\nObserved points: ${activity.points.size}".format(
            a.metrics.distanceMeters / 1000.0, duration(a.metrics.elapsedMillis), duration(a.metrics.movingMillis), pace(a.metrics.averagePaceSecondsPerKilometer), a.metrics.elevationGainMeters, a.metrics.elevationLossMeters, a.metrics.maxSpeedMetersPerSecond * 3.6))
        val trackMap = OsmTrackMapView(this).apply { setTrack(activity.points) }
        box.addView(trackMap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
        box += title("Splits")
        box += text(if (a.splits.isEmpty()) "No complete split data." else a.splits.joinToString("\n") { "Split ${it.index}: %.2f km in %s%s".format(it.distanceMeters / 1000.0, duration(it.durationMillis), if (it.complete) "" else " (partial)") })
        val name = EditText(this).apply { setText(a.name ?: ""); hint = "Activity name" }
        val notes = EditText(this).apply { setText(a.notes ?: ""); hint = "Notes"; minLines = 2 }
        box += title("Edit metadata")
        box += name; box += notes
        box += button("Save metadata") {
            store.editActivityMetadata(id, name.text.toString().ifBlank { null }, notes.text.toString().ifBlank { null })
            toast("Metadata saved; original observations unchanged"); render()
        }
        val heartRates = sensorStore.heartRatesForSession(a.id).map { TimedHeartRate(it.timestampMillis, it.beatsPerMinute) }
        if (heartRates.isNotEmpty()) {
            val hr = HeartRateAnalytics.summarize(heartRates)
            box += title("Measured heart-rate analysis")
            box += text("Samples: ${hr.sampleCount}\nAverage: %.0f bpm\nMaximum: ${hr.maximumBeatsPerMinute} bpm\nTime in zones: ${hr.timeInZoneMillis.entries.joinToString { "Z${it.key} " + duration(it.value) }}\nReference maximum: ${hr.referenceMaximumBeatsPerMinute} bpm engineering default, not a medical estimate".format(hr.averageBeatsPerMinute))
        }
        box += button("Save track as reusable route") {
            val routeName = (a.name ?: "Route ${dateFormat.format(Date(a.startedAtMillis))}") + " route"
            val route = SavedRoute(name = routeName, createdAtMillis = System.currentTimeMillis(), points = activity.points)
            routeStore.saveRoute(route)
            toast("Route saved")
        }
        box += title("Export and share")
        box += button("Export this activity as GPX/TCX") {
            val files = writeExportFiles(activity)
            toast("Exported ${files.first.name} and ${files.second.name}")
        }
        box += button("Share GPX export") {
            val gpx = writeExportFiles(activity).first
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.recoveredfitness.app.fileprovider", gpx)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Share GPX activity"))
        }
        box += title("Health Connect")
        val alreadyExported = integrationStore.alreadyExported(id, "health_connect")
        box += text("Availability: ${healthConnect.availability()}\nExport state: ${if (alreadyExported) "already exported from this device" else "not exported"}")
        box += button("Grant Health Connect permissions") {
            startActivityForResult(healthConnect.permissionContract.createIntent(this, healthConnect.requiredPermissions), 43)
        }
        box += button("Export this activity to Health Connect") {
            scope.launch {
                val result = healthConnect.exportActivity(activity, sensorStore.heartRatesForSession(a.id))
                if (result.isSuccess) {
                    integrationStore.markExported(id, "health_connect")
                    toast("Activity exported to Health Connect")
                } else toast(result.exceptionOrNull()?.message ?: "Health Connect export failed")
                render()
            }
        }
        box += button("Delete activity") {
            AlertDialog.Builder(this).setTitle("Delete activity?").setMessage("This deletes the saved activity and its observations from local storage.")
                .setPositiveButton("Delete") { _, _ -> store.deleteActivity(id); screen = Screen.HISTORY; render() }
                .setNegativeButton("Cancel", null).show()
        }
        return box
    }

    private fun importExport(): View {
        val box = vertical()
        box += title("Import and export")
        box += text("GPX import validates XML, timestamps, coordinates and quality policy before saving. Export writes interoperable GPX/TCX copies into the app-specific exports directory.")
        box += button("Import GPX file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 42)
        }
        box += button("Export newest activity as GPX/TCX") { exportNewest() }
        box += title("Owner-controlled synchronization")
        box += text("Disabled by default. Use only a locally controlled reference endpoint; no production endpoint or credential is embedded. The password is held only in memory for this screen session.")
        val endpoint = EditText(this).apply { hint = "http://127.0.0.1:8080" }
        val user = EditText(this).apply { hint = "test user id" }
        val password = EditText(this).apply { hint = "test password"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box += endpoint; box += user; box += password
        box += button("Register/authenticate reference server") {
            scope.launch {
                val token = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    HttpActivitySyncService.authenticate(endpoint.text.toString().ifBlank { "http://127.0.0.1:8080" }, user.text.toString(), password.text.toString(), register = true)
                }
                syncToken = token
                toast(if (token == null) "Authentication failed" else "Reference server authenticated; token retained in memory only")
            }
        }
        box += button("Upload newest activity once") {
            val activity = store.listActivities().firstOrNull()?.let { store.loadActivity(it.id) }
            val token = syncToken
            if (activity == null || token == null) { toast("Need an activity and an authenticated test session"); return@button }
            scope.launch {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    HttpActivitySyncService(endpoint.text.toString().ifBlank { "http://127.0.0.1:8080" }, token).upload(activity)
                }
                toast(when (result) {
                    is SyncResult.Accepted -> "Uploaded or deduplicated as ${result.remoteId}"
                    is SyncResult.Rejected -> "Upload rejected: ${result.reason}"
                    SyncResult.Offline -> "Reference server unreachable"
                })
            }
        }
        return box
    }

    private fun progress(): View {
        val box = vertical(); val all = store.listActivities()
        box += title("Progress")
        box += text("Total: ${all.size} activities • %.2f km\nMoving time: %s\nElevation gain: %.0f m".format(all.sumOf { it.metrics.distanceMeters } / 1000.0, duration(all.sumOf { it.metrics.movingMillis }), all.sumOf { it.metrics.elevationGainMeters }))
        val stats = TrainingAnalytics.history(all)
        box += text("Longest activity: %.2f km\nFastest average moving speed: %.1f km/h".format(stats.longestActivityMeters / 1000.0, stats.fastestAverageMovingSpeedMetersPerSecond * 3.6))
        box += title("Weekly and monthly trends")
        val weekly = TrainingAnalytics.weekly(all).takeLast(4)
        val monthly = TrainingAnalytics.monthly(all).takeLast(3)
        box += text((weekly + monthly).joinToString("\n") { "${it.periodKey}: ${it.activityCount} activities • %.2f km • ${duration(it.movingMillis)}".format(it.distanceMeters / 1000.0) })
        box += title("Weekly distance goal")
        val goal = goalStore.weeklyDistanceGoal()
        val weekStart = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val weekDistance = all.filter { it.startedAtMillis >= weekStart }.sumOf { it.metrics.distanceMeters }
        val goalInput = EditText(this).apply { hint = "weekly goal kilometres"; setText(goal?.let { "%.1f".format(it.targetValue / 1000.0) } ?: "") }
        box += text("Current: ${goal?.let { "%.1f km target".format(it.targetValue / 1000.0) } ?: "no goal set"} • progress %.2f km".format(weekDistance / 1000.0))
        box += goalInput
        box += button("Save weekly distance goal") {
            val km = goalInput.text.toString().toDoubleOrNull()
            if (km == null || km <= 0.0) toast("Enter a positive kilometre goal") else { goalStore.saveWeeklyDistanceGoal(km * 1000.0); toast("Goal saved"); render() }
        }
        box += title("Sport records")
        ActivityType.entries.forEach { type ->
            val items = all.filter { it.type == type }
            if (items.isNotEmpty()) {
                val best = items.maxBy { it.metrics.distanceMeters }
                box += text("${type.name}: ${items.size} activities, longest %.2f km".format(best.metrics.distanceMeters / 1000.0))
            }
        }
        return box
    }

    private fun routes(): View {
        val box = vertical()
        val selected = selectedRouteId?.let { routeStore.loadRoute(it) }
        if (selected != null) {
            box += title(selected.name)
            val routeMap = OsmTrackMapView(this).apply { setTrack(selected.points) }
            box.addView(routeMap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
            box += text("Points: ${selected.points.size}\nCreated: ${dateFormat.format(Date(selected.createdAtMillis))}\nRoutes are reusable geometry without timestamps, social data, or backend dependency.")
            box += button("Back to route list") { selectedRouteId = null; render() }
            box += button("Delete route") { routeStore.deleteRoute(selected.id); selectedRouteId = null; render() }
            return box
        }
        box += title("Saved routes")
        val routes = routeStore.listRoutes()
        if (routes.isEmpty()) box += text("No saved routes. Open an activity detail and save its track as a reusable route.")
        routes.forEach { (id, name) -> box += button(name) { selectedRouteId = id; render() } }
        return box
    }

    private fun sensors(): View {
        val box = vertical()
        box += title("Sensors")
        val status = sensorClient.status.value
        val measurement = sensorClient.measurement.value
        box += text("Transport: Bluetooth LE heart-rate (Bluetooth SIG public profile)\nState: ${status.state}${status.deviceName?.let { " • " + it } ?: ""}${status.message?.let { "\n" + it } ?: ""}\nLatest heart-rate: ${measurement?.measurement?.heartRateBpm?.let { "$it bpm" } ?: "none"}${measurement?.measurement?.rrIntervalsMilliseconds?.takeIf { it.isNotEmpty() }?.let { "\nRR intervals: " + it.joinToString() + " ms" } ?: ""}")
        box += button("Scan and connect heart-rate sensor") {
            val missing = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
            if (missing.isNotEmpty()) requestPermissions(missing, 101) else sensorClient.scanAndConnect()
        }
        box += button("Disconnect sensor") { sensorClient.disconnect(); render() }
        box += text("No hardware compatibility is claimed without physical-device evidence. Sensor parsing is independently implemented from the public Bluetooth SIG measurement format.", small = true)
        return box
    }

    private fun settings(): View {
        val box = vertical()
        box += title("Settings and privacy")
        box += text("Data is stored locally in SQLite. No account, analytics, advertising or backend synchronization is active in this build. Exported files are created only when you request them.")
        val prefs = getSharedPreferences("privacy", MODE_PRIVATE)
        val onlineTiles = prefs.getBoolean("online_map_tiles", false)
        box += button(if (onlineTiles) "Disable online map tiles" else "Enable online map tiles") {
            prefs.edit().putBoolean("online_map_tiles", !onlineTiles).apply()
            toast(if (!onlineTiles) "Online map tiles enabled; tile providers can observe coarse viewport requests" else "Online map tiles disabled; tracks still render offline")
            render()
        }
        box += button("Delete all saved activities") {
            AlertDialog.Builder(this).setTitle("Delete all activities?").setMessage("This permanently deletes local saved activities.")
                .setPositiveButton("Delete all") { _, _ -> store.listActivities().forEach { store.deleteActivity(it.id) }; render() }
                .setNegativeButton("Cancel", null).show()
        }
        return box
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 43) {
            val granted = healthConnect.permissionContract.parseResult(resultCode, data)
            toast(if (granted.containsAll(healthConnect.requiredPermissions)) "Health Connect permissions granted" else "Health Connect permissions incomplete")
            render()
            return
        }
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            val xml = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (xml == null) { toast("Unable to read selected file"); return }
            when (val result = if (xml.contains("TrainingCenterDatabase")) ActivityImportService().importTcx(xml) else ActivityImportService().importGpx(xml)) {
                is ActivityImportService.ImportResult.Success -> {
                    if (store.loadActivity(result.activity.summary.id) == null) {
                        store.saveActivity(result.activity)
                        toast("Imported activity; ${result.rejectedPointCount} low-quality points rejected" + if (result.warnings.isEmpty()) "" else "; " + result.warnings.joinToString("; "))
                    } else toast("Duplicate import ignored; existing activity opened")
                    selectedActivityId = result.activity.summary.id; screen = Screen.DETAIL; render()
                }
                is ActivityImportService.ImportResult.Failure -> toast(result.reason)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            if (requestCode == 101) sensorClient.scanAndConnect()
            if (requestCode == 100) pendingStartType?.let { startService(intent(RecordingService.ACTION_START).putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, it.name)) }
            pendingStartType = null
        } else toast("Required permission was not granted; the related feature remains unavailable")
    }

    private fun exportNewest() {
        val newest = store.listActivities().firstOrNull()
        val activity = newest?.let { store.loadActivity(it.id) }
        if (activity == null) { toast("No activity available to export"); return }
        val files = writeExportFiles(activity)
        toast("Exported ${files.first.name} and ${files.second.name} to app-specific storage")
    }

    private fun writeExportFiles(activity: com.recoveredfitness.core.domain.RecordedActivity): Pair<File, File> {
        val dir = File(getExternalFilesDir(null), "exports").apply { mkdirs() }
        val gpx = File(dir, "activity-${activity.summary.id}.gpx").apply { writeText(GpxCodec().export(activity)) }
        val tcx = File(dir, "activity-${activity.summary.id}.tcx").apply { writeText(TcxCodec().export(activity)) }
        return gpx to tcx
    }

    private fun intent(action: String) = Intent(this, RecordingService::class.java).setAction(action)
    private fun vertical() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(18, 14, 18, 32)
        background = GradientDrawable().apply {
            setColor(if (nightMode()) Color.rgb(28, 28, 34) else Color.rgb(247, 249, 251))
            cornerRadius = 20f
        }
    }
    private fun title(value: String) = TextView(this).apply { text = value; textSize = 18f; setPadding(0, 18, 0, 8); setTextColor(if (nightMode()) Color.WHITE else Color.rgb(20, 30, 40)) }
    private fun text(value: String, small: Boolean = false) = TextView(this).apply { text = value; textSize = if (small) 12f else 15f; setPadding(0, 6, 0, 8); setTextColor(if (nightMode()) Color.rgb(225, 225, 230) else Color.rgb(40, 40, 46)) }
    private fun button(value: String, action: () -> Unit) = Button(this).apply { text = value; setOnClickListener { action() } }
    private operator fun LinearLayout.plusAssign(view: View) { addView(view) }
    private fun duration(ms: Long): String = "%d:%02d:%02d".format(ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60)
    private fun pace(secondsPerKm: Double?): String = secondsPerKm?.let { "%d:%02d /km".format((it / 60).toInt(), (it % 60).toInt()) } ?: "unavailable"
    private fun nightMode() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
}
