package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityLap
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.domain.Split
import org.json.JSONArray
import org.json.JSONObject

/** A finished activity with its stored sensor samples. */
data class ExportedActivity(val activity: RecordedActivity, val sensorSamples: List<ExportedSensorSample> = emptyList())

data class BackupTrainingDocument(val owner: String, val kind: String, val id: String, val name: String, val data: String)

data class FullExportData(
    val exportedAtMillis: Long, val activities: List<ExportedActivity>, val routes: List<SavedRoute> = emptyList(),
    val trainingDocuments: List<BackupTrainingDocument> = emptyList()
)

/**
 * Lossless machine-readable export of everything the user owns on the device (format `recovered-fitness-export`, see
 * docs/interoperability/full-export.md). Writing is deterministic: keys appear in a fixed order and numbers use their shortest
 * exact decimal form, so exporting the same data twice yields identical bytes. Monotonic clock anchors are process-local and not exported.
 */
object FullExport {
    const val FORMAT = "recovered-fitness-export"
    const val VERSION = 1

    fun write(data: FullExportData): String = StringBuilder().also { write(data, it) }.toString()

    fun write(data: FullExportData, out: Appendable) {
        val w = Json(out)
        w.raw("{\"format\":"); w.str(FORMAT); w.raw(",\"version\":$VERSION,\"exportedAtMillis\":${data.exportedAtMillis},\"activities\":[")
        data.activities.forEachIndexed { i, a -> if (i > 0) w.raw(","); activity(w, a) }
        w.raw("],\"routes\":[")
        data.routes.forEachIndexed { i, r -> if (i > 0) w.raw(","); route(w, r) }
        w.raw("]")
        if (data.trainingDocuments.isNotEmpty()) {
            w.raw(",\"trainingDocuments\":[")
            data.trainingDocuments.forEachIndexed { index, doc ->
                if (index > 0) w.raw(",")
                w.raw(JSONObject().put("owner", doc.owner).put("kind", doc.kind).put("id", doc.id)
                    .put("name", doc.name).put("data", JSONObject(doc.data)).toString())
            }
            w.raw("]")
        }
        w.raw("}")
    }

    private class Json(val out: Appendable) {
        fun raw(s: String) { out.append(s) }
        fun str(s: String?) { if (s == null) out.append("null") else out.append(JSONObject.quote(s)) }
        fun num(d: Double) { require(d.isFinite()) { "non-finite number cannot be exported" }; out.append(d.toString()) }
        fun key(k: String) { out.append(JSONObject.quote(k)).append(':') }
    }

    private fun Json.optNum(k: String, v: Double?) { if (v != null) { raw(",") ; key(k); num(v) } }

