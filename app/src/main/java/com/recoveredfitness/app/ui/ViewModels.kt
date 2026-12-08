package com.recoveredfitness.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.app.sync.ServerAddress
import com.recoveredfitness.app.sync.SyncSettings
import com.recoveredfitness.core.analytics.Insights
import com.recoveredfitness.core.analytics.ZoneModel
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.AdherenceStatus
import com.recoveredfitness.core.domain.AdherenceSummary
import com.recoveredfitness.core.domain.GuidanceState
import com.recoveredfitness.core.domain.PlanAdherence
import com.recoveredfitness.core.domain.PlanEdits
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutGuidance
import com.recoveredfitness.core.recording.toActivityLap
import com.recoveredfitness.core.sync.HttpSyncTransport
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

inline fun <reified T : ViewModel> factory(crossinline create: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST") override fun <V : ViewModel> create(modelClass: Class<V>): V = create() as V
}

// ---------------------------------------------------------------- Today

data class TodayUi(
    val loaded: Boolean = false, val weekActivities: Int = 0, val weekMeters: Double = 0.0, val weekMovingMillis: Long = 0,
    val goalMeters: Double? = null, val todayWorkouts: List<Workout> = emptyList(), val todayDone: Boolean = false,
    val latest: ActivitySummary? = null, val adherence: AdherenceSummary? = null,
    /** Sessions from the last 7 days that were planned and not done, with the plan that holds them, so the athlete can move or skip them. */
    val missed: List<MissedSession> = emptyList()
)

data class MissedSession(val planId: String, val entryId: String, val date: LocalDate, val workoutName: String)

class TodayViewModel(private val c: AppContainer, private val today: () -> LocalDate = LocalDate::now, private val zone: ZoneId = ZoneId.systemDefault(),
                     private val nowMillis: () -> Long = System::currentTimeMillis) : ViewModel() {
    private val mutable = MutableStateFlow(TodayUi())
    val state: StateFlow<TodayUi> = mutable

    fun moveMissed(planId: String, entryId: String, date: LocalDate) = edit(planId) { PlanEdits.reschedule(it, entryId, date) }
    fun skipMissed(planId: String, entryId: String) = edit(planId) { PlanEdits.setSkipped(it, entryId, true) }
    private fun edit(planId: String, change: (TrainingPlan) -> TrainingPlan) = viewModelScope.launch {
        withContext(c.io) { c.training.plans().firstOrNull { it.id == planId }?.let { c.training.savePlan(change(it)) }; runCatching { c.sync.onDocumentsChanged() } }
        refresh()
    }

    fun refresh() = viewModelScope.launch {
        mutable.value = withContext(c.io) {
            val all = c.activities.listActivities()
            val weekStart = nowMillis() - 7L * 24 * 3_600_000
            val week = all.filter { it.startedAtMillis >= weekStart }
            val workouts = c.training.workouts().associateBy { it.id }
            val adherence = PlanAdherence.evaluate(c.training.plans().flatMap { it.entries }, workouts, all, today(), zone)
            val todays = adherence.entries.filter { it.entry.date == today() }
            val plans = c.training.plans()
            val missed = adherence.entries.filter { it.status == AdherenceStatus.MISSED && !it.entry.date.isBefore(today().minusDays(7)) }.mapNotNull { e ->
                plans.firstOrNull { p -> p.entries.any { it.id == e.entry.id } }?.let { MissedSession(it.id, e.entry.id, e.entry.date, e.workout?.name ?: "Workout no longer exists") }
            }.sortedByDescending { it.date }
            TodayUi(true, week.size, week.sumOf { it.metrics.distanceMeters }, week.sumOf { it.metrics.movingMillis }, c.goals.weeklyDistanceGoal()?.targetValue,
                todays.mapNotNull { it.workout }, todays.isNotEmpty() && todays.all { it.status == AdherenceStatus.COMPLETED }, all.firstOrNull(), adherence.takeIf { it.entries.isNotEmpty() }, missed)
        }
    }
}

// ---------------------------------------------------------------- Activities

enum class SortOrder { NEWEST, OLDEST, LONGEST }
data class ActivitiesUi(val loaded: Boolean = false, val all: List<ActivitySummary> = emptyList(), val filter: ActivityType? = null, val query: String = "", val sort: SortOrder = SortOrder.NEWEST) {
    val visible: List<ActivitySummary> get() = all.asSequence().filter { filter == null || it.type == filter }
        .filter { query.isBlank() || (it.name ?: it.type.name).contains(query.trim(), ignoreCase = true) || (it.notes ?: "").contains(query.trim(), ignoreCase = true) }
        .toList().let { when (sort) { SortOrder.NEWEST -> it.sortedByDescending { a -> a.startedAtMillis }; SortOrder.OLDEST -> it.sortedBy { a -> a.startedAtMillis }; SortOrder.LONGEST -> it.sortedByDescending { a -> a.metrics.distanceMeters } } }
}

