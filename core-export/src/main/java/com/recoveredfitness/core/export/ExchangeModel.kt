package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.GeoMath
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Thrown when an import stream exceeds its byte limit. The stream is abandoned without being fully read. */
class ImportTooLargeException(val limitBytes: Long) : IOException("file is larger than the ${limitBytes / (1024 * 1024)} MiB import limit")

/** Thrown when an import stream is cancelled by the caller. */
class ImportCancelledException : IOException("import cancelled")

/**
 * Wraps an input stream with a hard byte limit and a cancellation check on every read. Parsers read from it incrementally,
 * so memory use stays bounded by the parser state and not by the file size.
 */
class BoundedInputStream(input: InputStream, private val limitBytes: Long, private val isCancelled: () -> Boolean = { false }) : FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    private fun account(n: Int): Int {
        if (isCancelled()) throw ImportCancelledException()
        if (n > 0) { bytesRead += n; if (bytesRead > limitBytes) throw ImportTooLargeException(limitBytes) }
        return n
    }
    override fun read(): Int { val b = super.read(); if (b >= 0) account(1) else account(0); return b }
    override fun read(b: ByteArray, off: Int, len: Int): Int = account(super.read(b, off, len))
}

/** One time-aligned sample of an exchanged activity. Every measurement is optional: a missing sensor is null, never zero. */
data class ExchangeSample(
    val timestampMillis: Long,
    val latitudeDegrees: Double? = null,
    val longitudeDegrees: Double? = null,
    val altitudeMeters: Double? = null,
    val heartRateBpm: Int? = null,
    val cadenceRpm: Int? = null,
    val powerWatts: Int? = null,
    val distanceMeters: Double? = null,
    val startsSegment: Boolean = false
) {
    init {
        require(timestampMillis >= 0) { "timestamp must be epoch milliseconds" }
        require((latitudeDegrees == null) == (longitudeDegrees == null)) { "latitude and longitude must be given together" }
        require(latitudeDegrees == null || latitudeDegrees in -90.0..90.0) { "latitude outside valid range" }
        require(longitudeDegrees == null || longitudeDegrees in -180.0..180.0) { "longitude outside valid range" }
        require(altitudeMeters?.isFinite() != false && distanceMeters?.isFinite() != false) { "values must be finite" }
    }
    val hasPosition: Boolean get() = latitudeDegrees != null
}

data class ExchangeLap(val startedAtMillis: Long, val elapsedMillis: Long, val distanceMeters: Double?, val calories: Int? = null, val timerMillis: Long = elapsedMillis)

data class ExchangeActivity(
    val type: ActivityType,
    val startedAtMillis: Long,
    val samples: List<ExchangeSample>,
    val laps: List<ExchangeLap> = emptyList(),
    val name: String? = null
) {
    val endedAtMillis: Long get() = maxOf(samples.maxOfOrNull { it.timestampMillis } ?: startedAtMillis, laps.maxOfOrNull { it.startedAtMillis + it.elapsedMillis } ?: startedAtMillis)

    /** Heart-rate samples that fall in [lap]: start inclusive, end exclusive (the last lap includes its end). */
    fun lapSamples(lap: ExchangeLap): List<ExchangeSample> {
        val end = lap.startedAtMillis + lap.elapsedMillis
        val isLast = laps.lastOrNull() == lap
        return samples.filter { it.timestampMillis >= lap.startedAtMillis && (it.timestampMillis < end || (isLast && it.timestampMillis <= end)) }
    }

    fun geoPoints(): List<GeoPoint> = samples.filter { it.hasPosition }.map { GeoPoint(it.timestampMillis, it.latitudeDegrees!!, it.longitudeDegrees!!, it.altitudeMeters) }
}

data class ExchangeDecode(val activity: ExchangeActivity, val warnings: List<String>)

/** A stored sensor sample as the app keeps it (`sensor_samples`): type is `heart_rate`, `cadence` or `power`. */
data class ExportedSensorSample(val timestampMillis: Long, val sensorType: String, val value: Double, val unit: String, val metadata: String? = null)

object SensorTypes { const val HEART_RATE = "heart_rate"; const val CADENCE = "cadence"; const val POWER = "power" }

object ExchangeMapper {
    /** A sensor reading is attached to a GPS point only if it is not older than this. */
    const val MAX_SENSOR_AGE_MILLIS = 10_000L

