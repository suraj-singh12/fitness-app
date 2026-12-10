package com.recoveredfitness.app.export

import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.export.ExchangeMapper
import com.recoveredfitness.core.export.ExchangeRedaction
import com.recoveredfitness.core.export.ExportedSensorSample
import com.recoveredfitness.core.export.FitExchange
import com.recoveredfitness.core.export.GpxExchange
import com.recoveredfitness.core.export.PrivacyZone
import com.recoveredfitness.core.export.TcxExchange

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    GPX("GPX", "gpx", "application/gpx+xml"), TCX("TCX", "tcx", "application/vnd.garmin.tcx+xml"), FIT("FIT", "fit", "application/vnd.ant.fit")
}

class RenderedExport(val fileName: String, val mimeType: String, val bytes: ByteArray)

/** Turns one stored activity (with its heart rate, cadence and power samples) into a GPX, TCX or FIT file. Pure, so it runs on any thread and is unit tested. */
object ActivityFileExporter {
    fun render(activity: RecordedActivity, sensors: List<ExportedSensorSample>, format: ExportFormat, hideStartAndEnd: Boolean = false,
               zones: List<PrivacyZone> = emptyList(), trimMeters: Double = ExchangeRedaction.DEFAULT_RADIUS_METERS): RenderedExport {
        // Redaction works on the exchange copy; the stored activity is not touched.
        val exchange = ExchangeRedaction.apply(ExchangeMapper.fromRecorded(activity, sensors), zones, hideStartAndEnd, trimMeters)
        val bytes = when (format) {
            ExportFormat.GPX -> GpxExchange.export(exchange).toByteArray(Charsets.UTF_8)
            ExportFormat.TCX -> TcxExchange.export(exchange).toByteArray(Charsets.UTF_8)
            ExportFormat.FIT -> FitExchange.export(exchange)
        }
        // The id is a database key that may come from an imported file name hash or a generated id; keep only safe characters in the file name.
        val safeId = activity.summary.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        return RenderedExport("activity-$safeId.${format.extension}", format.mimeType, bytes)
    }

    /** What an export of [type] leaves out, for the screen. Null when nothing about the sport is lost. */
    fun limitation(type: ActivityType): String? = when {
        type == ActivityType.RUN || type == ActivityType.RIDE || type == ActivityType.OTHER -> null
        type.family == ActivityType.RUN || type.family == ActivityType.RIDE -> "TCX has no ${type.label.lowercase()} variant, so it is written as ${if (type.family == ActivityType.RUN) "running" else "biking"}. GPX and FIT keep it."
        else -> "TCX has no ${type.label.lowercase()} sport, so it is written as Other. GPX and FIT keep it."
    }

    const val LIMITS_NOTE = "GPX has no laps and no standard power field. TCX has only running, biking and other. Elapsed time between samples, pauses, speed and calories are not exported."
}
