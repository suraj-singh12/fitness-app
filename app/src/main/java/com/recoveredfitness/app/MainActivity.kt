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
import com.recoveredfitness.app.maps.TrackMapView
import com.recoveredfitness.app.maps.TrackMaps
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.data.IntegrationExportStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RouteStore
import com.recoveredfitness.app.health.HealthConnectManager
import com.recoveredfitness.app.health.HealthExportCoordinator
import com.recoveredfitness.app.health.HealthExportOutcome
import com.recoveredfitness.app.imports.BoundedTextReader
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.core.sensors.ReconnectPolicy
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
import kotlinx.coroutines.CancellationException

class MainActivity : Activity() {
    private enum class Screen { DASHBOARD, RECORD, HISTORY, DETAIL, IMPORT_EXPORT, PROGRESS, ROUTES, SENSORS, SETTINGS }
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private lateinit var root: LinearLayout
    private lateinit var store: ActivityStore
    private lateinit var database: RecoveredFitnessDatabase
    private val syncCoordinator by lazy { com.recoveredfitness.app.sync.SyncCoordinator.from(this, database) }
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
    private var selectedType: ActivityType = ActivityType.RUN
    private var importJob: Job? = null
    private var tickJob: Job? = null
    private var noticeJob: Job? = null
    private var sensorJob: Job? = null
    private var lastRenderedState: RecordingState? = null
    private var lastRenderedSession: String? = null
    private var lastMapUpdateMillis = 0L
    private var lastMapSampleCount = -1
    private var liveStatusView: TextView? = null
    private var liveMap: TrackMapView? = null
    private var heartRateView: TextView? = null
    private lateinit var exportCoordinator: HealthExportCoordinator
    private lateinit var diagnosticsStore: RecoveryDiagnosticsStore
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
        exportCoordinator = HealthExportCoordinator(integrationStore)
        diagnosticsStore = RecoveryDiagnosticsStore(database)
        savedInstanceState?.getString("selectedType")?.let { name -> ActivityType.entries.firstOrNull { it.name == name }?.let { selectedType = it } }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        root.setBackgroundColor(if (night) Color.rgb(18, 18, 22) else Color.WHITE)
        setContentView(root)
        render()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** The notification cannot discard directly; it opens the app on this confirmation. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_DISCARD, false) == true) {
            intent.removeExtra(EXTRA_REQUEST_DISCARD)
            screen = Screen.RECORD
            render()
            confirmDiscard()
        }
    }

    private fun confirmDiscard() {
        AlertDialog.Builder(this).setTitle("Discard recording?")
            .setMessage("The recording and its sensor data will be deleted and cannot be recovered.")
            .setPositiveButton("Discard") { _, _ -> startService(intent(RecordingService.ACTION_DISCARD).putExtra(RecordingService.EXTRA_CONFIRMED, true)) }
            .setNegativeButton("Keep recording", null).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("selectedType", selectedType.name)
    }

    override fun onDestroy() {
        importJob?.cancel()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        // A full rebuild happens only when the structure changes (state or session). Sample updates refresh text in place.
        stateJob = scope.launch {
            RecordingStateCenter.snapshot.collect { snap ->
                val structural = snap.state != lastRenderedState || snap.sessionId != lastRenderedSession
                if (structural) {
                    lastRenderedState = snap.state; lastRenderedSession = snap.sessionId
                    if (screen == Screen.RECORD || screen == Screen.DASHBOARD) render()
                } else if (screen == Screen.RECORD) refreshRecordingViews()
            }
        }
        tickJob = scope.launch { while (isActive) { delay(1000); if (screen == Screen.RECORD) refreshRecordingViews() } }
        noticeJob = scope.launch { RecordingStateCenter.notices.collect { if (it.isNotEmpty()) RecordingStateCenter.consumeNotices().forEach { m -> toast(m) } } }
        sensorJob = scope.launch {
            launch { sensorClient.status.collect { if (screen == Screen.SENSORS) render() } }
            launch { sensorClient.candidates.collect { if (screen == Screen.SENSORS) render() } }
            launch { sensorClient.measurement.collect { refreshHeartRateView() } }
        }
    }

    override fun onStop() {
        stateJob?.cancel(); tickJob?.cancel(); noticeJob?.cancel(); sensorJob?.cancel()
        stateJob = null; tickJob = null; noticeJob = null; sensorJob = null
        sensorClient.onUiStopped()
        super.onStop()
    }

    private fun render() {
        liveStatusView = null; liveMap = null; heartRateView = null; lastMapSampleCount = -1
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
        box += text("Independent offline-first activity tracking. Location and health data are stored locally. Export/share/sync occurs only explicitly; online map tiles are disabled by default because tile requests can expose coarse viewport areas.\n\nRecording state: ${snapshot.state.name.lowercase()}\nSamples this session: ${RecordingStateCenter.live.value.sampleCount}")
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
        val types = ActivityType.recordableEntries.map { it.label }
        typeSelector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, types)
        typeSelector.setSelection(ActivityType.recordableEntries.indexOf(snapshot.activityType ?: selectedType).coerceAtLeast(0))
        typeSelector.isEnabled = snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED
        // The choice is stored when the user makes it, so a permission prompt or activity recreation cannot lose it.
        typeSelector.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (typeSelector.isEnabled) selectedType = ActivityType.recordableEntries[position.coerceIn(0, ActivityType.recordableEntries.size - 1)]
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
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
        val map = TrackMaps.create(this)
        liveMap = map
        box.addView(map.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
        box += title(when (snapshot.state) { RecordingState.RECORDING -> "Recording active"; RecordingState.PAUSED -> "Paused"; RecordingState.STOPPED -> "Stopped"; RecordingState.IDLE -> "Idle" })
        val status = text("")
        liveStatusView = status
        box += status
        refreshRecordingViews()
        val start = button("Start") {
            val needed = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
            if (needed.isNotEmpty()) requestPermissions(needed, 100) else startRecording(selectedType)
        }
        val pause = button("Pause") { startService(intent(RecordingService.ACTION_PAUSE)) }
        val resume = button("Resume") { startService(intent(RecordingService.ACTION_RESUME)) }
        val stop = button("Stop and save") { startService(intent(RecordingService.ACTION_STOP)) }
        val discard = button("Discard recording") { confirmDiscard() }
        start.isEnabled = snapshot.state == RecordingState.IDLE || snapshot.state == RecordingState.STOPPED
        pause.isEnabled = snapshot.state == RecordingState.RECORDING
        resume.isEnabled = snapshot.state == RecordingState.PAUSED
        stop.isEnabled = snapshot.state == RecordingState.RECORDING || snapshot.state == RecordingState.PAUSED
        discard.isEnabled = stop.isEnabled
        box += start; box += pause; box += resume; box += stop; box += discard
        box += text("Controls are enabled by authoritative service state; invalid transitions are rejected by the recording state machine.", small = true)
        return box
    }

    private fun startRecording(type: ActivityType) {
        startService(intent(RecordingService.ACTION_START).putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, type.name))
    }

    /** Updates the live numbers and map in place. Metrics come from the incrementally maintained [RecordingStateCenter.live]. */
    private fun refreshRecordingViews() {
        val view = liveStatusView ?: return
        val snapshot = RecordingStateCenter.snapshot.value
        val live = RecordingStateCenter.live.value
        val elapsed = snapshot.elapsedMillisAt(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())
        view.text = "Samples: ${live.sampleCount}\nElapsed: ${duration(elapsed)}\nPaused: ${duration(snapshot.pausedMillisAt(android.os.SystemClock.elapsedRealtime()))}\nRecoverable interruption: ${snapshot.interruptionRecoverable}" +
            if (live.sampleCount < 2) "" else "\nDistance: %.2f km\nMoving time: %s\nAverage pace: %s\nRejected low-quality points: ${live.rejectedPointCount}".format(live.metrics.distanceMeters / 1000.0, duration(live.metrics.movingMillis), pace(live.metrics.averagePaceSecondsPerKilometer))
        val now = android.os.SystemClock.elapsedRealtime()
        if (snapshot.points.size != lastMapSampleCount && now - lastMapUpdateMillis >= 3_000) {
            lastMapSampleCount = snapshot.points.size
            lastMapUpdateMillis = now
            liveMap?.setTrack(snapshot.points, livePosition = true)
        }
    }

    private fun refreshHeartRateView() {
        val view = heartRateView ?: return
        view.text = heartRateText()
    }

    private fun heartRateText(): String {
        val m = sensorClient.measurement.value ?: return "Latest heart-rate: none"
        val age = System.currentTimeMillis() - m.timestampMillis
        val stale = age > ReconnectPolicy.STALE_MEASUREMENT_MILLIS
        return "Latest heart-rate: ${m.measurement.heartRateBpm} bpm" + (if (stale) " (stale, ${age / 1000}s old)" else "") +
            (m.measurement.rrIntervalsMilliseconds.takeIf { it.isNotEmpty() }?.let { "\nRR intervals: " + it.joinToString() + " ms" } ?: "")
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
        val trackMap = TrackMaps.create(this).apply { setTrack(activity.points) }
        box.addView(trackMap.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
        box += text(timingText(activity))
        box += title("Splits")
        box += text(if (a.splits.isEmpty()) "No complete split data." else a.splits.joinToString("\n") { "Split ${it.index}: %.2f km in %s%s".format(it.distanceMeters / 1000.0, duration(it.durationMillis), if (it.complete) "" else " (partial)") })
        val name = EditText(this).apply { setText(a.name ?: ""); hint = "Activity name" }
        val notes = EditText(this).apply { setText(a.notes ?: ""); hint = "Notes"; minLines = 2 }
        box += title("Edit metadata")
        box += name; box += notes
        box += button("Save metadata") {
            store.editActivityMetadata(id, name.text.toString().ifBlank { null }, notes.text.toString().ifBlank { null })
            runCatching { syncCoordinator.onMetadataEdited(id) }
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
                when (val outcome = exportCoordinator.exportOnce(id) { healthConnect.exportActivity(activity, sensorStore.heartRatesForSession(a.id)) }) {
                    HealthExportOutcome.Exported -> toast("Activity exported to Health Connect")
                    HealthExportOutcome.AlreadyExported -> toast("Already exported; nothing was sent again")
                    HealthExportOutcome.InProgress -> toast("An export of this activity is already running")
                    is HealthExportOutcome.Failed -> toast(outcome.message)
                }
                render()
            }
        }.also { it.isEnabled = !alreadyExported }
        box += button("Delete activity") {
            AlertDialog.Builder(this).setTitle("Delete activity?").setMessage("This deletes the saved activity and its observations from local storage.")
                .setPositiveButton("Delete") { _, _ -> store.deleteActivity(id); runCatching { syncCoordinator.onDeleted(listOf(id)) }; screen = Screen.HISTORY; render() }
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
        if (importJob?.isActive == true) box += button("Cancel running import") { importJob?.cancel(); render() }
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
            val routeMap = TrackMaps.create(this).apply { setTrack(selected.points) }
            box.addView(routeMap.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 620))
            box += text("Points: ${selected.points.size}\nCreated: ${dateFormat.format(Date(selected.createdAtMillis))}\nRoutes are reusable geometry without timestamps, social data, or backend dependency.")
            box += button("Back to route list") { selectedRouteId = null; render() }
            box += button("Delete route") {
                AlertDialog.Builder(this).setTitle("Delete route?").setMessage("This permanently deletes the saved route \"${selected.name}\". Activities are not affected.")
                    .setPositiveButton("Delete") { _, _ -> routeStore.deleteRoute(selected.id); selectedRouteId = null; render() }
                    .setNegativeButton("Cancel", null).show()
            }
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
        box += text("Transport: Bluetooth LE heart-rate (Bluetooth SIG public profile)\nState: ${status.state}${status.deviceName?.let { " • " + it } ?: ""}${status.message?.let { "\n" + it } ?: ""}")
        val hr = text(heartRateText())
        heartRateView = hr
        box += hr
        box += button("Scan for heart-rate sensors") {
            val missing = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
            if (missing.isNotEmpty()) requestPermissions(missing, 101) else sensorClient.startScan()
        }
        val found = sensorClient.candidates.value
        if (found.isNotEmpty()) box += title("Choose a sensor")
        found.forEach { c -> box += button("${c.name ?: "Unnamed sensor"}  ${c.address}  ${c.rssi} dBm") { sensorClient.connect(c.address) } }
        box += button("Disconnect sensor") { sensorClient.disconnect(); render() }
        box += text("Nothing connects without your selection. Heart-rate is stored only while a recording is running. No hardware compatibility is claimed without physical-device evidence.", small = true)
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
                .setPositiveButton("Delete all") { _, _ -> val all = store.listActivities().map { it.id }; store.deleteActivities(all); runCatching { syncCoordinator.onDeleted(all) }; render() }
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
            importJob?.cancel()
            toast("Importing in the background")
            importJob = scope.launch { importFile(uri) }
        }
    }

    /** Reads and parses off the main thread with a size limit; the user can cancel and failures are written to diagnostics. */
    private suspend fun importFile(uri: Uri) {
        try {
            val result = withContext(Dispatchers.IO) {
                val parsed = try {
                    contentResolver.openInputStream(uri)?.use { raw ->
                        val input = java.io.BufferedInputStream(raw, 8192)
                        input.mark(4096)
                        val head = ByteArray(4096); val n = input.read(head).coerceAtLeast(0); input.reset()
                        ActivityImportService().importStream(ActivityImportService.Format.detect(head, n), input, limitBytes = BoundedTextReader.DEFAULT_LIMIT_BYTES) { !isActive }
                    }
                } catch (e: com.recoveredfitness.core.export.ImportCancelledException) { throw CancellationException("import cancelled") } ?: return@withContext null
                val duplicate = parsed is ActivityImportService.ImportResult.Success && store.loadActivity(parsed.activity.summary.id) != null
                if (parsed is ActivityImportService.ImportResult.Success && !duplicate) {
                    store.saveActivityWithSensors(parsed.activity, parsed.sensorSamples)
                    runCatching { syncCoordinator.onActivitySaved(parsed.activity.summary.id) }
                }
                parsed to duplicate
            }
            if (result == null) { toast("Unable to read selected file"); return }
            when (val parsed = result.first) {
                is ActivityImportService.ImportResult.Success -> {
                    if (result.second) toast("Duplicate import ignored; existing activity opened")
                    else toast("Imported activity; ${parsed.rejectedPointCount} low-quality points rejected" + if (parsed.warnings.isEmpty()) "" else "; " + parsed.warnings.joinToString("; "))
                    selectedActivityId = parsed.activity.summary.id; screen = Screen.DETAIL; render()
                }
                is ActivityImportService.ImportResult.Failure -> {
                    withContext(Dispatchers.IO) { diagnosticsStore.record("import", null, parsed.reason) }
                    toast(parsed.reason)
                }
            }
        } catch (e: CancellationException) {
            toast("Import cancelled")
            throw e
        } catch (e: Exception) {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { diagnosticsStore.record("import", null, "${e.javaClass.simpleName}: ${e.message}") } }
            toast("Import failed: ${e.message}")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            if (requestCode == 101) sensorClient.startScan()
            if (requestCode == 100) startRecording(selectedType)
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

    private fun timingText(activity: com.recoveredfitness.core.domain.RecordedActivity): String {
        val t = activity.timing
        val pauseSummary = com.recoveredfitness.core.domain.PauseType.entries.map { type -> type to t.pauses.filter { it.type == type } }.filter { it.second.isNotEmpty() }
            .joinToString { (type, list) -> "${list.size} ${type.name.lowercase()} (${duration(list.sumOf { it.durationMillis ?: 0L })})" }
        val provenance = activity.provenance?.let { "\nCalculated with ${it.methodVersion}, input ${it.inputHash.take(12)}" } ?: ""
        return "Active time: ${duration(a(activity))}\nPauses: ${pauseSummary.ifEmpty { "none" }}" + (if (t.discontinuities.isEmpty()) "" else "\nInterruptions: ${t.discontinuities.joinToString { it.kind.name.lowercase() + " " + duration(it.gapMillis) }}") + provenance
    }
    private fun a(activity: com.recoveredfitness.core.domain.RecordedActivity) = activity.summary.metrics.activeMillis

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

    companion object { const val EXTRA_REQUEST_DISCARD = "com.recoveredfitness.app.EXTRA_REQUEST_DISCARD" }
}
