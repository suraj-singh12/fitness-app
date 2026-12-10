package com.recoveredfitness.app.export

import android.content.Context
import com.recoveredfitness.core.export.ExchangeRedaction
import com.recoveredfitness.core.export.PrivacyZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * The user's location privacy choices for exports and shares: circles (home, work) inside which no position is written, and the distance the
 * per-export "hide start and end" option removes. Stored in app-private preferences. Stored activities are never changed by these settings.
 */
class PrivacySettings(context: Context) {
    private val prefs = context.getSharedPreferences("privacy", Context.MODE_PRIVATE)

    var trimMeters: Int
        get() = prefs.getInt("trim_meters", ExchangeRedaction.DEFAULT_RADIUS_METERS.toInt()).coerceIn(MIN_TRIM, MAX_TRIM)
        set(v) { prefs.edit().putInt("trim_meters", v.coerceIn(MIN_TRIM, MAX_TRIM)).apply() }

    fun zones(): List<PrivacyZone> {
        val text = prefs.getString("zones", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(text)
            (0 until a.length()).map { val o = a.getJSONObject(it); PrivacyZone(o.getString("label"), o.getDouble("lat"), o.getDouble("lon"), o.getDouble("radius")) }
        }.getOrDefault(emptyList()) // a damaged value hides nothing extra but never blocks an export
    }

    /** Returns null on success or a message for the screen. */
    fun addZone(label: String, lat: Double?, lon: Double?, radius: Double?): String? {
        if (lat == null || lon == null || radius == null) return "Enter latitude, longitude and radius as numbers"
        val zone = runCatching { PrivacyZone(label.trim().ifEmpty { "Zone" }.take(40), lat, lon, radius) }.getOrElse { return it.message }
        val current = zones()
        if (current.size >= MAX_ZONES) return "At most $MAX_ZONES zones"
        save(current + zone)
        return null
    }

    fun removeZone(index: Int) { save(zones().filterIndexed { i, _ -> i != index }) }

    private fun save(zones: List<PrivacyZone>) {
        val a = JSONArray(); zones.forEach { a.put(JSONObject().put("label", it.label).put("lat", it.latitudeDegrees).put("lon", it.longitudeDegrees).put("radius", it.radiusMeters)) }
        prefs.edit().putString("zones", a.toString()).apply()
    }

    companion object { const val MAX_ZONES = 10; const val MIN_TRIM = 50; const val MAX_TRIM = 2000 }
}
