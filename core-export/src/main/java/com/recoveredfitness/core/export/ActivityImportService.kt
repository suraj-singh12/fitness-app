package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.ActivityCalculator
import java.security.MessageDigest

class ActivityImportService(private val calculator: ActivityCalculator = ActivityCalculator()) {
    sealed interface ImportResult {
        data class Success(val activity: RecordedActivity, val rejectedPointCount: Int, val warnings: List<String> = emptyList()) : ImportResult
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