class ActivitiesViewModel(private val c: AppContainer) : ViewModel() {
    private val mutable = MutableStateFlow(ActivitiesUi())
    val state: StateFlow<ActivitiesUi> = mutable
    fun refresh() = viewModelScope.launch { val list = withContext(c.io) { c.activities.listActivities() }; mutable.update { it.copy(loaded = true, all = list) } }
    fun setFilter(type: ActivityType?) = mutable.update { it.copy(filter = type) }
    fun setQuery(q: String) = mutable.update { it.copy(query = q) }
    fun setSort(s: SortOrder) = mutable.update { it.copy(sort = s) }
}

data class DetailUi(val loaded: Boolean = false, val activity: RecordedActivity? = null, val charts: ActivityCharts? = null, val cursor: Int? = null, val message: String? = null, val deleted: Boolean = false,
                    val analysis: AnalysisUi? = null, val health: HealthUi? = null)

/** Health Connect state for one activity: whether the provider is there, whether the permissions are granted, and whether this activity was already sent. */
data class HealthUi(val availability: String, val granted: Boolean, val exported: Boolean)

class ActivityDetailViewModel(private val c: AppContainer, private val id: String) : ViewModel() {
    private val mutable = MutableStateFlow(DetailUi())
    val state: StateFlow<DetailUi> = mutable

    fun load() = viewModelScope.launch {
        val (activity, charts) = withContext(c.io) {
            val a = c.activities.loadActivity(id)
            a to a?.let { ChartSeriesBuilder.build(it.points, c.sensors.heartRatesForSession(id).map { s -> s.timestampMillis to s.beatsPerMinute }) }
        }
        mutable.update { it.copy(loaded = true, activity = activity, charts = charts) }
        if (activity == null) return@launch
        val health = withContext(c.io) { HealthUi(c.health.availability(), c.health.permissionsGranted(), c.integrations.alreadyExported(id, "health_connect")) }
        mutable.update { it.copy(health = health) }
        // Analysis reads the track and sensors again and the record check reads every other track, so the summary is shown first.
        val input = withContext(c.io) { c.insights.input(id) }
        val insight = withContext(c.io) { input?.let { Insights.activityInsight(it) } }
        val base = withContext(c.io) {
            if (input == null || insight == null) null
            else AnalysisUi(insight, null, Insights.heartRateZones(input, c.insights.hrMax()), Insights.powerZones(input, c.insights.ftp()),
                Insights.normalizedPower(input), input.takeIf { !it.manual && !it.type.indoor && it.type.family == ActivityType.RUN }
                    ?.let(com.recoveredfitness.core.analytics.GradeAdjustedPace::estimate))
        }
        if (base != null) mutable.update { it.copy(analysis = base) }
        val records = withContext(c.io) { runCatching { Insights.recordsFor(c.insights.board(), id) }.getOrNull() }
        if (base != null && records != null) mutable.update { it.copy(analysis = base.copy(records = records)) }
    }

    fun setCursor(index: Int?) = mutable.update { it.copy(cursor = index) }

    fun saveMetadata(name: String, notes: String) = viewModelScope.launch {
        withContext(c.io) {
            c.activities.editActivityMetadata(id, name.ifBlank { null }, notes.ifBlank { null })
            runCatching { c.sync.onMetadataEdited(id) }
        }
        mutable.update { it.copy(message = "Details saved. Recorded data is unchanged.") }
        load()
    }

    fun delete() = viewModelScope.launch {
        withContext(c.io) { c.activities.deleteActivity(id); runCatching { c.sync.onDeleted(listOf(id)) } }
        mutable.update { it.copy(deleted = true, activity = null) }
    }

    /** Saves the activity's track as a reusable route: geometry only, no times. */
    fun saveRoute() = viewModelScope.launch {
        val a = mutable.value.activity ?: return@launch
        if (a.points.size < 2) { mutable.update { it.copy(message = "This activity has no track to save as a route") }; return@launch }
        val name = (a.summary.name ?: Fmt.sportLabel(a.summary.type.name) + " " + Fmt.dateTime(a.summary.startedAtMillis)) + " route"
        withContext(c.io) { c.routes.saveRoute(com.recoveredfitness.core.domain.SavedRoute(name = name, createdAtMillis = System.currentTimeMillis(), points = a.points)) }
        mutable.update { it.copy(message = "Route saved: $name") }
    }

    /** Sends the activity to Health Connect once. A repeat is refused, and the activity id is the record id at the provider. */
    fun exportToHealth() = viewModelScope.launch {
        val a = mutable.value.activity ?: return@launch
        val outcome = c.healthExports.exportOnce(id) { c.health.export(a, withContext(c.io) { c.sensors.heartRatesForSession(id) }) }
        val message = when (outcome) {
            com.recoveredfitness.app.health.HealthExportOutcome.Exported -> "Exported to Health Connect"
            com.recoveredfitness.app.health.HealthExportOutcome.AlreadyExported -> "Already exported. Nothing was sent again."
            com.recoveredfitness.app.health.HealthExportOutcome.InProgress -> "An export of this activity is already running"
            is com.recoveredfitness.app.health.HealthExportOutcome.Failed -> outcome.message
        }
        mutable.update { it.copy(message = message) }
        load()
    }