    private fun activity(w: Json, a: ExportedActivity) {
        val s = a.activity.summary; val m = s.metrics
        w.raw("{"); w.key("id"); w.str(s.id); w.raw(","); w.key("type"); w.str(s.type.name)
        w.raw(",\"startedAtMillis\":${s.startedAtMillis},\"endedAtMillis\":${s.endedAtMillis},"); w.key("name"); w.str(s.name); w.raw(","); w.key("notes"); w.str(s.notes)
        w.raw(",\"editedAtMillis\":${s.editedAtMillis ?: "null"}")
        // Added after version 1 shipped: written only when present so older files and golden output are unchanged, and read as optional.
        s.sessionRpe?.let { w.raw(",\"sessionRpe\":$it") }
        if (s.manual) w.raw(",\"manual\":true")
        if (a.activity.laps.isNotEmpty()) {
            w.raw(",\"laps\":[")
            a.activity.laps.forEachIndexed { i, l -> if (i > 0) w.raw(","); w.raw("{\"index\":${l.index},\"activeMillis\":${l.activeMillis},\"distanceMeters\":"); w.num(l.distanceMeters); w.raw("}") }
            w.raw("]")
        }
        w.raw(",\"metrics\":{\"elapsedMillis\":${m.elapsedMillis},\"movingMillis\":${m.movingMillis},\"activeMillis\":${m.activeMillis}")
        w.raw(",\"distanceMeters\":"); w.num(m.distanceMeters); w.raw(",\"elevationGainMeters\":"); w.num(m.elevationGainMeters); w.raw(",\"elevationLossMeters\":"); w.num(m.elevationLossMeters)
        w.raw(",\"averageSpeedMps\":"); w.num(m.averageSpeedMetersPerSecond); w.raw(",\"averageMovingSpeedMps\":"); w.num(m.averageMovingSpeedMetersPerSecond); w.raw(",\"maxSpeedMps\":"); w.num(m.maxSpeedMetersPerSecond)
        w.raw("},\"splits\":[")
        s.splits.forEachIndexed { i, sp ->
            if (i > 0) w.raw(",")
            w.raw("{\"index\":${sp.index},\"distanceMeters\":"); w.num(sp.distanceMeters); w.raw(",\"durationMillis\":${sp.durationMillis},\"averageSpeedMps\":"); w.num(sp.averageSpeedMetersPerSecond); w.raw(",\"complete\":${sp.complete}}")
        }
        val t = a.activity.timing
        w.raw("],\"timing\":{\"segments\":[")
        t.segments.forEachIndexed { i, x -> if (i > 0) w.raw(","); w.raw("{\"index\":${x.index},\"startedAtMillis\":${x.startedAtMillis},\"endedAtMillis\":${x.endedAtMillis ?: "null"},\"activeMillis\":${x.activeMillis ?: "null"}}") }
        w.raw("],\"pauses\":[")
        t.pauses.forEachIndexed { i, x -> if (i > 0) w.raw(","); w.raw("{\"index\":${x.index},\"type\":\"${x.type.name}\",\"startedAtMillis\":${x.startedAtMillis},\"endedAtMillis\":${x.endedAtMillis ?: "null"},\"durationMillis\":${x.durationMillis ?: "null"}}") }
        w.raw("],\"discontinuities\":[")
        t.discontinuities.forEachIndexed { i, x -> if (i > 0) w.raw(","); w.raw("{\"atMillis\":${x.atMillis},\"kind\":\"${x.kind.name}\",\"gapMillis\":${x.gapMillis},\"detail\":"); w.str(x.detail); w.raw("}") }
        w.raw("]},\"provenance\":")
        val p = a.activity.provenance
        if (p == null) w.raw("null") else {
            w.raw("{\"methodVersion\":"); w.str(p.methodVersion); w.raw(",\"inputHash\":"); w.str(p.inputHash); w.raw(",\"parameters\":{")
            p.parameters.entries.sortedBy { it.key }.forEachIndexed { i, e -> if (i > 0) w.raw(","); w.key(e.key); w.str(e.value) }
            w.raw("}}")
        }
        w.raw(",\"points\":[")
        a.activity.points.forEachIndexed { i, pt ->
            if (i > 0) w.raw(",")
            w.raw("{\"t\":${pt.timestampMillis},\"lat\":"); w.num(pt.latitudeDegrees); w.raw(",\"lon\":"); w.num(pt.longitudeDegrees)
            w.optNum("alt", pt.altitudeMeters); w.optNum("acc", pt.horizontalAccuracyMeters?.toDouble()); w.optNum("speed", pt.sensorSpeedMetersPerSecond?.toDouble()); w.raw("}")
        }
        w.raw("],\"sensorSamples\":[")
        a.sensorSamples.forEachIndexed { i, x ->
            if (i > 0) w.raw(",")
            w.raw("{\"t\":${x.timestampMillis},\"type\":"); w.str(x.sensorType); w.raw(",\"value\":"); w.num(x.value); w.raw(",\"unit\":"); w.str(x.unit); w.raw(",\"metadata\":"); w.str(x.metadata); w.raw("}")
        }
        w.raw("]}")
    }

    private fun route(w: Json, r: SavedRoute) {
        w.raw("{"); w.key("id"); w.str(r.id); w.raw(","); w.key("name"); w.str(r.name); w.raw(",\"createdAtMillis\":${r.createdAtMillis},\"points\":[")
        r.points.forEachIndexed { i, p ->
            if (i > 0) w.raw(",")
            w.raw("{\"lat\":"); w.num(p.latitudeDegrees); w.raw(",\"lon\":"); w.num(p.longitudeDegrees); w.optNum("alt", p.altitudeMeters); w.raw("}")
        }
        w.raw("]}")
    }

    class FormatException(message: String) : Exception(message)

