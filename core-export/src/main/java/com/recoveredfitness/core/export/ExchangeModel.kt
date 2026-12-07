package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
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
    val distanceMeters: Double? = null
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

data class ExchangeLap(val startedAtMillis: Long, val elapsedMillis: Long, val distanceMeters: Double?, val calories: Int? = null)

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
     * at or before its time and within [MAX_SENSOR_AGE_MILLIS]. Splits become laps; the whole activity is one lap when there are no splits.
     */
    fun fromRecorded(activity: RecordedActivity, sensors: List<ExportedSensorSample> = emptyList()): ExchangeActivity {
        fun series(type: String) = sensors.filter { it.sensorType == type }.sortedBy { it.timestampMillis }
        val hr = series(SensorTypes.HEART_RATE); val cad = series(SensorTypes.CADENCE); val pw = series(SensorTypes.POWER)
        fun latest(list: List<ExportedSensorSample>, t: Long): Int? {
            var lo = 0; var hi = list.size - 1; var found = -1
            while (lo <= hi) { val mid = (lo + hi) ushr 1; if (list[mid].timestampMillis <= t) { found = mid; lo = mid + 1 } else hi = mid - 1 }
            return if (found >= 0 && t - list[found].timestampMillis <= MAX_SENSOR_AGE_MILLIS) Math.round(list[found].value).toInt() else null
        }
        val samples = activity.points.map { p ->
            ExchangeSample(p.timestampMillis, p.latitudeDegrees, p.longitudeDegrees, p.altitudeMeters, latest(hr, p.timestampMillis), latest(cad, p.timestampMillis), latest(pw, p.timestampMillis))
        }
        val s = activity.summary
        val laps = if (s.splits.isEmpty()) listOf(ExchangeLap(s.startedAtMillis, s.metrics.elapsedMillis, s.metrics.distanceMeters))
        else {
            var start = s.startedAtMillis
            s.splits.map { sp -> ExchangeLap(start, sp.durationMillis, sp.distanceMeters).also { start += sp.durationMillis } }
        }
        return ExchangeActivity(s.type, s.startedAtMillis, samples, laps, s.name)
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

internal fun sportFromText(text: String?): ActivityType = when (text?.trim()?.lowercase()) {
    "run", "running" -> ActivityType.RUN
    "ride", "cycling", "biking", "bike" -> ActivityType.RIDE
    "walk", "walking" -> ActivityType.WALK
    "hike", "hiking" -> ActivityType.HIKE
    else -> ActivityType.OTHER
}