    fun setRpe(rpe: Int?) = viewModelScope.launch {
        val ok = withContext(c.io) { c.activities.setSessionRpe(id, rpe) }
        mutable.update { it.copy(message = if (ok) (if (rpe == null) "Effort cleared" else "Effort saved") else "Effort could not be saved") }
        load()
    }

    fun setMessage(m: String) = mutable.update { it.copy(message = m) }
    fun clearMessage() = mutable.update { it.copy(message = null) }
}

// ---------------------------------------------------------------- Record

class RecordViewModel(private val c: AppContainer) : ViewModel() {
    val selectedType = MutableStateFlow(ActivityType.RUN)
    val selectedWorkoutId = MutableStateFlow<String?>(null)
    /** True while the confirmation to discard is showing. The notification sets it, so a discard always needs the user to confirm in the app. */
    val discardPrompt = MutableStateFlow(false)
    val workouts = MutableStateFlow<List<Workout>>(emptyList())
    private var guidance: WorkoutGuidance? = null
    private var guidanceSession: String? = null
    private var cueEngine = com.recoveredfitness.core.domain.WorkoutCueEngine(describe = { com.recoveredfitness.app.ui.screens.stepText(it) })
    private val lapRecorder = com.recoveredfitness.core.recording.LapRecorder()
    private var lapSession: String? = null
    val prefs = com.recoveredfitness.app.recording.RecordingPrefs(c.context)
    val laps = MutableStateFlow<List<com.recoveredfitness.core.recording.Lap>>(emptyList())
    val autoPause = MutableStateFlow(prefs.autoPause)
    val keepScreenOn = MutableStateFlow(prefs.keepScreenOn)
    val cues = MutableStateFlow(prefs.cues)

    fun setAutoPause(v: Boolean) { prefs.autoPause = v; autoPause.value = v }
    fun setKeepScreenOn(v: Boolean) { prefs.keepScreenOn = v; keepScreenOn.value = v }
    fun setCues(v: Boolean) { prefs.cues = v; cues.value = v }

    /** Marks a lap on active time and distance. Returns false for a double tap or when nothing is recording. */
    fun markLap(sessionId: String?, activeMillis: Long, meters: Double): Boolean {
        if (sessionId == null) return false
        if (lapSession != sessionId) { lapRecorder.reset(); lapSession = sessionId }
        val lap = lapRecorder.mark(activeMillis, meters) ?: return false
        laps.value = lapRecorder.laps
        // Durable at once, so laps survive a process restart and are saved with the activity when the recording is finalized.
        viewModelScope.launch(c.io) { runCatching { c.activities.saveRecordingLap(sessionId, lap.toActivityLap()) } }
        return lap.index > 0
    }

    fun clearLapsIfNewSession(sessionId: String?) {
        if (sessionId == null) { if (lapSession != null) { lapRecorder.reset(); lapSession = null; laps.value = emptyList() } }
        else if (lapSession != sessionId) {
            lapSession = sessionId
            // A recording that survived a restart already has laps on disk; continue after them.
            // The read runs off the main thread; laps marked meanwhile are kept and appended after the restored ones.
            viewModelScope.launch {
                val saved = withContext(c.io) { runCatching { c.activities.loadRecordingLaps(sessionId) }.getOrDefault(emptyList()) }
                if (lapSession != sessionId || saved.isEmpty() || lapRecorder.laps.isNotEmpty()) return@launch
                var start = 0L
                lapRecorder.restore(saved.map { l -> com.recoveredfitness.core.recording.Lap(l.index, start, l.activeMillis, l.distanceMeters).also { start += l.activeMillis } })
                laps.value = lapRecorder.laps
            }
        }
    }

    /** The activity that was just saved and still needs its effort rating, or null. */
    val pendingRpe: StateFlow<String?> = com.recoveredfitness.app.recording.RecordingStateCenter.justSaved

    /** Stores the session RPE (null skips it) and clears the prompt either way. */
    fun submitRpe(activityId: String, rpe: Int?) {
        if (rpe != null) viewModelScope.launch(c.io) { runCatching { c.activities.setSessionRpe(activityId, rpe) } }
        com.recoveredfitness.app.recording.RecordingStateCenter.acknowledgeSaved(activityId)
    }

    /** Checks live values against the current step and returns a cue once per change when cues are enabled. */
    fun cueFor(guide: GuidanceState?, status: com.recoveredfitness.core.domain.TargetStatus, activeSeconds: Double): com.recoveredfitness.core.domain.Cue? {
        if (guide == null) return null
        val cue = cueEngine.onUpdate(guide, status, activeSeconds)
        return if (cues.value) cue else null
    }

    fun refresh() = viewModelScope.launch { workouts.value = withContext(c.io) { c.training.workouts() } }

