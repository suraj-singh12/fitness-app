package com.recoveredfitness.app.ui

import android.content.Context
import com.recoveredfitness.app.backup.AppDataExporter
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.AthleteProfileStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RouteStore
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.data.TrainingStore
import com.recoveredfitness.app.sync.SyncCoordinator
import com.recoveredfitness.app.sync.SyncScheduler
import com.recoveredfitness.app.sync.SyncSettings
import com.recoveredfitness.app.sync.TokenVault
import com.recoveredfitness.app.sync.WorkManagerSyncScheduler
import com.recoveredfitness.core.sync.TokenStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The stores the screens read, built once per process. Tests pass their own token store, scheduler and dispatcher, so no Keystore,
 * WorkManager or background thread is needed to exercise the UI.
 */
class AppContainer(
    val context: Context,
    val database: RecoveredFitnessDatabase,
    val tokens: TokenStore = TokenVault(context),
    scheduler: SyncScheduler = WorkManagerSyncScheduler(context),
    val io: CoroutineDispatcher = Dispatchers.IO,
    val health: HealthGateway = RealHealthGateway(context)
) {
    val syncSettings = SyncSettings(context)
    val sync = SyncCoordinator(database, syncSettings, tokens, scheduler)
    private val documentOwner = syncSettings::documentOwner
    val activities = ActivityStore(database)
    val sensors = SensorSampleStore(database)
    val goals = GoalStore(database, documentOwner)
    val routes = RouteStore(database)
    val training = TrainingStore(database, owner = documentOwner)
    val profile = AthleteProfileStore(database, owner = documentOwner)
    val exporter = AppDataExporter(database, owner = documentOwner)
    val diagnostics = com.recoveredfitness.app.data.RecoveryDiagnosticsStore(database)
    val integrations = com.recoveredfitness.app.data.IntegrationExportStore(database)
    val healthExports = com.recoveredfitness.app.health.HealthExportCoordinator(integrations)
    val insights by lazy { InsightsRepository(this) }
}
