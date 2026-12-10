package com.recoveredfitness.app.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recoveredfitness.app.data.StoredHeartRateSample
import com.recoveredfitness.app.health.HealthConnectManager
import com.recoveredfitness.app.imports.BoundedTextReader
import com.recoveredfitness.app.sensors.BleCandidate
import com.recoveredfitness.app.sensors.BleSensorStatus
import com.recoveredfitness.app.sensors.TimestampedHeartRate
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.export.ActivityImportService
import com.recoveredfitness.core.export.ImportCancelledException
import com.recoveredfitness.core.sensors.LiveSensorReading
import java.io.BufferedInputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The tools reached from You. */
enum class Tool { SENSORS, ROUTES, IMPORT }

/** What the sensors screen needs from the Bluetooth client. The activity implements it and asks for the Bluetooth permissions before it scans. */
interface SensorsAccess {
    val status: StateFlow<BleSensorStatus>
    val candidates: StateFlow<List<BleCandidate>>
    val heartRate: StateFlow<TimestampedHeartRate?>
    val live: StateFlow<LiveSensorReading?>
    fun scan()
    fun connect(address: String)
    fun disconnect()
}

/** Health Connect behind an interface, so the screens and their tests do not need the provider app. */
interface HealthGateway {
    fun availability(): String
    suspend fun permissionsGranted(): Boolean
    /** The system screen that asks for the permissions, or null when Health Connect is not available. */
    fun permissionIntent(context: Context): Intent?
    suspend fun export(activity: RecordedActivity, heartRates: List<StoredHeartRateSample>): Result<Unit>
}

class RealHealthGateway(context: Context) : HealthGateway {
    private val manager = HealthConnectManager(context.applicationContext)
    override fun availability() = manager.availability()
    override suspend fun permissionsGranted() = runCatching { manager.grantedPermissions().containsAll(manager.requiredPermissions) }.getOrDefault(false)
    override fun permissionIntent(context: Context): Intent? = if (manager.availability() == "available") manager.permissionContract.createIntent(context, manager.requiredPermissions) else null
    override suspend fun export(activity: RecordedActivity, heartRates: List<StoredHeartRateSample>) = manager.exportActivity(activity, heartRates)
}

// ---------------------------------------------------------------- Import

data class ImportUi(val busy: Boolean = false, val message: String? = null, val importedId: String? = null)

/** Imports GPX, TCX or FIT off the main thread with a size limit and a cancel. Failures are written to diagnostics, and a file already imported is recognised by its content id. */
class ImportViewModel(private val c: AppContainer) : ViewModel() {
    private val mutable = MutableStateFlow(ImportUi())
    val state: StateFlow<ImportUi> = mutable
    private var job: Job? = null

    fun importFrom(open: () -> InputStream?) {
        job?.cancel()
        mutable.value = ImportUi(busy = true, message = "Importing")
        // Started lazily so that `job` is set before the body runs. A cancel that arrives early then still reaches this import.
        val started = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val outcome = withContext(c.io) {
                    val parsed = try {
                        open()?.use { raw ->
                            val input = BufferedInputStream(raw, 8192)
                            input.mark(4096)
                            val head = ByteArray(4096); val n = input.read(head).coerceAtLeast(0); input.reset()
                            ActivityImportService().importStream(ActivityImportService.Format.detect(head, n), input, limitBytes = BoundedTextReader.DEFAULT_LIMIT_BYTES) { !isActive }
                        }
                    } catch (e: ImportCancelledException) { throw CancellationException("import cancelled") } ?: return@withContext null
                    val duplicate = parsed is ActivityImportService.ImportResult.Success && c.activities.loadActivity(parsed.activity.summary.id) != null
                    if (parsed is ActivityImportService.ImportResult.Success && !duplicate) {
                        c.activities.saveActivityWithSensors(parsed.activity, parsed.sensorSamples)
                        runCatching { c.sync.onActivitySaved(parsed.activity.summary.id) }
                    }
                    parsed to duplicate
                }
                mutable.value = when {
                    outcome == null -> ImportUi(message = "Unable to read the selected file")
                    outcome.first is ActivityImportService.ImportResult.Success -> {
                        val ok = outcome.first as ActivityImportService.ImportResult.Success
                        val warnings = if (ok.warnings.isEmpty()) "" else "; " + ok.warnings.joinToString("; ")
                        ImportUi(message = if (outcome.second) "That file was imported before. The existing activity was kept." else "Imported. ${ok.rejectedPointCount} low-quality points were rejected$warnings", importedId = ok.activity.summary.id)
                    }
                    else -> {
                        val reason = (outcome.first as ActivityImportService.ImportResult.Failure).reason
                        withContext(c.io) { runCatching { c.diagnostics.record("import", null, reason) } }
                        ImportUi(message = reason)
                    }
                }
            } catch (e: CancellationException) {
                mutable.value = ImportUi(message = "Import cancelled")
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable + c.io) { runCatching { c.diagnostics.record("import", null, "${e.javaClass.simpleName}: ${e.message}") } }
                mutable.value = ImportUi(message = "Import failed: ${e.message}")
            }
        }
        job = started
        started.start()
    }

    fun cancel() { job?.cancel() }
    fun clear() { mutable.value = ImportUi() }
}

// ---------------------------------------------------------------- Routes

data class RoutesUi(val loaded: Boolean = false, val routes: List<Pair<String, String>> = emptyList(), val selected: SavedRoute? = null, val message: String? = null)

class RoutesViewModel(private val c: AppContainer) : ViewModel() {
    private val mutable = MutableStateFlow(RoutesUi())
    val state: StateFlow<RoutesUi> = mutable

    fun refresh() = viewModelScope.launch {
        val list = withContext(c.io) { c.routes.listRoutes() }
        mutable.update { it.copy(loaded = true, routes = list, selected = it.selected?.let { s -> if (list.any { r -> r.first == s.id }) s else null }) }
    }

    fun open(id: String) = viewModelScope.launch {
        val route = withContext(c.io) { c.routes.loadRoute(id) }
        mutable.update { it.copy(selected = route) }
    }

    fun close() = mutable.update { it.copy(selected = null) }

    /** The caller has already asked the user to confirm. Activities are not affected. */
    fun delete(id: String) = viewModelScope.launch {
        withContext(c.io) { c.routes.deleteRoute(id) }
        mutable.update { it.copy(selected = null, message = "Route deleted") }
        refresh()
    }
}
