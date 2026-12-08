package com.recoveredfitness.core.analytics

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.recording.CalculationPolicy
import com.recoveredfitness.core.recording.GeoMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.pow

/** A timestamped heart-rate or power reading from a sensor. */
data class TimedReading(val timestampMillis: Long, val value: Double)

/**
 * Everything the insights need to know about one stored activity. Samples are read through lambdas so that loading an activity's heart rate
 * or track happens only when a metric actually needs it (a rated session never needs its heart rate for load).
 */
class InsightInput(
    val id: String,
    val name: String?,
    val type: ActivityType,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val activeMillis: Long,
    val sessionRpe: Int?,
    val manual: Boolean,
    val pauses: List<PauseInterval>,
    val points: () -> List<GeoPoint>,
    val heartRates: () -> List<TimedReading>,
    val powers: () -> List<TimedReading>
) {
    val elapsedSec: Double get() = (endedAtMillis - startedAtMillis) / 1000.0
    val activeSec: Double get() = activeMillis / 1000.0
    /** Pause intervals relative to the start, in seconds, for excluding from stream metrics. */
    fun pauseRanges(): List<ClosedFloatingPointRange<Double>> = pauses.mapNotNull { p ->
        val end = p.endedAtMillis ?: return@mapNotNull null
        val s = (p.startedAtMillis - startedAtMillis) / 1000.0; val e = (end - startedAtMillis) / 1000.0
        if (e > s) s..e else null
    }
}

/** Which input a day's load came from, so the screen can say how the number was produced. */
enum class LoadSource { SESSION_RPE, EDWARDS_TRIMP }

data class ActivityLoad(val activityId: String, val date: LocalDate, val value: Double, val source: LoadSource)

data class TrainingLoadInsight(
    val acute: Metric<TrendSeries>,
    val chronic: Metric<TrendSeries>,
    val latestAcute: Double?,
    val latestChronic: Double?,
    /** Chronic minus acute ("form"). Positive means recent load is below the 6 week trend. A descriptive number, not a readiness score. */
    val balance: Double?,
    val monotonyStrain: Metric<LoadTrends.MonotonyStrain>,
    val loads: List<ActivityLoad>,
    /** Activities in the window with neither a rating nor usable heart rate: they are missing from the history, never counted as zero. */
    val activitiesWithoutLoad: List<InsightInput>,
    val firstTrackedDay: LocalDate?,
    val windowDays: Int
)

data class EffortResult(val targetMeters: Double, val durationSec: Double)

data class ActivityInsight(
    val efforts: List<EffortResult>,
    val effortsNote: String?,
    val drift: Metric<DriftResult>,
    val decoupling: Metric<DecouplingResult>,
    val efficiency: Metric<EfficiencyResult>,
    /** What the output side of efficiency and decoupling was measured in. */
    val outputUnit: String?
)

data class PersonalBest(val targetMeters: Double, val durationSec: Double, val activityId: String, val activityName: String?, val startedAtMillis: Long)

data class PersonalBestBoard(val bests: List<PersonalBest>, val activitiesScanned: Int, val activitiesSkipped: Int, val perActivity: Map<String, List<EffortResult>>)

data class CriticalSpeedInsight(val fit: Metric<TwoParameterFit>, val efforts: List<MaxEffort>)

/** Best mean power for one duration over all activities. */
data class PowerBest(val durationSec: Double, val watts: Double, val activityId: String, val activityName: String?, val startedAtMillis: Long)

data class PowerBestBoard(val bests: List<PowerBest>, val activitiesScanned: Int, val activitiesWithoutPower: Int)

data class CriticalPowerInsight(val fit: Metric<TwoParameterFit>, val efforts: List<MaxEffort>)

/** Per-activity time in zones. [unit] says what the zones are fractions of, so the screen can name the reference value used. */
data class ZoneBreakdown(val zones: TimeInZones, val boundsLabels: List<String>, val unit: String)

/** A race time estimated from the athlete's own best effort. [basis] says which effort it was extrapolated from. */
data class RacePrediction(val targetMeters: Double, val predictedSec: Double, val basisMeters: Double, val basisSec: Double, val extrapolationFactor: Double)

