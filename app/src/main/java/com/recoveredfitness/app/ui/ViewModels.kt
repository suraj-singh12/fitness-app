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
        val insight = withContext(c.io) { c.insights.input(id)?.let { Insights.activityInsight(it) } }
        if (insight != null) mutable.update { it.copy(analysis = AnalysisUi(insight)) }
        val records = withContext(c.io) { runCatching { Insights.recordsFor(c.insights.board(), id) }.getOrNull() }
        if (insight != null && records != null) mutable.update { it.copy(analysis = AnalysisUi(insight, records)) }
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
            val saved = runCatching { c.activities.loadRecordingLaps(sessionId) }.getOrDefault(emptyList())
            var start = 0L
            lapRecorder.restore(saved.map { l -> com.recoveredfitness.core.recording.Lap(l.index, start, l.activeMillis, l.distanceMeters).also { start += l.activeMillis } })
            laps.value = lapRecorder.laps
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
                      val activities: List<ActivitySummary> = emptyList(), val recoveryWeeks: Set<LocalDate> = emptySet())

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
                activities = all, recoveryWeeks = plans.flatMap { it.recoveryWeekStarts }.toSet())
        }
        mutable.update { ui.copy(message = it.message) }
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

data class SyncUi(val enabled: Boolean, val serverUrl: String, val signedIn: Boolean, val lastReport: String?, val busy: Boolean = false, val message: String? = null)
data class YouUi(val profile: AthleteProfile = AthleteProfile(), val profileMessage: String? = null, val sync: SyncUi = SyncUi(false, "", false, null),
                 val hrZones: List<String> = emptyList(), val powerZones: List<String> = emptyList(), val paceZones: List<String> = emptyList(),
                 val dataMessage: String? = null, val onlineTiles: Boolean = false)

class YouViewModel(private val c: AppContainer, private val currentYear: Int = java.time.Year.now().value, private val allowCleartext: Boolean = com.recoveredfitness.app.BuildConfig.DEBUG,
                   private val syncServer: (String) -> HttpSyncTransport = { HttpSyncTransport(it, c.tokens) }) : ViewModel() {
    private val mutable = MutableStateFlow(YouUi())
    val state: StateFlow<YouUi> = mutable

    private fun signedIn() = runCatching { c.tokens.refreshToken != null }.getOrDefault(false)

    private fun syncUi(message: String? = null, busy: Boolean = false): SyncUi {
        val s: SyncSettings = c.syncSettings
        return SyncUi(s.enabled, s.baseUrl ?: "", signedIn(), s.lastReport, busy, message)
    }

    fun refresh() = viewModelScope.launch {
        val p = withContext(c.io) { c.profile.load() }
        mutable.update { it.copy(profile = p, hrZones = zonesHr(p), powerZones = zonesPower(p), paceZones = zonesPace(p), sync = syncUi(it.sync.message), onlineTiles = c.context.getSharedPreferences("privacy", 0).getBoolean("online_map_tiles", false)) }
    }

    fun saveProfile(p: AthleteProfile) = viewModelScope.launch {
        val problem = p.validate(currentYear)
        if (problem != null) { mutable.update { it.copy(profileMessage = problem) }; return@launch }
        withContext(c.io) { c.profile.save(p); runCatching { c.sync.onDocumentsChanged() } }
        mutable.update { it.copy(profile = p, profileMessage = "Profile saved", hrZones = zonesHr(p), powerZones = zonesPower(p), paceZones = zonesPace(p)) }
    }

    fun setOnlineTiles(enabled: Boolean) {
        c.context.getSharedPreferences("privacy", 0).edit().putBoolean("online_map_tiles", enabled).apply()
        mutable.update { it.copy(onlineTiles = enabled) }
    }

    /** Validates the address before anything is sent. See [ServerAddress] for the policy, which release builds and the manifest share. */
    fun validateServer(url: String): String? = ServerAddress.validate(url, allowCleartext)

    fun signIn(url: String, email: String, password: String, register: Boolean) = viewModelScope.launch {
        validateServer(url)?.let { m -> mutable.update { it.copy(sync = syncUi(m)) }; return@launch }
        if (email.isBlank() || password.isEmpty()) { mutable.update { it.copy(sync = syncUi("Enter an email address and password")) }; return@launch }
        mutable.update { it.copy(sync = syncUi(busy = true)) }
        val base = url.trim().trimEnd('/')
        val key = c.sync.accountKeyFor(base, email)
        val different = c.sync.isDifferentAccount(key)
        val switched = different && c.syncSettings.accountKey != null
        if (different) withContext(c.io) { endCurrentSession() }
        val problem = withContext(c.io) {
            val transport = syncServer(base)
            if (register) transport.register(email.trim(), password, "Android") else transport.login(email.trim(), password, "Android")
        }
        if (problem == null) withContext(c.io) { c.sync.enable(base, key) }
        mutable.update { it.copy(sync = syncUi(problem ?: if (switched) "Signed in to a different account or server. This device's activities will be uploaded to it." else "Signed in. Sync is on.")) }
    }

    /**
     * Ends the signed-in session on its own server (best effort), clears the local tokens and turns sync off. Returns false only when a session existed
     * and the server could not confirm that it ended it; the local tokens are cleared either way.
     */
    private fun endCurrentSession(): Boolean {
        val url = c.syncSettings.baseUrl
        val ended = if (!signedIn() || url == null) true else runCatching { syncServer(url).logout() }.getOrDefault(false)
        c.sync.disable()
        runCatching { c.tokens.accessToken = null; c.tokens.refreshToken = null }
        return ended
    }

    fun syncNow() = viewModelScope.launch {
        mutable.update { it.copy(sync = syncUi(busy = true)) }
        val report = withContext(c.io) { runCatching { c.sync.runOnce() } }
        mutable.update { it.copy(sync = syncUi(report.exceptionOrNull()?.let { e -> "Sync failed: ${e.message}" })) }
    }

    fun signOut() = viewModelScope.launch {
        val ended = withContext(c.io) { endCurrentSession() }
        val message = if (ended) "Signed out and the server session was ended. Sync is off; data on this device is unchanged."
        else "Signed out on this device, but the server could not be reached to end the session. It stays valid on the server until it expires (30 days by default). Sync is off; data on this device is unchanged."
        mutable.update { it.copy(sync = syncUi(message)) }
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