    /**
     * Builds an exchange activity from the app's stored activity. Each GPS point gets the latest heart-rate, cadence and power reading
     * at or before its time and within [MAX_SENSOR_AGE_MILLIS]. Laps marked by the athlete are used when there are any, otherwise splits become laps; the whole activity is one lap when there are no splits.
     */
    fun fromRecorded(activity: RecordedActivity, sensors: List<ExportedSensorSample> = emptyList()): ExchangeActivity {
        fun series(type: String) = sensors.filter { it.sensorType == type }.sortedBy { it.timestampMillis }
        val hr = series(SensorTypes.HEART_RATE); val cad = series(SensorTypes.CADENCE); val pw = series(SensorTypes.POWER)
        fun latest(list: List<ExportedSensorSample>, t: Long): Int? {
            var lo = 0; var hi = list.size - 1; var found = -1
            while (lo <= hi) { val mid = (lo + hi) ushr 1; if (list[mid].timestampMillis <= t) { found = mid; lo = mid + 1 } else hi = mid - 1 }
            return if (found >= 0 && t - list[found].timestampMillis <= MAX_SENSOR_AGE_MILLIS) Math.round(list[found].value).toInt() else null
        }
        val recorded = com.recoveredfitness.core.recording.RecordedMeasurements(activity.summary.type, activity.provenance)
        val breaks = recorded.breaks(activity.points, activity.timing.pauses)
        val accumulator = com.recoveredfitness.core.recording.ActivityAccumulator(recorded.policy)
        val samples = activity.points.mapIndexed { index, p ->
            val accepted = accumulator.add(p, index in breaks)
            ExchangeSample(p.timestampMillis, p.latitudeDegrees, p.longitudeDegrees, p.altitudeMeters, latest(hr, p.timestampMillis), latest(cad, p.timestampMillis), latest(pw, p.timestampMillis),
                distanceMeters = accumulator.metrics().distanceMeters.takeIf { recorded.policy.adaptive && accepted },
                startsSegment = index > 0 && accepted && accumulator.startsNewTrackSegment)
        }
        val s = activity.summary
        val laps = if (activity.laps.isNotEmpty()) {
            recordedLaps(activity)
        } else if (s.splits.isEmpty()) listOf(ExchangeLap(s.startedAtMillis, s.metrics.elapsedMillis, s.metrics.distanceMeters))
        else {
            var start = s.startedAtMillis
            s.splits.map { sp -> ExchangeLap(start, sp.durationMillis, sp.distanceMeters).also { start += sp.durationMillis } }
        }
        return ExchangeActivity(s.type, s.startedAtMillis, samples, laps, s.name)
    }

    private fun recordedLaps(activity: RecordedActivity): List<ExchangeLap> {
        val summary = activity.summary
        val pauses = activity.timing.pauses.mapNotNull { pause ->
            val from = pause.startedAtMillis.coerceIn(summary.startedAtMillis, summary.endedAtMillis)
            val to = (pause.endedAtMillis ?: summary.endedAtMillis).coerceIn(from, summary.endedAtMillis)
            if (to > from) from to to else null
        }.sortedBy { it.first }
        var active = 0L
        var start = summary.startedAtMillis
        var pauseIndex = 0
        var distance = 0.0
        return buildList {
            val ordered = activity.laps.sortedBy { it.index }
            for ((index, lap) in ordered.withIndex()) {
                val duration = lap.activeMillis.coerceIn(0, (summary.metrics.activeMillis - active).coerceAtLeast(0))
                active += duration
                var end = start + duration
                while (pauseIndex < pauses.size && pauses[pauseIndex].first < end) {
                    val (pausedAt, resumedAt) = pauses[pauseIndex++]
                    end += (resumedAt - maxOf(pausedAt, start)).coerceAtLeast(0)
                }
                val last = index == ordered.lastIndex && active >= summary.metrics.activeMillis
                end = if (last) summary.endedAtMillis else end.coerceIn(start, summary.endedAtMillis)
                add(ExchangeLap(start, end - start, lap.distanceMeters, timerMillis = duration.coerceAtMost(end - start)))
                start = end
                distance += lap.distanceMeters
            }
            if (start < summary.endedAtMillis) {
                val elapsed = summary.endedAtMillis - start
                val activeTail = (summary.metrics.activeMillis - active).coerceIn(0, elapsed)
                add(ExchangeLap(start, elapsed, (summary.metrics.distanceMeters - distance).coerceAtLeast(0.0), timerMillis = activeTail))
            }
        }
    }

    /** Heart rate, cadence and power of [samples] as stored sensor samples (one per non-null reading). */
    fun sensorSamples(samples: List<ExchangeSample>): List<ExportedSensorSample> = samples.flatMap { s ->
        listOfNotNull(
            s.heartRateBpm?.let { ExportedSensorSample(s.timestampMillis, SensorTypes.HEART_RATE, it.toDouble(), "bpm") },
            s.cadenceRpm?.let { ExportedSensorSample(s.timestampMillis, SensorTypes.CADENCE, it.toDouble(), "rpm") },
            s.powerWatts?.let { ExportedSensorSample(s.timestampMillis, SensorTypes.POWER, it.toDouble(), "W") }
        )
    }
}