data class RacePredictions(val predictions: List<RacePrediction>, val note: String?)

/**
 * Orchestrates the documented metrics over stored activities. Every result is a [Metric]: when the data cannot support a number the
 * reason is returned for the screen to show. Nothing is estimated from absent inputs (docs/algorithms/training-analytics.md).
 */
object Insights {
    const val VERSION = "insights/2"
    const val STREAM_MAX_GAP_SEC = 5.0
    /** Distance efforts are searched for sports that move on foot. A ride's best distance times are not offered here. */
    val EFFORT_FAMILIES = setOf(ActivityType.RUN, ActivityType.WALK, ActivityType.HIKE)
    val CRITICAL_SPEED_DISTANCES = listOf(1000.0, 1609.344, 3000.0, 5000.0)

    private fun hrSegments(a: InsightInput): List<Seg> {
        val samples = a.heartRates().sortedBy { it.timestampMillis }.map { Sample((it.timestampMillis - a.startedAtMillis) / 1000.0, it.value) }
            .distinctBy { it.tSec }.filter { it.tSec >= 0 }
        if (samples.isEmpty()) return emptyList()
        return Streams.subtract(Streams.segments(samples, STREAM_MAX_GAP_SEC, a.elapsedSec), a.pauseRanges())
    }

    /** Load of one activity: the athlete's session RPE when given, otherwise Edwards TRIMP from heart rate, otherwise insufficient with the reasons. */
    fun activityLoad(a: InsightInput, hrMax: Double?): Metric<Pair<Double, LoadSource>> {
        TrainingLoad.sessionRpe(a.sessionRpe?.toDouble(), a.activeSec).let { if (it is Metric.Value) return Metric.Value(it.value to LoadSource.SESSION_RPE, it.quality) }
        if (hrMax == null) return Metric.Insufficient("no session RPE and no maximum heart rate set in your profile", listOf("rpe or hrMax"))
        val hr = hrSegments(a)
        if (hr.isEmpty()) return Metric.Insufficient("no session RPE and no heart rate recorded", listOf("rpe or heart rate"))
        return when (val t = TrainingLoad.edwardsTrimp(hr, a.activeSec, hrMax)) {
            is Metric.Value -> Metric.Value(t.value to LoadSource.EDWARDS_TRIMP, t.quality)
            is Metric.Insufficient -> Metric.Insufficient("no session RPE and " + t.reason, t.missing)
        }
    }

