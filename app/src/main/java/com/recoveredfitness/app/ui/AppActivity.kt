package com.recoveredfitness.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.location.LocationManagerCompat
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sensors.BleCandidate
import com.recoveredfitness.app.sensors.BleSensorStatus
import com.recoveredfitness.app.sensors.TimestampedHeartRate
import com.recoveredfitness.core.sensors.LiveSensorReading
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.recoveredfitness.app.RecoveredFitnessApplication
import com.recoveredfitness.app.recording.RecordingService
import com.recoveredfitness.app.ui.screens.LiveCadencePower
import com.recoveredfitness.app.ui.screens.LiveHr
import kotlinx.coroutines.flow.scan
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.app.export.ActivityFileExporter
import com.recoveredfitness.app.export.ExportFormat
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Launcher activity: five-tab Compose shell. It only observes RecordingStateCenter and sends commands to RecordingService. */
class AppActivity : ComponentActivity(), ShellHost {
    private lateinit var container: AppContainer
    /** A recovery request may attach to an existing session only. Starting a new session requires a sport. */
    private data class RecordingRequest(val sport: ActivityType?, val workout: String?, val owner: String)
    private var pendingStart: RecordingRequest? = null
    private var pendingPassphrase: CharArray? = null
    private var pendingBackupOwner = ""

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumeTick.value += 1
        pendingStart?.let { (type, w, owner) ->
            pendingStart = null
            if (hasLocation() && locationEnabled()) sendStart(type, w, owner)
        }
    }
    private val createExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { writeExport(it) } }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) writeBackup(uri) else clearBackupSecret() }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readBackup(uri) else clearBackupSecret() }

    private val btPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) (application as RecoveredFitnessApplication).sensorClient.startScan()
        else RecordingStateCenter.postNotice("Bluetooth permission was not granted, so sensors cannot be scanned")
    }
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importViewModel.importFrom { contentResolver.openInputStream(uri) }
    }
    private val healthPermissions = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resumeTick.value += 1 }
    private val discardRequested = MutableStateFlow(false)
    private val recordingRequested = MutableStateFlow(false)
    private val resumeTick = MutableStateFlow(0)

    private val importViewModel by lazy { ViewModelProvider(this, factory { ImportViewModel(container) })[ImportViewModel::class.java] }
    private val youViewModel by lazy { ViewModelProvider(this, factory { YouViewModel(container) })[YouViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as RecoveredFitnessApplication
        container = app.container
        savedInstanceState?.getString("recordingStartOwner")?.let { owner ->
            val type = savedInstanceState.getString("recordingStartSport")?.let(ActivityType::parse)
            pendingStart = RecordingRequest(type, savedInstanceState.getString("recordingStartWorkout"), owner)
        }
        if (savedInstanceState == null) lifecycleScope.launch(container.io) { clearSharedFiles() }
        val hr = app.sensorClient.measurement.map { m -> m?.let { LiveHr(it.measurement.heartRateBpm, it.timestampMillis) } }.stateIn(lifecycleScope, SharingStarted.WhileSubscribed(5_000), null)
        val cadencePower = app.sensorClient.live.scan(LiveCadencePower(null, 0, null, 0)) { acc, r ->
            if (r == null) LiveCadencePower(null, 0, null, 0) else acc.copy(
                cadence = r.cadence?.let { c -> c.toInt() } ?: acc.cadence, cadenceAtMillis = if (r.cadence != null) r.timestampMillis else acc.cadenceAtMillis,
                stepCadence = if (r.cadence != null) r.source == "rsc" else acc.stepCadence,
                speedReading = r, powerWatts = r.powerWatts ?: acc.powerWatts, powerAtMillis = if (r.powerWatts != null) r.timestampMillis else acc.powerAtMillis)
        }.stateIn(lifecycleScope, SharingStarted.WhileSubscribed(5_000), null)
        val sensorsAccess = object : SensorsAccess {
            private val client = app.sensorClient
            override val status: StateFlow<BleSensorStatus> = client.status
            override val candidates: StateFlow<List<BleCandidate>> = client.candidates
            override val heartRate: StateFlow<TimestampedHeartRate?> = client.measurement
            override val live: StateFlow<LiveSensorReading?> = client.live
            override fun scan() {
                val missing = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
                if (missing.isNotEmpty()) btPermissions.launch(missing) else client.startScan()
            }
            override fun connect(address: String) = client.connect(address)
            override fun disconnect() = client.disconnect()
        }
        handleIntent(intent)
        setContent {
            val dark = isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val live by hr.collectAsState(); val cp by cadencePower.collectAsState()
            AppShell(container, this, live, sensors = cp, sensorsAccess = sensorsAccess, discardRequests = discardRequested, onDiscardHandled = { discardRequested.value = false }, resumeTick = resumeTick, recordingRequests = recordingRequested, onRecordingHandled = { recordingRequested.value = false })
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleIntent(intent) }

    /** The recording notification cannot discard by itself. It opens the app, which asks the user to confirm. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_RECORDING, false) == true) {
            intent.removeExtra(EXTRA_OPEN_RECORDING)
            recordingRequested.value = true
        }
        if (intent?.getBooleanExtra(EXTRA_REQUEST_DISCARD, false) == true) { intent.removeExtra(EXTRA_REQUEST_DISCARD); discardRequested.value = true }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingStart?.let { (sport, workout, owner) ->
            outState.putString("recordingStartSport", sport?.name)
            outState.putString("recordingStartWorkout", workout)
            outState.putString("recordingStartOwner", owner)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() { super.onResume(); resumeTick.value += 1 }

    override fun onStop() { (application as RecoveredFitnessApplication).sensorClient.onUiStopped(); super.onStop() }

    // ---- RecordActions
    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun locationEnabled() = getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true
    override fun locationAccess(): com.recoveredfitness.app.ui.screens.LocationAccess = when {
        !hasLocation() && getPreferences(MODE_PRIVATE).getBoolean("location_asked", false) &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) -> com.recoveredfitness.app.ui.screens.LocationAccess.APP_SETTINGS
        !hasLocation() -> com.recoveredfitness.app.ui.screens.LocationAccess.PERMISSION
        !locationEnabled() -> com.recoveredfitness.app.ui.screens.LocationAccess.DEVICE_SETTINGS
        else -> com.recoveredfitness.app.ui.screens.LocationAccess.READY
    }

    override fun openLocationSettings() {
        val intent = if (hasLocation()) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        runCatching { startActivity(intent) }.onFailure { RecordingStateCenter.postNotice("Open Settings on your device to enable location.") }
    }

    override fun start(type: ActivityType, workoutId: String?) = requestRecording(type, workoutId)

    override fun recoverSession() = requestRecording(null, null)

    private fun requestRecording(type: ActivityType?, workoutId: String?) {
        when (locationAccess()) {
            com.recoveredfitness.app.ui.screens.LocationAccess.APP_SETTINGS,
            com.recoveredfitness.app.ui.screens.LocationAccess.DEVICE_SETTINGS -> { openLocationSettings(); return }
            else -> Unit
        }
        val needed = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
        val owner = container.syncSettings.documentOwner()
        if (needed.isNotEmpty()) {
            if (!hasLocation()) getPreferences(MODE_PRIVATE).edit().putBoolean("location_asked", true).apply()
            pendingStart = RecordingRequest(type, workoutId, owner)
            permissions.launch(needed)
        } else sendStart(type, workoutId, owner)
    }
    private fun sendStart(type: ActivityType?, workoutId: String?, owner: String) {
        if (type == null) {
            startService(serviceIntent(RecordingService.ACTION_REATTACH))
            return
        }
        startService(serviceIntent(RecordingService.ACTION_START)
            .putExtra(RecordingService.EXTRA_ACTIVITY_TYPE, type.name)
            .putExtra(RecordingService.EXTRA_WORKOUT_ID, workoutId)
            .putExtra(RecordingService.EXTRA_WORKOUT_OWNER, owner))
    }
    override fun pause() { startService(serviceIntent(RecordingService.ACTION_PAUSE)) }
    override fun resume() { startService(serviceIntent(RecordingService.ACTION_RESUME)) }
    override fun markLap() { startService(serviceIntent(RecordingService.ACTION_LAP)) }
    override fun stop() { startService(serviceIntent(RecordingService.ACTION_STOP)) }
    override fun discardConfirmed() { startService(serviceIntent(RecordingService.ACTION_DISCARD).putExtra(RecordingService.EXTRA_CONFIRMED, true)) }
    override fun gpsStatus(): String = when (locationAccess()) {
        com.recoveredfitness.app.ui.screens.LocationAccess.READY -> "GPS is checked after Start."
        com.recoveredfitness.app.ui.screens.LocationAccess.PERMISSION -> "Allow precise location to record a route."
        com.recoveredfitness.app.ui.screens.LocationAccess.APP_SETTINGS -> "Enable precise location in app settings."
        com.recoveredfitness.app.ui.screens.LocationAccess.DEVICE_SETTINGS -> "Turn on location to record outdoors."
    }
    private fun serviceIntent(action: String) = Intent(this, RecordingService::class.java).setAction(action)

    // ---- YouHost
    override fun exportJson() { createExport.launch("recovered-fitness-export.json") }
    override fun backup(passphrase: CharArray) { clearBackupSecret(); pendingPassphrase = passphrase; pendingBackupOwner = container.syncSettings.documentOwner(); createBackup.launch("recovered-fitness.rfbackup") }
    override fun restore(passphrase: CharArray) { clearBackupSecret(); pendingPassphrase = passphrase; pendingBackupOwner = container.syncSettings.documentOwner(); openBackup.launch(arrayOf("*/*")) }

    private fun writeExport(uri: Uri) { youViewModel.exportTo({ container.exporter.writeExport(it) }) { contentResolver.openOutputStream(uri) } }
    private fun clearBackupSecret() {
        pendingPassphrase?.fill('\u0000')
        pendingPassphrase = null
        pendingBackupOwner = ""
    }

    override fun onDestroy() {
        clearBackupSecret()
        super.onDestroy()
    }

    private fun writeBackup(uri: Uri) { val p = pendingPassphrase ?: return; pendingPassphrase = null; youViewModel.backupTo(p, pendingBackupOwner) { contentResolver.openOutputStream(uri) } }
    private fun readBackup(uri: Uri) { val p = pendingPassphrase ?: return; pendingPassphrase = null; youViewModel.restoreFrom(p, pendingBackupOwner) { contentResolver.openInputStream(uri) } }

    // ---- ShellHost
    override fun pickImportFile() { importPicker.launch(arrayOf("*/*")) }
    override fun requestHealthPermissions() { container.health.permissionIntent(this)?.let { healthPermissions.launch(it) } }
    /** Files made for sharing live in their own folder, which is emptied before the next share and when the app starts, so they do not pile up. */
    private fun shareDir() = File(getExternalFilesDir(null), "exports/share")
    private fun clearSharedFiles() { runCatching { shareDir().listFiles()?.forEach { it.delete() } } }
    private fun renderExport(id: String, format: ExportFormat, hideEnds: Boolean, dir: File = File(getExternalFilesDir(null), "exports")): File? {
        val activity = container.activities.loadActivity(id) ?: return null
        val privacy = com.recoveredfitness.app.export.PrivacySettings(this)
        val rendered = ActivityFileExporter.render(activity, container.sensors.samplesFor(id), format, hideEnds, privacy.zones(), privacy.trimMeters.toDouble())
        dir.mkdirs()
        return File(dir, rendered.fileName).apply { writeBytes(rendered.bytes) }
    }
    override fun shareActivity(id: String, format: ExportFormat, hideEnds: Boolean) {
        lifecycleScope.launch {
            // Database read, serialization and file write happen off the main thread.
            val result = withContext(container.io) { clearSharedFiles(); runCatching { renderExport(id, format, hideEnds, shareDir()) } }
            val file = result.getOrNull()
            if (file == null) {
                val why = result.exceptionOrNull()?.message ?: "the activity could not be found"
                android.widget.Toast.makeText(this@AppActivity, "Could not prepare the ${format.label} file: $why", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(this@AppActivity, "com.recoveredfitness.app.fileprovider", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = format.mimeType; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share ${format.label} activity"))
        }
    }
    override fun exportActivity(id: String, hideEnds: Boolean, onDone: (String?) -> Unit) {
        lifecycleScope.launch {
            val message = withContext(container.io) {
                runCatching {
                    val files = ExportFormat.entries.map { renderExport(id, it, hideEnds) ?: return@runCatching null }
                    "Exported ${files.joinToString(", ") { it.name }} to app storage" + if (hideEnds) " with the first and last ${com.recoveredfitness.app.export.PrivacySettings(this@AppActivity).trimMeters} m hidden" else ""
                }.getOrNull()
            }
            onDone(message)
        }
    }

    companion object {
        const val EXTRA_REQUEST_DISCARD = "com.recoveredfitness.app.EXTRA_REQUEST_DISCARD"
        const val EXTRA_OPEN_RECORDING = "com.recoveredfitness.app.EXTRA_OPEN_RECORDING"
    }
}