    fun selectType(type: ActivityType) {
        selectedType.value = type
        // A workout belongs to one sport, so changing sport clears a selection that no longer fits.
        if (workouts.value.firstOrNull { it.id == selectedWorkoutId.value }?.sport != type) selectedWorkoutId.value = null
    }

    fun selectWorkout(id: String?) {
        selectedWorkoutId.value = id
        workouts.value.firstOrNull { it.id == id }?.let { selectedType.value = it.sport }
    }

    /** Called about once a second while recording. Restarts when a different session begins. Returns null when no workout is being followed. */
    fun guidance(sessionId: String?, workoutId: String?, activeSeconds: Double, meters: Double): GuidanceState? {
        val workout = workouts.value.firstOrNull { it.id == workoutId } ?: return null
        if (sessionId == null) { guidance = null; guidanceSession = null; return null }
        if (guidance == null || guidanceSession != sessionId) { guidance = WorkoutGuidance(workout.expandedSteps()); guidanceSession = sessionId; cueEngine = com.recoveredfitness.core.domain.WorkoutCueEngine(describe = { com.recoveredfitness.app.ui.screens.stepText(it) }) }
        return guidance!!.update(activeSeconds, meters)
    }
}

// ---------------------------------------------------------------- Training

data class TrainingUi(val loaded: Boolean = false, val workouts: List<Workout> = emptyList(), val plans: List<TrainingPlan> = emptyList(), val adherence: AdherenceSummary? = null,
                      val goalMeters: Double? = null, val weekMeters: Double = 0.0, val message: String? = null,
                      val activities: List<ActivitySummary> = emptyList(), val recoveryWeeks: Set<LocalDate> = emptySet(),
                      val thresholds: com.recoveredfitness.core.domain.RecoveryThresholds = com.recoveredfitness.core.domain.RecoveryWeeks.DEFAULTS)

class TrainingViewModel(private val c: AppContainer, private val today: () -> LocalDate = LocalDate::now, private val zone: ZoneId = ZoneId.systemDefault(),
                        private val nowMillis: () -> Long = System::currentTimeMillis) : ViewModel() {
    private val mutable = MutableStateFlow(TrainingUi())
    val state: StateFlow<TrainingUi> = mutable

    fun refresh() = viewModelScope.launch {
        val ui = withContext(c.io) {
            val workouts = c.training.workouts(); val plans = c.training.plans(); val all = c.activities.listActivities()
            val weekStart = nowMillis() - 7L * 24 * 3_600_000
            TrainingUi(true, workouts, plans, PlanAdherence.evaluate(plans.flatMap { it.entries }, workouts.associateBy { it.id }, all, today(), zone),
                c.goals.weeklyDistanceGoal()?.targetValue, all.filter { it.startedAtMillis >= weekStart }.sumOf { it.metrics.distanceMeters },
                activities = all, recoveryWeeks = plans.flatMap { it.recoveryWeekStarts }.toSet(), thresholds = loadThresholds())
        }
        mutable.update { ui.copy(message = it.message) }
    }

    private val prefs get() = c.context.getSharedPreferences("training_prefs", 0)
    private fun loadThresholds(): com.recoveredfitness.core.domain.RecoveryThresholds {
        val d = com.recoveredfitness.core.domain.RecoveryWeeks.DEFAULTS
        return runCatching { com.recoveredfitness.core.domain.RecoveryThresholds(prefs.getInt("rec_build_weeks", d.buildWeeks), prefs.getInt("rec_target_pct", Math.round(d.targetFraction * 100).toInt()) / 100.0,
            prefs.getInt("rec_warning_pct", Math.round(d.warningFraction * 100).toInt()) / 100.0, prefs.getInt("rec_min_minutes", d.minBuildMinutes)) }.getOrDefault(d)
    }

    /** Stores the athlete's own recovery week rules on this device. Values outside the allowed ranges are refused with a message. */
    fun setThresholds(t: com.recoveredfitness.core.domain.RecoveryThresholds) {
        prefs.edit().putInt("rec_build_weeks", t.buildWeeks).putInt("rec_target_pct", Math.round(t.targetFraction * 100).toInt()).putInt("rec_warning_pct", Math.round(t.warningFraction * 100).toInt()).putInt("rec_min_minutes", t.minBuildMinutes).apply()
        say(if (t.isDefault) "Recovery rules reset to the unreviewed defaults" else "Recovery rules saved"); refresh()
    }

    fun saveWorkout(w: Workout) = viewModelScope.launch { withContext(c.io) { c.training.saveWorkout(w); runCatching { c.sync.onDocumentsChanged() } }; say("Workout saved"); refresh() }
    fun deleteWorkout(id: String) = viewModelScope.launch { withContext(c.io) { c.training.deleteWorkout(id); runCatching { c.sync.onDocumentsChanged() } }; say("Workout deleted"); refresh() }

    /** Adds the workout to the plan named [planName], creating the plan on first use. */
    fun schedule(workoutId: String, date: LocalDate, planName: String = "My plan") = viewModelScope.launch {
        withContext(c.io) {
            val plan = c.training.plans().firstOrNull { it.name == planName } ?: TrainingPlan(UUID.randomUUID().toString(), planName, emptyList(), date)
            c.training.savePlan(plan.copy(entries = plan.entries + PlanEntry(UUID.randomUUID().toString(), date, workoutId)))
            runCatching { c.sync.onDocumentsChanged() }
        }
        say("Scheduled for $date"); refresh()
    }

    fun unschedule(planId: String, entryId: String) = viewModelScope.launch {
        withContext(c.io) { c.training.plans().firstOrNull { it.id == planId }?.let { p -> c.training.savePlan(p.copy(entries = p.entries.filter { it.id != entryId })) }; runCatching { c.sync.onDocumentsChanged() } }
        refresh()
    }

    /** Moves a session to another day. A skipped session that is moved becomes planned again. */
    fun reschedule(planId: String, entryId: String, date: LocalDate) = editPlan(planId, "Moved to $date") { PlanEdits.reschedule(it, entryId, date) }

    fun skip(planId: String, entryId: String, skipped: Boolean) = editPlan(planId, if (skipped) "Session skipped" else "Session restored") { PlanEdits.setSkipped(it, entryId, skipped) }

    /** Marks or unmarks the week of [anyDay] as a recovery week. It is stored on the plan named "My plan", which is created when needed, and removed from every plan when unmarked. */
    fun setRecoveryWeek(anyDay: LocalDate, recovery: Boolean, planName: String = "My plan") = viewModelScope.launch {
        withContext(c.io) {
            val plans = c.training.plans()
            if (recovery) {
                val plan = plans.firstOrNull { it.name == planName } ?: TrainingPlan(UUID.randomUUID().toString(), planName, emptyList(), anyDay)
                c.training.savePlan(PlanEdits.setRecoveryWeek(plan, anyDay, true))
            } else plans.filter { PlanEdits.mondayOf(anyDay) in it.recoveryWeekStarts }.forEach { c.training.savePlan(PlanEdits.setRecoveryWeek(it, anyDay, false)) }
            runCatching { c.sync.onDocumentsChanged() }
        }
        say(if (recovery) "Marked as a recovery week" else "Recovery week removed"); refresh()
    }

    private fun editPlan(planId: String, message: String, edit: (TrainingPlan) -> TrainingPlan) = viewModelScope.launch {
        withContext(c.io) { c.training.plans().firstOrNull { it.id == planId }?.let { c.training.savePlan(edit(it)) }; runCatching { c.sync.onDocumentsChanged() } }
        say(message); refresh()
    }

    fun saveWeeklyGoalKm(km: Double?) = viewModelScope.launch {
        if (km == null || km <= 0.0) { say("Enter a positive number of kilometres") } else { withContext(c.io) { c.goals.saveWeeklyDistanceGoal(km * 1000.0); runCatching { c.sync.onDocumentsChanged() } }; say("Weekly goal saved"); refresh() }
    }

    private fun say(m: String) = mutable.update { it.copy(message = m) }
    fun clearMessage() = mutable.update { it.copy(message = null) }
}