    /**
     * ATL (tau 7 d), CTL (tau 42 d), monotony and strain over the last [windowDays] days ending [today].
     *
     * A day is Load when it has an activity with a known load, Rest when it falls after the first tracked day and has no activity at all,
     * and unknown otherwise: days before tracking began, and days whose only activities have no usable load. The rest-day rule assumes
     * that an activity done without recording does not exist, which the screen states.
     */
    fun trainingLoad(activities: List<InsightInput>, today: LocalDate, zone: ZoneId, hrMax: Double?, windowDays: Int = 120): TrainingLoadInsight {
        val from = today.minusDays(windowDays - 1L)
        fun dayOf(a: InsightInput) = Instant.ofEpochMilli(a.startedAtMillis).atZone(zone).toLocalDate()
        val inWindow = activities.filter { dayOf(it) in from..today }
        val loads = ArrayList<ActivityLoad>(); val without = ArrayList<InsightInput>()
        inWindow.forEach { a ->
            when (val l = activityLoad(a, hrMax)) {
                is Metric.Value -> loads += ActivityLoad(a.id, dayOf(a), l.value.first, l.value.second)
                is Metric.Insufficient -> without += a
            }
        }
        val activityDays = inWindow.map(::dayOf).toSet()
        val firstActivity = activities.minOfOrNull(::dayOf)
        val firstTracked: LocalDate? = firstActivity?.let { if (it.isBefore(from)) from else it }
        val byDay = loads.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.value } }
        val history = HashMap<LocalDate, DayLoad>()
        if (firstTracked != null) {
            var d: LocalDate = firstTracked
            while (!d.isAfter(today)) {
                val known = byDay[d]
                // An activity whose load is unknown leaves its day unknown, because calling it a rest day would understate load.
                if (known != null) history[d] = DayLoad.Load(known) else if (d !in activityDays) history[d] = DayLoad.Rest
                d = d.plusDays(1)
            }
        }
        if (byDay.isEmpty()) {
            val why = if (inWindow.isEmpty()) "no activities in the last $windowDays days" else "none of the ${inWindow.size} activities has a session RPE or usable heart rate"
            val none = Metric.Insufficient(why, listOf("rpe or heart rate"))
            return TrainingLoadInsight(none, none, null, null, null, none, loads, without, firstTracked, windowDays)
        }
        val acute = LoadTrends.ewma(history, from, today, LoadTrends.ACUTE_TAU_DAYS)
        val chronic = LoadTrends.ewma(history, from, today, LoadTrends.CHRONIC_TAU_DAYS)
        val a = (acute as? Metric.Value)?.value?.points?.lastOrNull()?.value
        val c = (chronic as? Metric.Value)?.value?.points?.lastOrNull()?.value
        return TrainingLoadInsight(acute, chronic, a, c, if (a != null && c != null) c - a else null, LoadTrends.monotonyStrain(history, today), loads, without, firstTracked, windowDays)
    }

    /** Cumulative gated distance of a stored activity. Pauses become breaks, so a jump across a pause is not counted. */
    fun distanceSeries(a: InsightInput, points: List<GeoPoint>): List<DistancePoint> {
        val breaks = HashSet<Int>()
        a.pauses.forEach { p ->
            val end = p.endedAtMillis ?: return@forEach
            val i = points.indexOfFirst { it.timestampMillis >= end }
            if (i > 0 && points[i - 1].timestampMillis <= p.startedAtMillis + 1000) breaks += i
        }
        return DistanceSeries.fromPoints(points, CalculationPolicy.forActivity(a.type), breaks)
    }

    private fun speedSamples(a: InsightInput, points: List<GeoPoint>): List<Sample> {
        val policy = CalculationPolicy.forActivity(a.type)
        val out = ArrayList<Sample>()
        var prev: GeoPoint? = null
        for (p in points) {
            val acc = p.horizontalAccuracyMeters
            if (acc != null && acc > policy.maximumAcceptedAccuracyMeters) continue
            val t = (p.timestampMillis - a.startedAtMillis) / 1000.0
            if (prev != null && t > (prev.timestampMillis - a.startedAtMillis) / 1000.0) {
                val dt = (p.timestampMillis - prev.timestampMillis) / 1000.0
                val v = GeoMath.distanceMeters(prev, p) / dt
                out += Sample((prev.timestampMillis - a.startedAtMillis) / 1000.0, if (v <= policy.maximumPlausibleSpeedMetersPerSecond) v else null)
            }
            prev = p
        }
        return out.filter { it.tSec >= 0 }.distinctBy { it.tSec }
    }

    private fun speedSegments(a: InsightInput, points: List<GeoPoint>): List<Seg> {
        val s = speedSamples(a, points)
        return if (s.isEmpty()) emptyList() else Streams.subtract(Streams.segments(s, 10.0, a.elapsedSec), a.pauseRanges())
    }

    private fun powerSegments(a: InsightInput): List<Seg> {
        val s = a.powers().sortedBy { it.timestampMillis }.map { Sample((it.timestampMillis - a.startedAtMillis) / 1000.0, it.value) }.distinctBy { it.tSec }.filter { it.tSec >= 0 }
        return if (s.isEmpty()) emptyList() else Streams.subtract(Streams.segments(s, STREAM_MAX_GAP_SEC, a.elapsedSec), a.pauseRanges())
    }

    /** Best distance efforts, cardiac drift, efficiency and decoupling for one activity. Output for efficiency is power when it was recorded, else GPS speed. */
    fun activityInsight(a: InsightInput): ActivityInsight {
        val noTrack = Metric.Insufficient("this activity has no location track", listOf("track"))
        if (a.manual || a.type.indoor && a.points().isEmpty()) {
            val hrOnly = hrSegments(a)
            val window = SteadyWindow(0.0, a.elapsedSec, excluded = a.pauseRanges())
            val drift = if (hrOnly.isEmpty()) Metric.Insufficient("no heart rate recorded", listOf("heart rate samples")) else Physiology.heartRateDrift(hrOnly, window)
            // An indoor ride with power and heart rate has no track but still has a usable output, so efficiency and decoupling come from power.
            val power = if (a.manual) emptyList() else powerSegments(a)
            if (hrOnly.isNotEmpty() && power.isNotEmpty() && Streams.covered(power) >= 0.5 * a.elapsedSec)
                return ActivityInsight(emptyList(), "No track, so no distance efforts.", drift, Physiology.aerobicDecoupling(hrOnly, power, window), Physiology.aerobicEfficiency(hrOnly, power, window), "W per bpm")
            return ActivityInsight(emptyList(), "No track, so no distance efforts.", drift, noTrack, noTrack, null)
        }
        val points = a.points()
        val series = if (a.type.family in EFFORT_FAMILIES) distanceSeries(a, points) else emptyList()
        val efforts = if (a.type.family !in EFFORT_FAMILIES) emptyList() else BestEfforts.STANDARD_DISTANCES_METERS.mapNotNull { d ->
            (BestEfforts.fastestForDistance(series, d) as? Metric.Value)?.value?.let { EffortResult(d, it.durationSec) }
        }
        val effortsNote = when {
            a.type.family !in EFFORT_FAMILIES -> "Best distance efforts are calculated for running, walking and hiking."
            efforts.isEmpty() -> "Shorter than the shortest standard distance (400 m), or the track has gaps."
            else -> null
        }
        val hr = hrSegments(a)
        val window = SteadyWindow(0.0, a.elapsedSec, excluded = a.pauseRanges())
        if (hr.isEmpty()) {
            val none = Metric.Insufficient("no heart rate recorded", listOf("heart rate samples"))
            return ActivityInsight(efforts, effortsNote, none, none, none, null)
        }
        val power = powerSegments(a)
        val (output, unit) = if (power.isNotEmpty() && Streams.covered(power) >= 0.5 * a.elapsedSec) power to "W per bpm" else speedSegments(a, points) to "m/s per bpm"
        if (output.isEmpty()) {
            val none = Metric.Insufficient("no speed or power available", listOf("speed or power"))
            return ActivityInsight(efforts, effortsNote, Physiology.heartRateDrift(hr, window), none, none, null)
        }
        return ActivityInsight(efforts, effortsNote, Physiology.heartRateDrift(hr, window), Physiology.aerobicDecoupling(hr, output, window), Physiology.aerobicEfficiency(hr, output, window), unit)
    }

    /**
     * Fastest time per standard distance across every activity. Activities without a usable track are counted in `activitiesSkipped`.
     * Computing it reads each activity's track once, so callers run it off the main thread and cache it.
     */
    fun personalBests(activities: List<InsightInput>): PersonalBestBoard {
        val per = HashMap<String, List<EffortResult>>(); var skipped = 0
        val best = HashMap<Double, PersonalBest>()
        activities.filter { it.type.family in EFFORT_FAMILIES }.forEach { a ->
            if (a.manual) { skipped++; return@forEach }
            val pts = a.points()
            if (pts.size < 2) { skipped++; return@forEach }
            val series = distanceSeries(a, pts)
            val efforts = BestEfforts.STANDARD_DISTANCES_METERS.mapNotNull { d -> (BestEfforts.fastestForDistance(series, d) as? Metric.Value)?.value?.let { EffortResult(d, it.durationSec) } }
            per[a.id] = efforts
            efforts.forEach { e ->
                val cur = best[e.targetMeters]
                if (cur == null || e.durationSec < cur.durationSec) best[e.targetMeters] = PersonalBest(e.targetMeters, e.durationSec, a.id, a.name, a.startedAtMillis)
            }
        }
        return PersonalBestBoard(best.values.sortedBy { it.targetMeters }, per.size, skipped, per)
    }

    /** Distances at which [activityId] holds the best time over all other activities (first efforts are flagged, not called improvements). */
    fun recordsFor(board: PersonalBestBoard, activityId: String): List<PersonalRecord> {
        val mine = board.perActivity[activityId] ?: return emptyList()
        val others = board.perActivity.filterKeys { it != activityId }.values.flatten().groupBy { it.targetMeters }.mapValues { (_, v) -> v.minOf { it.durationSec } }
        return PersonalRecords.detect(mine.associate { "%.1f".format(it.targetMeters) to it.durationSec }, others.mapKeys { "%.1f".format(it.key) }, higherIsBetter = false)
    }

    /**
     * Critical speed from the best efforts whose duration is inside the model's validity range (2 to 20 minutes). The board already holds
     * each distance's best time, so the efforts are the athlete's maximal efforts in that range. Insufficient unless there are at least three
     * of differing duration.
     */
    fun criticalSpeed(board: PersonalBestBoard): CriticalSpeedInsight {
        val efforts = board.bests.filter { it.targetMeters in CRITICAL_SPEED_DISTANCES && it.durationSec in 120.0..1200.0 }.map { MaxEffort(it.durationSec, it.targetMeters) }
        if (efforts.size < 3) return CriticalSpeedInsight(Metric.Insufficient("needs best efforts at three distances between 2 and 20 minutes long (1 km, 1 mile, 3 km, 5 km), found ${efforts.size}", listOf("maximal efforts")), efforts)
        return CriticalSpeedInsight(CriticalModels.criticalSpeed(efforts), efforts)
    }

    // ---------------------------------------------------------------- zones, power, race estimates

    private val HR_ZONE_NAMES = listOf("Below 50%", "50 to 60%", "60 to 70%", "70 to 80%", "80 to 90%", "90% and above")
    private val POWER_ZONE_NAMES = listOf("Active recovery (under 55%)", "Endurance (55 to 75%)", "Tempo (75 to 90%)", "Threshold (90 to 105%)", "VO2max (105 to 120%)", "Anaerobic (120 to 150%)", "Neuromuscular (over 150%)")

    /** Time in heart rate zones (percent of maximum heart rate) for one activity. Needs a maximum heart rate and heart rate over 80% of active time. */
    fun heartRateZones(a: InsightInput, hrMax: Double?): Metric<ZoneBreakdown> {
        if (hrMax == null) return Metric.Insufficient("no maximum heart rate set in your profile", listOf("hrMax"))
        val hr = hrSegments(a)
        if (hr.isEmpty()) return Metric.Insufficient("no heart rate recorded", listOf("heart rate samples"))
        val cov = Streams.covered(hr) / a.activeSec.coerceAtLeast(1.0)
        if (cov < 0.8) return Metric.Insufficient("heart rate covers ${"%.0f".format(cov * 100)}% of the active time, below 80%", listOf("heart rate samples"))
        val tz = Zones.timeInZones(hr, ZoneModel.heartRateFromMax(hrMax))
        return Metric.Value(ZoneBreakdown(tz, HR_ZONE_NAMES, "of maximum heart rate ${"%.0f".format(hrMax)} bpm"), Quality(cov.coerceAtMost(1.0), confidenceFromCoverage(cov), Zones.VERSION, listOf("zone limits are percentages of the maximum heart rate you entered")))
    }

    /** Time in Coggan power levels (percent of FTP). Needs an FTP and power over 80% of active time. */
    fun powerZones(a: InsightInput, ftp: Double?): Metric<ZoneBreakdown> {
        if (ftp == null) return Metric.Insufficient("no FTP set in your profile", listOf("ftp"))
        val p = powerSegments(a)
        if (p.isEmpty()) return Metric.Insufficient("no power recorded", listOf("power samples"))
        val cov = Streams.covered(p) / a.activeSec.coerceAtLeast(1.0)
        if (cov < 0.8) return Metric.Insufficient("power covers ${"%.0f".format(cov * 100)}% of the active time, below 80%", listOf("power samples"))
        val tz = Zones.timeInZones(p, ZoneModel.powerFromFtp(ftp))
        return Metric.Value(ZoneBreakdown(tz, POWER_ZONE_NAMES, "of FTP ${"%.0f".format(ftp)} W"), Quality(cov.coerceAtMost(1.0), confidenceFromCoverage(cov), Zones.VERSION, listOf("zone limits are percentages of the FTP you entered")))
    }

    /** Normalized power, average power and variability index for one activity (pauses excluded). */
    fun normalizedPower(a: InsightInput): Metric<NormalizedPowerResult> = PowerMetrics.normalizedPower(powerSegments(a))

    val POWER_BEST_DURATIONS = listOf(5.0, 60.0, 180.0, 300.0, 600.0, 1200.0)
    val CRITICAL_POWER_DURATIONS = listOf(180.0, 300.0, 600.0, 1200.0)

    /** Best mean power for 5 s to 20 min over all activities with power. Reads each activity's power once, so call off the main thread. */
    fun powerBests(activities: List<InsightInput>): PowerBestBoard {
        val best = HashMap<Double, PowerBest>(); var scanned = 0; var without = 0
        activities.forEach { a ->
            if (a.manual) return@forEach
            val segs = powerSegments(a)
            if (segs.isEmpty()) { without++; return@forEach }
            scanned++
            POWER_BEST_DURATIONS.forEach { d ->
                val m = (BestEfforts.bestMean(segs, d) as? Metric.Value)?.value ?: return@forEach
                val cur = best[d]
                if (cur == null || m.mean > cur.watts) best[d] = PowerBest(d, m.mean, a.id, a.name, a.startedAtMillis)
            }
        }
        return PowerBestBoard(best.values.sortedBy { it.durationSec }, scanned, without)
    }

    /** Critical power from the best mean powers at 3, 5, 10 and 20 minutes (work = watts x seconds). Insufficient with fewer than three of them. */
    fun criticalPower(board: PowerBestBoard): CriticalPowerInsight {
        val efforts = board.bests.filter { it.durationSec in CRITICAL_POWER_DURATIONS }.map { MaxEffort(it.durationSec, it.watts * it.durationSec) }
        if (efforts.size < 3) return CriticalPowerInsight(Metric.Insufficient("needs best mean power at three of 3, 5, 10 and 20 minutes, found ${efforts.size}", listOf("power efforts")), efforts)
        return CriticalPowerInsight(CriticalModels.criticalPower(efforts), efforts)
    }

    val RACE_DISTANCES = listOf(5000.0, 10000.0, 21097.5, 42195.0)
    const val RIEGEL_EXPONENT = 1.06
    const val MAX_EXTRAPOLATION = 10.0

    /**
     * Riegel (1981) estimate T2 = T1 x (D2 / D1)^1.06 from the longest personal best of at least 1 km. Only distances longer than the basis and at
     * most [MAX_EXTRAPOLATION] times it are estimated. The numbers describe the athlete's recorded best, not a trained or rested race, and long
     * distances from short efforts are usually optimistic.
     */
    fun racePredictions(board: PersonalBestBoard): RacePredictions {
        val basis = board.bests.filter { it.targetMeters >= 1000.0 }.maxByOrNull { it.targetMeters }
            ?: return RacePredictions(emptyList(), "needs a recorded best effort of at least 1 km")
        val out = RACE_DISTANCES.filter { it > basis.targetMeters && it / basis.targetMeters <= MAX_EXTRAPOLATION }.map { d ->
            RacePrediction(d, basis.durationSec * (d / basis.targetMeters).pow(RIEGEL_EXPONENT), basis.targetMeters, basis.durationSec, d / basis.targetMeters)
        }
        val note = if (out.isEmpty()) "no standard race distance is between ${"%.1f".format(basis.targetMeters / 1000)} km and ${"%.0f".format(basis.targetMeters * MAX_EXTRAPOLATION / 1000)} km beyond your longest best effort" else null
        return RacePredictions(out, note)
    }
}