/**
 * Sport and sub-sport vocabulary of the three formats. FIT carries both `sport` and `sub_sport`, GPX carries free text in `trk/type`
 * (written as Garmin Connect style names such as `trail_running`), TCX has only Running, Biking and Other and so loses the variant.
 */
internal object SportMapping {
    private const val FIT_GENERIC = 0; private const val FIT_RUNNING = 1; private const val FIT_CYCLING = 2; private const val FIT_FITNESS_EQUIPMENT = 4
    private const val FIT_TRAINING = 10; private const val FIT_WALKING = 11; private const val FIT_HIKING = 17

    /** FIT (sport, sub_sport) written for [t]. Sub sport values: treadmill 1, trail 3, indoor_cycling 6, mountain 8, e_bike_fitness 28, gravel_cycling 46. */
    fun toFit(t: ActivityType): Pair<Int, Int> = when (t) {
        ActivityType.RUN -> FIT_RUNNING to 0; ActivityType.TRAIL_RUN -> FIT_RUNNING to 3; ActivityType.INDOOR_RUN -> FIT_RUNNING to 1
        ActivityType.RIDE -> FIT_CYCLING to 0; ActivityType.GRAVEL_RIDE -> FIT_CYCLING to 46; ActivityType.MOUNTAIN_BIKE -> FIT_CYCLING to 8
        ActivityType.E_BIKE -> FIT_CYCLING to 28; ActivityType.INDOOR_RIDE -> FIT_CYCLING to 6
        ActivityType.WALK -> FIT_WALKING to 0; ActivityType.HIKE -> FIT_HIKING to 0; ActivityType.WORKOUT -> FIT_TRAINING to 0
        ActivityType.OTHER -> FIT_GENERIC to 0
    }

    fun fromFit(sport: Int?, sub: Int?): ActivityType = when (sport) {
        FIT_RUNNING -> when (sub) { 1 -> ActivityType.INDOOR_RUN; 3 -> ActivityType.TRAIL_RUN; else -> ActivityType.RUN }
        FIT_CYCLING -> when (sub) { 6 -> ActivityType.INDOOR_RIDE; 8 -> ActivityType.MOUNTAIN_BIKE; 28, 47 -> ActivityType.E_BIKE; 46 -> ActivityType.GRAVEL_RIDE; else -> ActivityType.RIDE }
        FIT_WALKING -> ActivityType.WALK
        FIT_HIKING -> ActivityType.HIKE
        FIT_TRAINING -> ActivityType.WORKOUT
        FIT_FITNESS_EQUIPMENT -> when (sub) { 1 -> ActivityType.INDOOR_RUN; 6 -> ActivityType.INDOOR_RIDE; else -> ActivityType.WORKOUT }
        else -> ActivityType.OTHER
    }

    fun toGpx(t: ActivityType): String = when (t) {
        ActivityType.RUN -> "running"; ActivityType.TRAIL_RUN -> "trail_running"; ActivityType.INDOOR_RUN -> "treadmill_running"
        ActivityType.RIDE -> "cycling"; ActivityType.GRAVEL_RIDE -> "gravel_cycling"; ActivityType.MOUNTAIN_BIKE -> "mountain_biking"
        ActivityType.E_BIKE -> "e_bike_fitness"; ActivityType.INDOOR_RIDE -> "indoor_cycling"
        ActivityType.WALK -> "walking"; ActivityType.HIKE -> "hiking"; ActivityType.WORKOUT -> "training"; ActivityType.OTHER -> "other"
    }

    /** Reads GPX `type` text (our names, Garmin Connect names and common spellings). Unknown text is [ActivityType.OTHER]. */
    fun fromText(text: String?): ActivityType = when (text?.trim()?.lowercase()?.replace(' ', '_')?.replace('-', '_')) {
        "run", "running" -> ActivityType.RUN
        "trail_running", "trail_run" -> ActivityType.TRAIL_RUN
        "treadmill_running", "treadmill", "indoor_running", "virtual_run" -> ActivityType.INDOOR_RUN
        "ride", "cycling", "biking", "bike", "road_biking" -> ActivityType.RIDE
        "gravel_cycling", "gravel_ride" -> ActivityType.GRAVEL_RIDE
        "mountain_biking", "mountain_bike", "mountain_biking_" -> ActivityType.MOUNTAIN_BIKE
        "e_bike_fitness", "e_bike_mountain", "e_bike", "ebikeride" -> ActivityType.E_BIKE
        "indoor_cycling", "virtual_ride" -> ActivityType.INDOOR_RIDE
        "walk", "walking" -> ActivityType.WALK
        "hike", "hiking" -> ActivityType.HIKE
        "training", "workout", "strength_training", "cardio" -> ActivityType.WORKOUT
        else -> ActivityType.OTHER
    }

