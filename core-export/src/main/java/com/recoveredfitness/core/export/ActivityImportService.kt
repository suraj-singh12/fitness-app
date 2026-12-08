package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityLap
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.ActivityCalculator
import java.security.MessageDigest

class ActivityImportService(private val calculator: ActivityCalculator = ActivityCalculator()) {
    sealed interface ImportResult {
        data class Success(val activity: RecordedActivity, val rejectedPointCount: Int, val warnings: List<String> = emptyList(), val sensorSamples: List<ExportedSensorSample> = emptyList(), val laps: List<ExchangeLap> = emptyList()) : ImportResult
        data class Failure(val reason: String) : ImportResult
    }

    fun importGpx(xml: String, type: ActivityType = ActivityType.OTHER): ImportResult {
        val decoded = try { GpxCodec().importDetailed(xml) } catch (e: Exception) { return ImportResult.Failure("invalid GPX XML: ${e.message}") }
        val warnings = buildList {
            if (decoded.missingTimeCount > 0) add("${decoded.missingTimeCount} GPX points omitted because timestamps were missing or invalid")
            if (decoded.invalidPointCount > 0) add("${decoded.invalidPointCount} GPX points omitted because coordinates were invalid")
        }
        return importDecoded(decoded.points, xml, type, "GPX", warnings)
    }

    fun importTcx(xml: String, type: ActivityType = ActivityType.OTHER): ImportResult {
        val points = try { TcxCodec().import(xml) } catch (e: Exception) { return ImportResult.Failure("invalid TCX XML: ${e.message}") }
        return importDecoded(points, xml, type, "TCX")
    }

    enum class Format {
        GPX, TCX, FIT;
        companion object {
            /** Detects the format from the first bytes of a file: the `.FIT` signature, else the TCX or GPX root element. Defaults to GPX. */
            fun detect(head: ByteArray, length: Int = head.size): Format {
                val n = minOf(length, head.size)
                if (n >= 12 && String(head, 8, 4, Charsets.ISO_8859_1) == ".FIT") return FIT
                val text = String(head, 0, n, Charsets.ISO_8859_1)
                return if (text.contains("TrainingCenterDatabase")) TCX else GPX
            }
        }
    }

    /**
     * Streaming import with a byte limit and cooperative cancellation (throws [ImportCancelledException]). Heart rate, cadence and power
     * are returned as [ImportResult.Success.sensorSamples] and laps as [ImportResult.Success.laps]. The activity id is derived from the
     * SHA-256 of the bytes read, so importing the same file twice yields the same id.
     */
    fun importStream(format: Format, input: java.io.InputStream, type: ActivityType? = null, limitBytes: Long = 30L * 1024 * 1024, isCancelled: () -> Boolean = { false }): ImportResult {
        val md = MessageDigest.getInstance("SHA-256")
        val source = java.security.DigestInputStream(input, md)
        val decoded = try {
            when (format) {
                Format.GPX -> GpxExchange.import(source, limitBytes, isCancelled)
                Format.TCX -> TcxExchange.import(source, limitBytes, isCancelled)
                Format.FIT -> FitExchange.import(source, limitBytes, isCancelled)
            }
        } catch (e: ImportCancelledException) { throw e
        } catch (e: ImportTooLargeException) { return ImportResult.Failure(e.message ?: "file too large")
        } catch (e: FitFormatException) { return ImportResult.Failure("invalid FIT file: ${e.message}")
        } catch (e: Exception) { return ImportResult.Failure("invalid $format file: ${e.message}") }
        val points = decoded.activity.geoPoints()
        if (points.size < 2) return ImportResult.Failure("$format contains fewer than two usable track points")
        if (points.zipWithNext().any { it.second.timestampMillis < it.first.timestampMillis }) return ImportResult.Failure("$format timestamps are not monotonic")
        val calculation = calculator.calculate(points)
        if (calculation.acceptedPoints.size < 2) return ImportResult.Failure("all $format points were rejected by quality policy")
        val digest = md.digest().joinToString("") { "%02x".format(it) }
        val summary = ActivitySummary(
            id = "import-$digest", type = type ?: decoded.activity.type,
            startedAtMillis = calculation.acceptedPoints.first().timestampMillis, endedAtMillis = calculation.acceptedPoints.last().timestampMillis,
            metrics = calculation.metrics, splits = calculation.splits, name = decoded.activity.name
        )
        // A single lap that spans the whole file carries no information (exports write one when the activity has none), so only real lap lists are stored.
        val storedLaps = decoded.activity.laps.takeIf { it.size > 1 }?.mapIndexed { i, l -> ActivityLap(i + 1, l.elapsedMillis, l.distanceMeters ?: 0.0) } ?: emptyList()
        return ImportResult.Success(RecordedActivity(summary, calculation.acceptedPoints, laps = storedLaps), calculation.rejectedPointCount, decoded.warnings,
            ExchangeMapper.sensorSamples(decoded.activity.samples), decoded.activity.laps)
    }

    private fun importDecoded(points: List<com.recoveredfitness.core.domain.GeoPoint>, xml: String, type: ActivityType, format: String, warnings: List<String> = emptyList()): ImportResult {
        if (points.size < 2) return ImportResult.Failure("$format contains fewer than two usable track points")
        if (points.zipWithNext().any { it.second.timestampMillis < it.first.timestampMillis }) return ImportResult.Failure("$format timestamps are not monotonic")
        val calculation = calculator.calculate(points)
        if (calculation.acceptedPoints.size < 2) return ImportResult.Failure("all $format points were rejected by quality policy")
        val digest = MessageDigest.getInstance("SHA-256").digest(xml.toByteArray()).joinToString("") { "%02x".format(it) }
        val summary = ActivitySummary(
            id = "import-$digest",
            type = type,
            startedAtMillis = calculation.acceptedPoints.first().timestampMillis,
            endedAtMillis = calculation.acceptedPoints.last().timestampMillis,
            metrics = calculation.metrics,
            splits = calculation.splits
        )
        return ImportResult.Success(RecordedActivity(summary, calculation.acceptedPoints), calculation.rejectedPointCount, warnings)
    }
}
