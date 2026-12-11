package com.recoveredfitness.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import com.recoveredfitness.app.ui.screens.RpeDialog
import com.recoveredfitness.core.recording.RecordingState
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.app.ui.screens.TodayScreen
import com.recoveredfitness.app.ui.screens.TrainingScreen
import com.recoveredfitness.app.ui.screens.YouHost
import com.recoveredfitness.app.ui.screens.YouScreen
import com.recoveredfitness.app.ui.theme.AppTheme
import com.recoveredfitness.app.export.ExportFormat
import java.time.LocalDate
import kotlinx.coroutines.flow.collect

enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Filled.Home), ACTIVITIES("Activities", Icons.Filled.List), RECORD("Record", Icons.Filled.AddCircle),
    TRAINING("Training", Icons.Filled.DateRange), YOU("You", Icons.Filled.Person)
}

/** What the activity provides to the shell: recording commands, pickers, and a way to export one activity. */
interface ShellHost : RecordActions, YouHost {
    /** Writes GPX, TCX and FIT files off the main thread and reports the message to show (null on failure) on the main thread. [hideEnds] removes the first and last 200 m of the route. */
    fun recoverSession()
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
    resumeTick: kotlinx.coroutines.flow.StateFlow<Int> = kotlinx.coroutines.flow.MutableStateFlow(0),
    recordingRequests: kotlinx.coroutines.flow.StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false),
    onRecordingHandled: () -> Unit = {}
) {
    AppTheme(dark ?: androidx.compose.foundation.isSystemInDarkTheme()) {
        var tab by rememberSaveable { mutableStateOf(initialTab) }
        var previousTab by rememberSaveable { mutableStateOf(Tab.TODAY) }
        var reviewWorkout by rememberSaveable { mutableStateOf<String?>(null) }
        var savedActivity by rememberSaveable { mutableStateOf<String?>(null) }
        var openActivity by rememberSaveable { mutableStateOf<String?>(null) }
        var manualEntry by rememberSaveable { mutableStateOf(false) }
        var insightsOpen by rememberSaveable { mutableStateOf(false) }
        var insightsFromActivities by rememberSaveable { mutableStateOf(false) }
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
        val tabState = rememberSaveableStateHolder()
        val isRecording = recording.state == RecordingState.RECORDING || recording.state == RecordingState.PAUSED
        fun selectTab(target: Tab) {
            if (target == Tab.RECORD && tab != Tab.RECORD) previousTab = tab
            tab = target
            openActivity = null
            manualEntry = false
            insightsOpen = false
            tool = null
            reviewWorkout = null
        }
        fun closeInsights() {
            if (insightsFromActivities) selectTab(Tab.ACTIVITIES) else insightsOpen = false
            insightsFromActivities = false
        }
        fun startWorkout(workout: Workout) {
            if (!workout.sport.recordable) return
            record.selectWorkout(workout)
            selectTab(Tab.RECORD)
        }
        val pendingRpe by record.pendingRpe.collectAsState()
        LaunchedEffect(pendingRpe) {
            pendingRpe?.let { id ->
                selectTab(Tab.ACTIVITIES)
                savedActivity = id
                openActivity = id
            }
        }
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) {
            RecordingStateCenter.notices.collect { pending ->
                if (pending.isNotEmpty()) RecordingStateCenter.consumeNotices().lastOrNull()?.let { snackbar.showSnackbar(it) }
            }
        }
        val discardRequested by discardRequests.collectAsState()
        val resumes by resumeTick.collectAsState()
        var interruptedSession by remember { mutableStateOf<String?>(null) }
        val recordingNotices by RecordingStateCenter.notices.collectAsState()
        LaunchedEffect(recording.state, resumes, recordingNotices) {
            interruptedSession = if (isRecording) null else kotlinx.coroutines.withContext(container.io) {
                com.recoveredfitness.app.data.RecordingCheckpointStore(container.database).activeSessionId()
            }
        }
        val recordingRequested by recordingRequests.collectAsState()
        LaunchedEffect(recordingRequested) {
            if (recordingRequested) { selectTab(Tab.RECORD); onRecordingHandled() }
        }
        LaunchedEffect(discardRequested) { if (discardRequested) { selectTab(Tab.RECORD); record.discardPrompt.value = true; onDiscardHandled() } }
        val fullRecording = tab == Tab.RECORD && isRecording && tool == null && openActivity == null
        val secondary = openActivity != null || manualEntry || insightsOpen || tool != null || reviewWorkout != null
        BackHandler(enabled = secondary || fullRecording) {
            when {
                openActivity != null -> openActivity = null
                manualEntry -> manualEntry = false
                insightsOpen -> closeInsights()
                tool != null -> tool = null
                reviewWorkout != null -> reviewWorkout = null
                fullRecording -> selectTab(previousTab)
            }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!fullRecording && !secondary) Surface {
                    Column {
                        if (isRecording) Button(onClick = { selectTab(Tab.RECORD) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text("Return to recording")
                        }
                        if (!isRecording && interruptedSession != null && tab != Tab.RECORD && tab != Tab.TODAY)
                            Button(onClick = { selectTab(Tab.RECORD) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                                Text("Open interrupted recording")
                            }
                        FocusedTabs(tab, ::selectTab)
                    }
                }
            }
        ) { padding ->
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
                        onSaveRoute = detail::saveRoute, onShare = { format, hide -> host.shareActivity(id, format, hide) }, onHealthPermissions = host::requestHealthPermissions, onHealthExport = detail::exportToHealth, justSaved = id == savedActivity)
                } else if (tool != null) {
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
                    InsightsScreen(insights.state.collectAsState().value, ::closeInsights, backLabel = if (insightsFromActivities) "Back to activities" else "Back to training") { openActivity = it }
                } else if (reviewWorkout != null) {
                    val workout = record.workouts.collectAsState().value.firstOrNull { it.id == reviewWorkout }
                    com.recoveredfitness.app.ui.screens.WorkoutPreview(workout, { reviewWorkout = null }, ::startWorkout, onReturnToRecording = if (isRecording) ({ selectTab(Tab.RECORD) }) else null)
                } else tabState.SaveableStateProvider(tab.name) { when (tab) {
                    Tab.TODAY -> TodayScreen(today.state.collectAsState().value.takeIf { it.documentOwner == owner } ?: TodayUi(), recording, { selectTab(Tab.RECORD) }, { openActivity = it }, { selectTab(Tab.TRAINING) }, today::moveMissed, today::skipMissed, onImport = { tool = Tool.IMPORT }, onWorkout = ::startWorkout, onViewWorkout = { reviewWorkout = it.id }, interrupted = interruptedSession != null)
                    Tab.ACTIVITIES -> ActivitiesScreen(activities.state.collectAsState().value, activities::setFilter, activities::setQuery, activities::setSort, { openActivity = it }, { manual.clear(); manualEntry = true }, onImport = { tool = Tool.IMPORT }, onRecord = if (isRecording) null else ({ selectTab(Tab.RECORD) }), onInsights = { selectTab(Tab.TRAINING); insightsFromActivities = true; insightsOpen = true })
                    Tab.RECORD -> RecordScreen(record, host, heartRate, ticking, sensors, onMinimize = { selectTab(previousTab) }, onSensors = { tool = Tool.SENSORS }, locationRevision = resumes, onRecover = if (interruptedSession != null) host::recoverSession else null)
                    Tab.TRAINING -> androidx.compose.runtime.key(owner) { TrainingScreen(training.state.collectAsState().value.takeIf { it.documentOwner == owner } ?: TrainingUi(), LocalDate.now(), training::saveWorkout, training::deleteWorkout, { w, d -> training.schedule(w, d) },
                        { p, e -> training.unschedule(p, e) }, training::saveWeeklyGoalKm, ::startWorkout, { insightsFromActivities = false; insightsOpen = true },
                        training::reschedule, training::skip, onOpenActivity = { openActivity = it },
                        onPlanRecovery = { plan, date, recovery -> training.setRecoveryWeek(date, recovery, plan) },
                        onPlanThresholds = { plan, rules -> training.setThresholds(rules, plan) },
                        onScheduleInPlan = { plan, workout, date -> training.schedule(workout, date, plan) }, onCreatePlan = training::createPlan, onWorkoutPreview = { reviewWorkout = it.id }, canStartWorkout = !isRecording) }
                    Tab.YOU -> YouScreen(youState, host, you::saveProfile, you::setOnlineTiles, SyncActions(you::signIn, you::syncNow, you::signOut, you::retryFailed, you::discardFailed, you::confirmMigration, you::declineMigration, you::showMigrationOffer, you::deleteSyncedData, you::deleteAccount, you::recoverLegacy), { tool = it }, you::deleteAllActivities, com.recoveredfitness.app.ui.screens.PrivacyActions(you::addPrivacyZone, you::removePrivacyZone, you::setTrimMeters),
                        recording = { com.recoveredfitness.app.ui.screens.RecordingSettings(record) }, onHealthActivities = { selectTab(Tab.ACTIVITIES) })
                } }
            }
        }
        pendingRpe?.let { id -> RpeDialog(onPick = { record.submitRpe(id, it) }, onSkip = { record.submitRpe(id, null) }) }
    }
}

@Composable
private fun FocusedTabs(selected: Tab, onSelect: (Tab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
        val fontScale = LocalDensity.current.fontScale
        val stacked = fontScale >= 1.75f || maxWidth < 360.dp && fontScale > 1.15f
        val rows = if (stacked) listOf(Tab.entries.take(3), Tab.entries.drop(3)) else listOf(Tab.entries.toList())
        Column(Modifier.selectableGroup()) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    row.forEach { tab ->
                        val active = tab == selected
                        Column(
                            Modifier.weight(1f).heightIn(min = 56.dp)
                                .selectable(active, role = Role.Tab, onClick = { onSelect(tab) })
                                .testTag("tab-${tab.name.lowercase()}").padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            val emphasized = active || tab == Tab.RECORD
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = when {
                                    tab == Tab.RECORD -> MaterialTheme.colorScheme.primary
                                    active -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                contentColor = when {
                                    tab == Tab.RECORD -> MaterialTheme.colorScheme.onPrimary
                                    emphasized -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            ) { Icon(tab.icon, null, Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) }
                            Text(tab.label, style = MaterialTheme.typography.labelSmall, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