    /** The TCX sport attribute: only the family survives. */
    fun toTcx(t: ActivityType): String = when (t.family) { ActivityType.RUN -> "Running"; ActivityType.RIDE -> "Biking"; else -> "Other" }

    /** True when exporting [t] to [format] writes a different (less specific) sport than the app holds. */
    fun losesDetail(t: ActivityType, format: String): Boolean = when (format.uppercase()) {
        "TCX" -> t != ActivityType.RUN && t != ActivityType.RIDE && t != ActivityType.OTHER
        else -> false
    }
}

internal fun sportFromText(text: String?): ActivityType = SportMapping.fromText(text)

/**
 * Optional privacy step for export and share: removes the position and altitude of the first and last [radiusMeters] of the route
 * (measured along the path). Time, heart rate, cadence, power and distance are kept. When the whole route is shorter than twice the radius
 * every position is removed. Names, notes and the rest of the track are not changed, so this hides where an activity starts and ends but does not
 * anonymise the route.
 */
object ExchangeRedaction {
    const val DEFAULT_RADIUS_METERS = 200.0

    fun hideStartAndEnd(activity: ExchangeActivity, radiusMeters: Double = DEFAULT_RADIUS_METERS): ExchangeActivity {
        require(radiusMeters >= 0 && radiusMeters.isFinite()) { "radius must be a finite, non-negative number" }
        val positioned = activity.samples.indices.filter { activity.samples[it].hasPosition }
        if (positioned.isEmpty() || radiusMeters == 0.0) return activity
        fun geo(i: Int) = GeoPoint(activity.samples[i].timestampMillis, activity.samples[i].latitudeDegrees!!, activity.samples[i].longitudeDegrees!!)
        val hidden = HashSet<Int>()
        var walked = 0.0
        hidden += positioned.first()
        for (k in 1 until positioned.size) {
            walked += GeoMath.distanceMeters(geo(positioned[k - 1]), geo(positioned[k]))
            if (walked >= radiusMeters) break
            hidden += positioned[k]
        }
        walked = 0.0
        hidden += positioned.last()
        for (k in positioned.size - 2 downTo 0) {
            walked += GeoMath.distanceMeters(geo(positioned[k + 1]), geo(positioned[k]))
            if (walked >= radiusMeters) break
            hidden += positioned[k]
        }
        return activity.copy(samples = activity.samples.mapIndexed { i, s ->
            if (i in hidden) s.copy(latitudeDegrees = null, longitudeDegrees = null, altitudeMeters = null) else s
        })
    }

    /**
     * Removes the position and altitude of every sample that lies inside any of [zones] (for example around home or work). The input is not changed.
     * Time and sensor readings stay. A sample is hidden when its distance to a zone centre is at most the zone radius.
     */
    fun applyZones(activity: ExchangeActivity, zones: List<PrivacyZone>): ExchangeActivity {
        if (zones.isEmpty()) return activity
        return activity.copy(samples = activity.samples.map { s ->
            val lat = s.latitudeDegrees; val lon = s.longitudeDegrees
            if (lat != null && lon != null && zones.any { it.contains(lat, lon) }) s.copy(latitudeDegrees = null, longitudeDegrees = null, altitudeMeters = null) else s
        })
    }

    /** Zones first, then (when [hideEnds]) the start and end trim of [trimMeters]. This is the single entry point export and share use. */
    fun apply(activity: ExchangeActivity, zones: List<PrivacyZone>, hideEnds: Boolean, trimMeters: Double = DEFAULT_RADIUS_METERS): ExchangeActivity {
        val zoned = applyZones(activity, zones)
        return if (hideEnds) hideStartAndEnd(zoned, trimMeters) else zoned
    }
}

/** A circle on the map inside which exported tracks carry no position. [label] is only for the user's own list and is never exported. */
data class PrivacyZone(val label: String, val latitudeDegrees: Double, val longitudeDegrees: Double, val radiusMeters: Double) {
    init {
        require(latitudeDegrees in -90.0..90.0 && longitudeDegrees in -180.0..180.0) { "zone centre is not a valid coordinate" }
        require(radiusMeters.isFinite() && radiusMeters in MIN_RADIUS_METERS..MAX_RADIUS_METERS) { "zone radius must be between ${MIN_RADIUS_METERS.toInt()} and ${MAX_RADIUS_METERS.toInt()} m" }
    }
    fun contains(lat: Double, lon: Double): Boolean =
        GeoMath.distanceMeters(GeoPoint(0, latitudeDegrees, longitudeDegrees), GeoPoint(0, lat, lon)) <= radiusMeters
    companion object { const val MIN_RADIUS_METERS = 50.0; const val MAX_RADIUS_METERS = 5000.0 }
}
