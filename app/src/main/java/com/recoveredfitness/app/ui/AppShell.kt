package com.recoveredfitness.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.ui.screens.ActivitiesScreen
import com.recoveredfitness.app.ui.screens.ActivityDetailScreen
import com.recoveredfitness.app.ui.screens.ImportScreen
import com.recoveredfitness.app.ui.screens.SyncActions
import com.recoveredfitness.app.ui.screens.InsightsScreen
import com.recoveredfitness.app.ui.screens.RoutesScreen
import com.recoveredfitness.app.ui.screens.SensorsScreen
import com.recoveredfitness.app.ui.screens.LiveHr
import com.recoveredfitness.app.ui.screens.ManualEntryScreen
import com.recoveredfitness.app.ui.screens.RecordActions
import com.recoveredfitness.app.ui.screens.RecordScreen
import com.recoveredfitness.app.ui.screens.TodayScreen
import com.recoveredfitness.app.ui.screens.TrainingScreen
import com.recoveredfitness.app.ui.screens.YouHost
import com.recoveredfitness.app.ui.screens.YouScreen
import com.recoveredfitness.app.ui.theme.AppTheme
import com.recoveredfitness.app.export.ExportFormat
import java.time.LocalDate

enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Filled.Home), ACTIVITIES("Activities", Icons.Filled.List), RECORD("Record", Icons.Filled.AddCircle),
    TRAINING("Training", Icons.Filled.DateRange), YOU("You", Icons.Filled.Person)
}

/** What the activity provides to the shell: recording commands, pickers, and a way to export one activity. */
interface ShellHost : RecordActions, YouHost {
    /** Writes GPX, TCX and FIT files off the main thread and reports the message to show (null on failure) on the main thread. [hideEnds] removes the first and last 200 m of the route. */
    fun exportActivity(id: String, hideEnds: Boolean, onDone: (String?) -> Unit)
    /** Writes one activity in [format] and opens the system share sheet. [hideEnds] removes the first and last 200 m of the route. */
    fun shareActivity(id: String, format: ExportFormat, hideEnds: Boolean)
    /** Opens the system screen for the files to import. The chosen file comes back through [ImportViewModel]. */
    fun pickImportFile()
    fun requestHealthPermissions()
}

