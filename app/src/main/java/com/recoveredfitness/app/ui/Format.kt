package com.recoveredfitness.app.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Display formatting kept free of Android types so it is easy to test. Units are metric; a missing value reads as an en dash, never as zero. */
object Fmt {
    const val NONE = "\u2013"

    fun duration(ms: Long): String = "%d:%02d:%02d".format(ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60)
    fun kilometres(meters: Double): String = "%.2f".format(Locale.ROOT, meters / 1000.0)
    fun pace(secondsPerKm: Double?): String = if (secondsPerKm == null || !secondsPerKm.isFinite() || secondsPerKm <= 0) NONE else "%d:%02d".format((secondsPerKm / 60).toInt(), (secondsPerKm % 60).toInt())
    fun speedKmh(metersPerSecond: Double): String = "%.1f".format(Locale.ROOT, metersPerSecond * 3.6)
    fun metres(v: Double): String = "%.0f".format(Locale.ROOT, v)
    fun dateTime(millis: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
    fun sportLabel(name: String): String = com.recoveredfitness.core.domain.ActivityType.entries.firstOrNull { it.name == name }?.label ?: name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