// ---------------------------------------------------------------- You

/** [offer] is the consent dialog: what is local-only on this device and could be uploaded to the signed in account. Nothing is uploaded until the user confirms it. */
data class SyncUi(val enabled: Boolean, val serverUrl: String, val signedIn: Boolean, val lastReport: String?, val busy: Boolean = false, val message: String? = null,
                  val pending: Int = 0, val failed: Int = 0, val failures: List<String> = emptyList(), val localOnly: Int = 0, val offer: com.recoveredfitness.app.sync.MigrationPreview? = null)
data class YouUi(val profile: AthleteProfile = AthleteProfile(), val profileMessage: String? = null, val sync: SyncUi = SyncUi(false, "", false, null),
                 val hrZones: List<String> = emptyList(), val powerZones: List<String> = emptyList(), val paceZones: List<String> = emptyList(),
                 val dataMessage: String? = null, val onlineTiles: Boolean = false,
                 val privacyZones: List<com.recoveredfitness.core.export.PrivacyZone> = emptyList(), val trimMeters: Int = 200, val privacyMessage: String? = null)

class YouViewModel(private val c: AppContainer, private val currentYear: Int = java.time.Year.now().value, private val allowCleartext: Boolean = com.recoveredfitness.app.BuildConfig.DEBUG,
                   private val syncServer: (String, com.recoveredfitness.core.sync.TokenStore) -> HttpSyncTransport = { url, tokens -> HttpSyncTransport(url, tokens) }) : ViewModel() {
    private val mutable = MutableStateFlow(YouUi())
    val state: StateFlow<YouUi> = mutable

    private fun signedIn() = c.syncSettings.enabled && runCatching { c.tokens.refreshToken != null }.getOrDefault(false)

    private var offer: com.recoveredfitness.app.sync.MigrationPreview? = null
    private var offerAccount: String? = null

    /** Reads the outbox, membership and token state on the IO dispatcher and publishes the result; the main thread never touches the database for it. */
    private suspend fun publishSync(message: String? = null, busy: Boolean = false) {
        val ui = withContext(c.io) { syncUi(message, busy) }
        mutable.update { it.copy(sync = ui) }
    }

    private fun syncUi(message: String? = null, busy: Boolean = false): SyncUi {
        val s: SyncSettings = c.syncSettings
        val counts = runCatching { c.sync.outbox.counts() }.getOrNull()
        val failures = if (counts != null && counts.failed > 0) runCatching { c.sync.outbox.failures().map { "${it.first}: ${it.second}" } }.getOrDefault(emptyList()) else emptyList()
        val localOnly = if (s.enabled) runCatching { c.sync.membership.localOnlyCount() }.getOrDefault(0) else 0
        return SyncUi(s.enabled, s.baseUrl ?: "", signedIn(), s.lastReport, busy, message, counts?.pending ?: 0, counts?.failed ?: 0, failures, localOnly,
            offer.takeIf { s.enabled && offerAccount != null && offerAccount == s.accountKey })
    }

    fun refresh() = viewModelScope.launch {
        val message = mutable.value.sync.message
        val (p, syncState, tiles) = withContext(c.io) {
            Triple(c.profile.load(), syncUi(message), c.context.getSharedPreferences("privacy", 0).getBoolean("online_map_tiles", false))
        }
        val privacy = com.recoveredfitness.app.export.PrivacySettings(c.context)
        mutable.update { it.copy(profile = p, hrZones = zonesHr(p), powerZones = zonesPower(p), paceZones = zonesPace(p), sync = syncState, onlineTiles = tiles,
            privacyZones = privacy.zones(), trimMeters = privacy.trimMeters) }
    }

    fun saveProfile(p: AthleteProfile) = viewModelScope.launch {
        val problem = p.validate(currentYear)
        if (problem != null) { mutable.update { it.copy(profileMessage = problem) }; return@launch }
        withContext(c.io) { c.profile.save(p); runCatching { c.sync.onDocumentsChanged() } }
        mutable.update { it.copy(profile = p, profileMessage = "Profile saved", hrZones = zonesHr(p), powerZones = zonesPower(p), paceZones = zonesPace(p)) }
    }

    fun addPrivacyZone(label: String, lat: String, lon: String, radius: String) {
        val privacy = com.recoveredfitness.app.export.PrivacySettings(c.context)
        val problem = privacy.addZone(label, lat.trim().toDoubleOrNull(), lon.trim().toDoubleOrNull(), radius.trim().toDoubleOrNull())
        mutable.update { it.copy(privacyZones = privacy.zones(), privacyMessage = problem ?: "Zone added") }
    }

    fun removePrivacyZone(index: Int) {
        val privacy = com.recoveredfitness.app.export.PrivacySettings(c.context)
        privacy.removeZone(index)
        mutable.update { it.copy(privacyZones = privacy.zones(), privacyMessage = "Zone removed") }
    }

    fun setTrimMeters(meters: Int) {
        val privacy = com.recoveredfitness.app.export.PrivacySettings(c.context)
        privacy.trimMeters = meters
        mutable.update { it.copy(trimMeters = privacy.trimMeters) }
    }

    fun setOnlineTiles(enabled: Boolean) {
        c.context.getSharedPreferences("privacy", 0).edit().putBoolean("online_map_tiles", enabled).apply()
        mutable.update { it.copy(onlineTiles = enabled) }
    }

    /** Validates the address before anything is sent. See [ServerAddress] for the policy, which release builds and the manifest share. */
    fun validateServer(url: String): String? = ServerAddress.validate(url, allowCleartext)

    /**
     * Signs in, or switches to another account or server. The new credentials are tried first against an in-memory candidate session. Only when that succeeds
     * is the stored session replaced; a typo, a refused password, an unreachable server or a cancelled or interrupted attempt leaves the current session, its
     * queue and all data as they were. Nothing local is uploaded here: if the device holds local-only activities, [SyncUi.offer] asks the user first.
     */
    fun signIn(url: String, email: String, password: String, register: Boolean) = viewModelScope.launch {
        validateServer(url)?.let { m -> publishSync(m); return@launch }
        if (email.isBlank() || password.isEmpty()) { publishSync("Enter an email address and password"); return@launch }
        publishSync(busy = true)
        val base = url.trim().trimEnd('/')
        val key = c.sync.accountKeyFor(base, email)
        val (switched, hadSession) = withContext(c.io) { (c.syncSettings.accountKey != null && c.sync.isDifferentAccount(key)) to signedIn() }
        val candidate = com.recoveredfitness.core.sync.InMemoryTokenStore()
        val problem = withContext(c.io) {
            runCatching {
                val transport = syncServer(base, candidate)
                if (register) transport.register(email.trim(), password, "Android") else transport.login(email.trim(), password, "Android")
            }.getOrElse { "unexpected error (${it.javaClass.simpleName})" }
        }
        if (problem != null) {
            val keep = if (hadSession) " You are still signed in as before." else ""
            publishSync("Sign in failed: $problem.$keep")
            return@launch
        }
        val commit = withContext(c.io) { runCatching { commitSession(base, key, candidate) } }
        if (commit.isFailure) { publishSync("Could not save the session. Sign in again to resume sync."); return@launch }
        val preview = withContext(c.io) { c.sync.previewLocalMigration() }
        offerAccount = key
        offer = preview.takeIf { !it.isEmpty }
        val note = if (offer != null) " This device holds ${preview.activities} activities that are not in any account. Nothing has been uploaded; choose whether to upload them." else ""
        publishSync((if (switched) "Signed in to a different account or server. The previous account's data on this device was not uploaded." else "Signed in. Sync is on.") + note)
    }

    /** Replaces the stored session by the authenticated candidate, switches the bookkeeping scope, then ends the old server session on a best effort basis. */
    private fun commitSession(base: String, key: String, candidate: com.recoveredfitness.core.sync.InMemoryTokenStore) {
        val (oldUrl, old) = c.sync.replaceSession(base, key, candidate)
        if (old.refreshToken != null && oldUrl != null) runCatching { syncServer(oldUrl, old).logout() }
    }

    /** The user accepted the consent dialog: queues the local-only activities, and optionally workouts, plans, the goal and the profile, for the signed in account. */
    fun confirmMigration(includeDocuments: Boolean) = viewModelScope.launch {
        val account = offerAccount.takeIf { offer != null } ?: return@launch
        publishSync(busy = true)
        val queued = withContext(c.io) { runCatching { c.sync.migrateLocalData(null, includeDocuments, account) } }
        offer = null
        publishSync(queued.fold({ "Queued $it activities for upload to this account." }, { e -> "Could not queue: ${e.message}" }))
    }

    /** Shows the consent dialog again (for example after choosing Not now). */
    fun showMigrationOffer() = viewModelScope.launch {
        val (account, preview) = withContext(c.io) {
            c.sync.withSession { c.syncSettings.accountKey to c.sync.previewLocalMigration() }
        }
        offerAccount = account
        offer = preview.takeIf { !it.isEmpty }
        publishSync()
    }

    fun declineMigration() = viewModelScope.launch { offer = null; publishSync("Nothing was uploaded. Local activities stay on this device only.") }

    /**
     * Ends the signed-in session on its own server (best effort) and clears the local tokens. Returns false only when a session existed and the server could not
     * confirm that it ended it; the local tokens are cleared either way.
     */
    private fun endCurrentSession(): Boolean {
        val url = c.syncSettings.baseUrl
        val ended = if (!signedIn() || url == null) true else runCatching { syncServer(url, c.tokens).logout() }.getOrDefault(false)
        c.sync.disable()
        runCatching { c.tokens.accessToken = null; c.tokens.refreshToken = null }
        return ended
    }

    fun syncNow() = viewModelScope.launch {
        publishSync(busy = true)
        val report = withContext(c.io) { runCatching { c.sync.runOnce() } }
        publishSync(report.exceptionOrNull()?.let { e -> "Sync failed: ${e.message}" })
    }

    /** Failed changes get a fresh retry budget and a run starts now. */
    fun retryFailed() = viewModelScope.launch {
        val n = withContext(c.io) { c.sync.retryFailed() }
        publishSync("Retrying $n failed changes")
        syncNow()
    }

    fun discardFailed() = viewModelScope.launch { withContext(c.io) { c.sync.discardFailed() }; publishSync("Discarded failed changes. The activities stay on this device.") }

    /**
     * Signs out. By default every activity stays on the device and visible. Activities of this account keep their membership, so they are not offered to another account; the account's queue stays for a later return.
     * With [removeAccountData] the activities that the server has acknowledged are removed from this device; anything still queued or failed is kept as local.
     */
    fun signOut(removeAccountData: Boolean = false) = viewModelScope.launch {
        val (ended, removed) = withContext(c.io) { c.sync.withSession { endCurrentSession() to c.sync.signedOut(removeAccountData) } }
        offer = null
        val data = if (removeAccountData) "$removed activities that the server holds were removed from this device; anything not yet uploaded was kept." else "Activities on this device are unchanged. Those that belong to this account stay tied to it and are not offered to another account."
        val message = if (ended) "Signed out and the server session was ended. Sync is off. $data"
        else "Signed out on this device, but the server could not be reached to end the session. It stays valid on the server until it expires (30 days by default). Sync is off. $data"
        publishSync(message)
    }

    /** Deletes the account and everything it holds on the server. Needs the password. Local data is kept unless [removeAccountData]. A refusal changes nothing. */
    fun deleteAccount(password: String, removeAccountData: Boolean) = viewModelScope.launch {
        publishSync(busy = true)
        val (problem, removed) = withContext(c.io) {
            c.sync.withSession {
                val url = c.syncSettings.baseUrl
                val error = if (url == null || !signedIn()) "Sign in first." else syncServer(url, c.tokens).deleteAccount(password)
                if (error != null) error to 0 else {
                    c.sync.disable()
                    runCatching { c.tokens.accessToken = null; c.tokens.refreshToken = null }
                    null to c.sync.accountDeleted(removeAccountData)
                }
            }
        }
        if (problem != null) { publishSync("Account was not deleted: $problem"); return@launch }
        offer = null
        publishSync("The account and its data were deleted on the server. " + if (removeAccountData) "$removed activities were also removed from this device." else "Activities on this device are unchanged and are no longer connected to any account.")
    }

    /** Deletes what the account has synchronized (activities, workouts, plans, goal, profile) but keeps the account. The copies on this device stay as local-only. */
    fun deleteSyncedData(password: String) = viewModelScope.launch {
        publishSync(busy = true)
        val problem = withContext(c.io) {
            c.sync.withSession {
                val url = c.syncSettings.baseUrl
                val error = if (url == null || !signedIn()) "Sign in first." else syncServer(url, c.tokens).deleteSyncedData(password)
                if (error == null) c.sync.syncedDataDeleted()
                error
            }
        }
        if (problem != null) { publishSync("Synchronized data was not deleted: $problem"); return@launch }
        publishSync("Synchronized data was deleted on the server. Activities on this device are unchanged and are now local-only.")
    }

    /** The caller has asked the user to confirm. Deletes every saved activity on this device and queues the deletions for sync. */
    fun deleteAllActivities() = viewModelScope.launch {
        val count = withContext(c.io) {
            val ids = c.activities.listActivities().map { it.id }
            c.activities.deleteActivities(ids); runCatching { c.sync.onDeleted(ids) }; ids.size
        }
        mutable.update { it.copy(dataMessage = "Deleted $count activities from this device") }
    }

    fun exportTo(write: (java.io.OutputStream) -> Unit, open: () -> java.io.OutputStream?) = viewModelScope.launch {
        val message = withContext(c.io) { runCatching { open()?.use(write); "Export written" }.getOrElse { "Export failed: ${it.message}" } }
        mutable.update { it.copy(dataMessage = message) }
    }

    fun backupTo(passphrase: CharArray, open: () -> java.io.OutputStream?) = viewModelScope.launch {
        if (passphrase.size < 8) { mutable.update { it.copy(dataMessage = "Use a passphrase of at least 8 characters") }; return@launch }
        val message = withContext(c.io) { runCatching { open()?.use { c.exporter.writeBackup(it, passphrase) }; "Encrypted backup written. Keep the passphrase: it cannot be recovered." }.getOrElse { "Backup failed: ${it.message}" } }
        mutable.update { it.copy(dataMessage = message) }
    }

    fun restoreFrom(passphrase: CharArray, open: () -> java.io.InputStream?) = viewModelScope.launch {
        val message = withContext(c.io) {
            runCatching {
                val r = open()?.use { c.exporter.restoreBackup(it, passphrase) } ?: return@runCatching "No file was selected"
                "Restored ${r.activitiesRestored} activities and ${r.routesRestored} routes; ${r.activitiesAlreadyPresent + r.routesAlreadyPresent} were already here and were left unchanged."
            }.getOrElse { "Restore failed: ${it.message}" }
        }
        mutable.update { it.copy(dataMessage = message) }
    }

    private fun zonesHr(p: AthleteProfile) = p.maxHeartRate?.let { describe(ZoneModel.heartRateFromMax(it.toDouble()), "bpm", 1.0) } ?: emptyList()
    private fun zonesPower(p: AthleteProfile) = p.ftpWatts?.let { describe(ZoneModel.powerFromFtp(it.toDouble()), "W", 1.0) } ?: emptyList()
    private fun zonesPace(p: AthleteProfile) = p.thresholdPaceSecondsPerKm?.let { pace ->
        val model = ZoneModel.speedFromThreshold(1000.0 / pace)
        // Speed bounds are shown as paces, so the faster zone has the smaller pace.
        val bounds = model.upperBounds.map { 1000.0 / it }
        (0..bounds.size).map { z ->
            val slow = if (z == 0) "slower than ${Fmt.pace(bounds[0])}" else if (z == bounds.size) "faster than ${Fmt.pace(bounds.last())}" else "${Fmt.pace(bounds[z - 1])} to ${Fmt.pace(bounds[z])}"
            "Zone ${z + 1}: $slow /km"
        }
    } ?: emptyList()

    private fun describe(model: ZoneModel, unit: String, scale: Double): List<String> = (0 until model.zoneCount).map { z ->
        val lo = if (z == 0) null else model.upperBounds[z - 1] * scale; val hi = model.upperBounds.getOrNull(z)?.times(scale)
        "Zone ${z + 1}: " + when { lo == null -> "under ${hi!!.toInt()} $unit"; hi == null -> "${lo.toInt()} $unit and above"; else -> "${lo.toInt()} to ${hi.toInt()} $unit" }
    }
}