    fun read(json: String): FullExportData {
        try {
            val root = JSONObject(json)
            if (root.optString("format") != FORMAT) throw FormatException("not a $FORMAT file")
            val v = root.getInt("version")
            if (v != VERSION) throw FormatException("unsupported export version $v")
            val documents = if (root.has("trainingDocuments")) root.getJSONArray("trainingDocuments").objects().map {
                BackupTrainingDocument(it.getString("owner"), it.getString("kind"), it.getString("id"), it.getString("name"), it.getJSONObject("data").toString())
            } else emptyList()
            return FullExportData(root.getLong("exportedAtMillis"), root.getJSONArray("activities").objects().map(::readActivity),
                root.getJSONArray("routes").objects().map(::readRoute), documents)
        } catch (e: FormatException) { throw e } catch (e: Exception) { throw FormatException("invalid export: ${e.message}") }
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.longOrNull(k: String): Long? = if (isNull(k)) null else getLong(k)
    private fun JSONObject.strOrNull(k: String): String? = if (isNull(k)) null else getString(k)
    private fun JSONObject.dblOrNull(k: String): Double? = if (!has(k) || isNull(k)) null else getDouble(k)

    private fun readActivity(j: JSONObject): ExportedActivity {
        val m = j.getJSONObject("metrics")
        val metrics = ActivityMetrics(m.getLong("elapsedMillis"), m.getLong("movingMillis"), m.getDouble("distanceMeters"), m.getDouble("elevationGainMeters"), m.getDouble("elevationLossMeters"),
            m.getDouble("averageSpeedMps"), m.getDouble("averageMovingSpeedMps"), m.getDouble("maxSpeedMps"), m.getLong("activeMillis"))
        val splits = j.getJSONArray("splits").objects().map { Split(it.getInt("index"), it.getDouble("distanceMeters"), it.getLong("durationMillis"), it.getDouble("averageSpeedMps"), it.getBoolean("complete")) }
        val summary = ActivitySummary(j.getString("id"), ActivityType.parse(j.getString("type")), j.getLong("startedAtMillis"), j.getLong("endedAtMillis"), metrics, splits, j.strOrNull("name"), j.strOrNull("notes"), j.longOrNull("editedAtMillis"),
            if (j.has("sessionRpe") && !j.isNull("sessionRpe")) j.getInt("sessionRpe") else null, j.optBoolean("manual", false))
        val t = j.getJSONObject("timing")
        val timing = ActivityTiming(
            t.getJSONArray("segments").objects().map { RecordingSegment(it.getInt("index"), it.getLong("startedAtMillis"), 0, it.longOrNull("endedAtMillis"), it.longOrNull("activeMillis")) },
            t.getJSONArray("pauses").objects().map { PauseInterval(it.getInt("index"), PauseType.valueOf(it.getString("type")), it.getLong("startedAtMillis"), 0, it.longOrNull("endedAtMillis"), it.longOrNull("durationMillis")) },
            t.getJSONArray("discontinuities").objects().map { Discontinuity(it.getLong("atMillis"), DiscontinuityKind.valueOf(it.getString("kind")), it.getLong("gapMillis"), it.getString("detail")) })
        val provenance = if (j.isNull("provenance")) null else j.getJSONObject("provenance").let { p ->
            val params = p.getJSONObject("parameters")
            CalculationProvenance(p.getString("methodVersion"), params.keys().asSequence().associateWith { params.getString(it) }, p.getString("inputHash"))
        }
        val points = j.getJSONArray("points").objects().map { GeoPoint(it.getLong("t"), it.getDouble("lat"), it.getDouble("lon"), it.dblOrNull("alt"), it.dblOrNull("acc")?.toFloat(), it.dblOrNull("speed")?.toFloat()) }
        val samples = j.getJSONArray("sensorSamples").objects().map { ExportedSensorSample(it.getLong("t"), it.getString("type"), it.getDouble("value"), it.getString("unit"), it.strOrNull("metadata")) }
        val laps = if (j.has("laps")) j.getJSONArray("laps").objects().map { ActivityLap(it.getInt("index"), it.getLong("activeMillis"), it.getDouble("distanceMeters")) } else emptyList()
        return ExportedActivity(RecordedActivity(summary, points, timing, provenance, laps), samples)
    }

    private fun readRoute(j: JSONObject) = SavedRoute(j.getString("id"), j.getString("name"), j.getLong("createdAtMillis"),
        j.getJSONArray("points").objects().map { GeoPoint(0, it.getDouble("lat"), it.getDouble("lon"), it.dblOrNull("alt")) })
}