@Composable
fun AppShell(
    container: AppContainer, host: ShellHost, heartRate: LiveHr?, dark: Boolean? = null, initialTab: Tab = Tab.TODAY, ticking: Boolean = true,
    sensors: com.recoveredfitness.app.ui.screens.LiveCadencePower? = null,
    sensorsAccess: SensorsAccess? = null,
    /** Set by the notification's Discard action. The shell opens Record and asks the user to confirm, then calls [onDiscardHandled]. */
    discardRequests: kotlinx.coroutines.flow.StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false), onDiscardHandled: () -> Unit = {},
    /** Changes each time the app comes back to the foreground, so screens that show state owned by other apps (Health Connect permissions) reload. */
    resumeTick: kotlinx.coroutines.flow.StateFlow<Int> = kotlinx.coroutines.flow.MutableStateFlow(0)
) {
    AppTheme(dark ?: androidx.compose.foundation.isSystemInDarkTheme()) {
        var tab by rememberSaveable { mutableStateOf(initialTab) }
        var openActivity by rememberSaveable { mutableStateOf<String?>(null) }
        var manualEntry by rememberSaveable { mutableStateOf(false) }
        var insightsOpen by rememberSaveable { mutableStateOf(false) }
        var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
        val recording by RecordingStateCenter.snapshot.collectAsState()
        val today: TodayViewModel = viewModel(factory = factory { TodayViewModel(container) })
        val activities: ActivitiesViewModel = viewModel(factory = factory { ActivitiesViewModel(container) })
        val record: RecordViewModel = viewModel(factory = factory { RecordViewModel(container) })
        val training: TrainingViewModel = viewModel(factory = factory { TrainingViewModel(container) })
        val you: YouViewModel = viewModel(factory = factory { YouViewModel(container) })
        val youState by you.state.collectAsState()
        val owner = youState.sync.documentOwner
        val insights: InsightsViewModel = viewModel(factory = factory { InsightsViewModel(container) })
        val routes: RoutesViewModel = viewModel(factory = factory { RoutesViewModel(container) })
        val import: ImportViewModel = viewModel(factory = factory { ImportViewModel(container) })
        val manual: ManualEntryViewModel = viewModel(factory = factory { ManualEntryViewModel(container) })
        // Lists reload when the tab changes and when a recording finishes, so a new activity is visible without a restart.
        LaunchedEffect(tab, recording.state, openActivity, owner) { today.refresh(); activities.refresh(); record.refresh(); training.refresh(); you.refresh() }
        val discardRequested by discardRequests.collectAsState()
        val resumes by resumeTick.collectAsState()
        LaunchedEffect(discardRequested) { if (discardRequested) { tab = Tab.RECORD; openActivity = null; tool = null; manualEntry = false; insightsOpen = false; record.discardPrompt.value = true; onDiscardHandled() } }
        BackHandler(enabled = openActivity != null || manualEntry || insightsOpen || tool != null) { if (openActivity != null) openActivity = null else if (manualEntry) manualEntry = false else if (insightsOpen) insightsOpen = false else tool = null }

        Scaffold(bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = tab == t && openActivity == null, onClick = { tab = t; openActivity = null; manualEntry = false; insightsOpen = false; tool = null }, icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) }, modifier = Modifier.testTag("tab-${t.name.lowercase()}"))
                }
            }
        }) { padding ->
            val m = Modifier.padding(padding)
            androidx.compose.foundation.layout.Box(m) {
                val id = openActivity
                if (id != null) {
                    val detail: ActivityDetailViewModel = viewModel(key = "detail-$id", factory = factory { ActivityDetailViewModel(container, id) })
                    LaunchedEffect(id, resumes) { detail.load() }
                    val ui by detail.state.collectAsState()
                    LaunchedEffect(ui.deleted) { if (ui.deleted) openActivity = null }
                    ActivityDetailScreen(ui, onBack = { openActivity = null }, onCursor = detail::setCursor, onSave = { n, no -> detail.saveMetadata(n, no) }, onDelete = detail::delete,
                        onExport = { hide -> host.exportActivity(id, hide) { detail.setMessage(it ?: "Export failed") } }, onRpe = detail::setRpe,
                        onSaveRoute = detail::saveRoute, onShare = { format, hide -> host.shareActivity(id, format, hide) }, onHealthPermissions = host::requestHealthPermissions, onHealthExport = detail::exportToHealth)
                } else if (tool != null && tab == Tab.YOU) {
                    when (tool) {
                        Tool.SENSORS -> SensorsScreen(sensorsAccess, { tool = null })
                        Tool.ROUTES -> { LaunchedEffect(Unit) { routes.refresh() }; RoutesScreen(routes.state.collectAsState().value, routes::open, routes::close, routes::delete) { tool = null } }
                        Tool.IMPORT -> ImportScreen(import.state.collectAsState().value, host::pickImportFile, import::cancel, { import.clear(); tool = null; openActivity = it }) { tool = null }
                        null -> {}
                    }
                } else if (manualEntry) {
                    val ui by manual.state.collectAsState()
                    ManualEntryScreen(remember { manual.starting() }, ui, manual::save) { manual.clear(); manualEntry = false }
                } else if (insightsOpen && tab == Tab.TRAINING) {
                    LaunchedEffect(Unit) { insights.refresh() }
                    InsightsScreen(insights.state.collectAsState().value, { insightsOpen = false }) { openActivity = it }
                } else when (tab) {
                    Tab.TODAY -> TodayScreen(today.state.collectAsState().value.takeIf { it.documentOwner == owner } ?: TodayUi(), recording, { tab = Tab.RECORD }, { openActivity = it; }, { tab = Tab.TRAINING }, today::moveMissed, today::skipMissed)
                    Tab.ACTIVITIES -> ActivitiesScreen(activities.state.collectAsState().value, activities::setFilter, activities::setQuery, activities::setSort, { openActivity = it }, { manual.clear(); manualEntry = true })
                    Tab.RECORD -> RecordScreen(record, host, heartRate, ticking, sensors)
                    Tab.TRAINING -> androidx.compose.runtime.key(owner) { TrainingScreen(training.state.collectAsState().value.takeIf { it.documentOwner == owner } ?: TrainingUi(), LocalDate.now(), training::saveWorkout, training::deleteWorkout, { w, d -> training.schedule(w, d) },
                        { p, e -> training.unschedule(p, e) }, training::saveWeeklyGoalKm, { w -> record.selectWorkout(w.id); tab = Tab.RECORD }, { insightsOpen = true },
                        training::reschedule, training::skip, onOpenActivity = { openActivity = it },
                        onPlanRecovery = { plan, date, recovery -> training.setRecoveryWeek(date, recovery, plan) },
                        onPlanThresholds = { plan, rules -> training.setThresholds(rules, plan) },
                        onScheduleInPlan = { plan, workout, date -> training.schedule(workout, date, plan) }, onCreatePlan = training::createPlan) }
                    Tab.YOU -> YouScreen(youState, host, you::saveProfile, you::setOnlineTiles, SyncActions(you::signIn, you::syncNow, you::signOut, you::retryFailed, you::discardFailed, you::confirmMigration, you::declineMigration, you::showMigrationOffer, you::deleteSyncedData, you::deleteAccount, you::recoverLegacy), { tool = it }, you::deleteAllActivities, com.recoveredfitness.app.ui.screens.PrivacyActions(you::addPrivacyZone, you::removePrivacyZone, you::setTrimMeters))
                }
            }
        }
    }
}
