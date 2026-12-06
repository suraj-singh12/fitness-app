package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.RecordedActivity
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

/** JSON client for an owner-controlled reference service. No production endpoint or credential is embedded. */
class HttpActivitySyncService(private val baseUrl: String, private val bearerToken: String) : ActivitySyncService {
    override fun upload(activity: RecordedActivity): SyncResult {
        return try {
            val connection = (URI("$baseUrl/api/v1/activities").toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000; readTimeout = 5_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            val payload = serialize(activity)
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            when (val code = connection.responseCode) {
                in 200..299 -> {
                    val response = JSONObject(connection.inputStream.readBytes().decodeToString())
                    SyncResult.Accepted(response.optString("remoteId", activity.summary.id))
                }
                401, 403 -> SyncResult.Rejected("authentication rejected", retryable = false)
                in 400..499 -> SyncResult.Rejected("server rejected activity with HTTP $code", retryable = false)
                else -> SyncResult.Rejected("server unavailable with HTTP $code", retryable = true)
            }.also { connection.disconnect() }
        } catch (_: Exception) { SyncResult.Offline }
    }


    fun exportActivities(): JSONObject? = if (request("GET", "/api/v1/activities") in 200..299) runCatching { JSONObject(lastResponseBody) }.getOrNull() else null

    fun delete(remoteId: String): Boolean {
        val encoded = java.net.URLEncoder.encode(remoteId, Charsets.UTF_8).replace("+", "%20")
        val code = request("DELETE", "/api/v1/activities/$encoded", expectBody = false)
        return code in 200..299
    }

    private fun request(method: String, path: String, expectBody: Boolean = true): Int {
        val connection = (URI("$baseUrl$path").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000; readTimeout = 5_000
            setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return try {
            val code = connection.responseCode
            if (expectBody && code in 200..299) lastResponseBody = connection.inputStream.readBytes().decodeToString()
            code
        } finally { connection.disconnect() }
    }

    private var lastResponseBody: String? = null

    companion object {
        fun serialize(activity: RecordedActivity): JSONObject {
            val points = JSONArray()
            activity.points.forEach { p ->
                points.put(JSONObject().put("timestampMillis", p.timestampMillis).put("latitude", p.latitudeDegrees).put("longitude", p.longitudeDegrees)
                    .put("altitudeMeters", p.altitudeMeters).put("horizontalAccuracyMeters", p.horizontalAccuracyMeters).put("sensorSpeedMetersPerSecond", p.sensorSpeedMetersPerSecond))
            }
            val m = activity.summary.metrics
            return JSONObject()
                .put("clientActivityId", activity.summary.id)
                .put("type", activity.summary.type.name)
                .put("startedAtMillis", activity.summary.startedAtMillis)
                .put("endedAtMillis", activity.summary.endedAtMillis)
                .put("name", activity.summary.name)
                .put("notes", activity.summary.notes)
                .put("metrics", JSONObject().put("elapsedMillis", m.elapsedMillis).put("movingMillis", m.movingMillis).put("activeMillis", m.activeMillis).put("distanceMeters", m.distanceMeters).put("elevationGainMeters", m.elevationGainMeters).put("elevationLossMeters", m.elevationLossMeters))
                .put("points", points)
        }

        fun authenticate(baseUrl: String, userId: String, password: String, register: Boolean = false): String? {
            fun post(path: String, body: JSONObject): JSONObject? {
                val connection = (URI("$baseUrl$path").toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 5_000; readTimeout = 5_000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.readBytes()?.decodeToString() ?: return null
                connection.disconnect()
                return runCatching { JSONObject(text) }.getOrNull()
            }
            val body = JSONObject().put("userId", userId).put("password", password)
            if (register) post("/api/v1/register", body)
            return post("/api/v1/auth/token", body)?.optString("token")?.ifBlank { null }
        }
    }
}
