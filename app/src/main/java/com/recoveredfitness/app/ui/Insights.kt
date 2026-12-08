package com.recoveredfitness.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recoveredfitness.core.analytics.ActivityInsight
import com.recoveredfitness.core.analytics.CriticalSpeedInsight
import com.recoveredfitness.core.analytics.InsightInput
import com.recoveredfitness.core.analytics.Insights
import com.recoveredfitness.core.analytics.LoadSource
import com.recoveredfitness.core.analytics.Sex
import com.recoveredfitness.core.analytics.CriticalPowerInsight
import com.recoveredfitness.core.analytics.Metric
import com.recoveredfitness.core.analytics.NormalizedPowerResult
import com.recoveredfitness.core.analytics.PersonalBestBoard
import com.recoveredfitness.core.analytics.PowerBestBoard
import com.recoveredfitness.core.analytics.RacePredictions
import com.recoveredfitness.core.analytics.ZoneBreakdown
import com.recoveredfitness.core.analytics.PersonalRecord
import com.recoveredfitness.core.analytics.TimedReading
import com.recoveredfitness.core.analytics.TrainingLoadInsight
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads stored activities into the pure analytics module. Tracks and sensor samples are read only when a metric needs them. The personal
 * best board reads every track once, so it is cached until the set of activities changes.
 */
class InsightsRepository(private val c: AppContainer) {
    private var cachedKey: Int? = null
    private var cachedBoard: PersonalBestBoard? = null

    fun inputs(): List<InsightInput> = c.activities.listActivities().map { s ->
        val heartRates by lazy { c.sensors.heartRatesForSession(s.id).map { TimedReading(it.timestampMillis, it.beatsPerMinute.toDouble()) } }
        InsightInput(s.id, s.name, s.type, s.startedAtMillis, s.endedAtMillis, s.metrics.activeMillis, s.sessionRpe, s.manual,
            c.activities.loadTiming(s.id).pauses,
            { c.activities.loadActivity(s.id)?.points.orEmpty() },
            { heartRates },
            { c.sensors.samplesFor(s.id).filter { it.sensorType == "power" }.map { TimedReading(it.timestampMillis, it.value) } })
    }

    fun input(id: String): InsightInput? = inputs().firstOrNull { it.id == id }

    fun hrMax(): Double? = c.profile.load().maxHeartRate?.toDouble()

    fun ftp(): Double? = c.profile.load().ftpWatts?.toDouble()

    /** The board for the current activities. Blocking: call off the main thread. */
    fun board(all: List<InsightInput> = inputs()): PersonalBestBoard {
        val key = all.map { it.id }.sorted().hashCode()
        cachedBoard?.takeIf { cachedKey == key }?.let { return it }
        return Insights.personalBests(all).also { cachedKey = key; cachedBoard = it }
    }
}

data class InsightsUi(
    val loaded: Boolean = false, val loads: Map<LoadSource, TrainingLoadInsight> = emptyMap(), val board: PersonalBestBoard? = null, val critical: CriticalSpeedInsight? = null,
    val powerBoard: PowerBestBoard? = null, val criticalPower: CriticalPowerInsight? = null, val races: RacePredictions? = null,
    val totals: com.recoveredfitness.core.recording.HistoryStatistics? = null,
    val weekly: List<com.recoveredfitness.core.recording.PeriodProgress> = emptyList(),
    val monthly: List<com.recoveredfitness.core.recording.PeriodProgress> = emptyList(),
    val recordsBySport: List<Triple<com.recoveredfitness.core.domain.ActivityType, Int, Double>> = emptyList()
)

class InsightsViewModel(private val c: AppContainer, private val today: () -> LocalDate = LocalDate::now, private val zone: ZoneId = ZoneId.systemDefault()) : ViewModel() {
    private val mutable = MutableStateFlow(InsightsUi())
    val state: StateFlow<InsightsUi> = mutable

    fun refresh() = viewModelScope.launch {
        val ui = withContext(c.io) {
            val all = c.insights.inputs()
            val profile = c.profile.load()
            val sex = Sex.entries.firstOrNull { it.name == profile.sex }
            val date = today()
            val loads = LoadSource.entries.associateWith { source ->
                Insights.trainingLoad(all, date, zone, profile.maxHeartRate?.toDouble(), source = source,
                    hrRest = profile.restingHeartRate?.toDouble(), sex = sex)
            }
            val board = c.insights.board(all)
            val summaries = c.activities.listActivities()
            val powerBoard = Insights.powerBests(all)
            InsightsUi(true, loads, board, Insights.criticalSpeed(board),
                powerBoard, Insights.criticalPower(powerBoard), Insights.racePredictions(board),
                com.recoveredfitness.core.recording.TrainingAnalytics.history(summaries),
                com.recoveredfitness.core.recording.TrainingAnalytics.weekly(summaries, zone).takeLast(4),
                com.recoveredfitness.core.recording.TrainingAnalytics.monthly(summaries, zone).takeLast(3),
                com.recoveredfitness.core.domain.ActivityType.entries.mapNotNull { t -> summaries.filter { it.type == t }.takeIf { it.isNotEmpty() }?.let { Triple(t, it.size, it.maxOf { a -> a.metrics.distanceMeters }) } })
        }
        mutable.update { ui }
    }
}

/** What the detail screen shows for one activity beyond its summary. */
data class AnalysisUi(
    val insight: ActivityInsight, val records: List<PersonalRecord>? = null,
    val hrZones: Metric<ZoneBreakdown>? = null, val powerZones: Metric<ZoneBreakdown>? = null, val normalizedPower: Metric<NormalizedPowerResult>? = null,
    val gradeAdjustedPace: Metric<Double>? = null
)
