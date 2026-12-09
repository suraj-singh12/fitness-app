package com.recoveredfitness.core.sync

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Version of the JSON sync contract described in docs/api/openapi.yaml. Additive changes keep the number; breaking changes bump it. */
const val SYNC_SCHEMA_VERSION = 1

/** Streams carry a fixed unit per kind. Missing readings are JSON null, never 0. */
enum class StreamKind(val unit: String) {
    LATITUDE("deg"), LONGITUDE("deg"), ALTITUDE("m"), HORIZONTAL_ACCURACY("m"), SPEED("m/s"), HEART_RATE("bpm"), POWER("W"), CADENCE("rpm")
}

/** One sensor stream: parallel arrays of epoch-millisecond UTC times and values. [values] entries are null when the sensor gave no reading. */
data class StreamDto(val kind: StreamKind, val tMillis: List<Long>, val values: List<Double?>, val source: String? = null, val unit: String = kind.unit) {
    init {
        require(tMillis.size == values.size) { "times and values must have equal length" }
        require(tMillis.zipWithNext().all { (a, b) -> b > a }) { "stream times must be strictly increasing" }
        require(unit == kind.unit) { "unit ${unit} does not match $kind (${kind.unit})" }
        require(values.all { it == null || it.isFinite() }) { "values must be finite or null" }
    }
}

data class SegmentDto(val index: Int, val startedAtMillis: Long, val endedAtMillis: Long?, val activeMillis: Long?)
data class PauseDto(val index: Int, val type: String, val startedAtMillis: Long, val endedAtMillis: Long?, val durationMillis: Long?)
data class DiscontinuityDto(val atMillis: Long, val kind: String, val gapMillis: Long, val detail: String)
data class TimingDto(val segments: List<SegmentDto> = emptyList(), val pauses: List<PauseDto> = emptyList(), val discontinuities: List<DiscontinuityDto> = emptyList())
data class LapDto(val index: Int, val activeMillis: Long, val distanceMeters: Double)

/** Absent training means a legacy sender. An explicit null RPE in a training object clears the rating. */
data class ActivityTrainingDto(val sessionRpe: Int?, val laps: List<LapDto>? = null) {
    init {
        require(sessionRpe == null || sessionRpe in 1..10)
        require(laps == null || laps.size <= 10_000 && laps.all {
            it.index > 0 && it.activeMillis >= 0 && it.distanceMeters.isFinite() && it.distanceMeters >= 0
        } && laps.zipWithNext().all { (a, b) -> a.index < b.index })
    }
}

data class ProvenanceDto(val methodVersion: String, val parameters: Map<String, String>, val inputHash: String)

data class SummaryDto(
    val elapsedMillis: Long, val movingMillis: Long, val activeMillis: Long,
    val distanceMeters: Double, val elevationGainMeters: Double, val elevationLossMeters: Double
)

/**
 * Canonical activity. Immutable after first upload: type, start/end, timing, streams, provenance (guarded by [contentHash]).
 * Mutable: [name], [notes] (last-writer-wins, see ADR 0008). [streams] is null in metadata-only changes.
 */
data class ActivityDto(
    val id: String,
    val deviceId: String,
    val type: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val zoneOffsetSeconds: Int? = null,
    val name: String? = null,
    val notes: String? = null,
    val editedAtMillis: Long,
    val contentHash: String,
    val summary: SummaryDto? = null,
    val timing: TimingDto = TimingDto(),
    val provenance: ProvenanceDto? = null,
    val streams: List<StreamDto>? = null,
    val training: ActivityTrainingDto? = null
)

/** A client change. [version] is the entity version the client is proposing, [baseVersion] the server version it last saw (0 for creation). */
data class ChangeDto(val id: String, val deviceId: String, val baseVersion: Int, val version: Int, val deleted: Boolean = false, val deletedAtMillis: Long? = null, val activity: ActivityDto? = null)
data class PushRequest(val schemaVersion: Int = SYNC_SCHEMA_VERSION, val deviceId: String, val changes: List<ChangeDto>)

enum class ChangeStatus { ACCEPTED, DUPLICATE, CONFLICT_RESOLVED, REJECTED }
enum class ConflictWinner { CLIENT, SERVER }
data class MetadataDto(val name: String?, val notes: String?, val editedAtMillis: Long, val deviceId: String)
/** Both sides are returned so a client can show what was overwritten. */
data class ConflictDto(val winner: ConflictWinner, val server: MetadataDto, val client: MetadataDto)
data class ChangeResult(val id: String, val status: ChangeStatus, val serverVersion: Int?, val serverRevision: Long?, val reason: String? = null, val conflict: ConflictDto? = null)
data class PushResponse(val schemaVersion: Int = SYNC_SCHEMA_VERSION, val results: List<ChangeResult>)

/** Entry of the change feed. [revision] is a per-user monotonic number assigned by the server. */
data class FeedEntry(val revision: Long, val id: String, val version: Int, val deleted: Boolean, val deletedAtMillis: Long?, val activity: ActivityDto?)
data class ChangesResponse(val schemaVersion: Int = SYNC_SCHEMA_VERSION, val changes: List<FeedEntry>, val nextRevision: Long, val hasMore: Boolean)

object SyncContractJson {
    fun contentHash(a: ActivityDto): String {
        val sb = StringBuilder("v1|${a.type}|${a.startedAtMillis}|${a.endedAtMillis}")
        a.timing.segments.forEach { sb.append("|S${it.index},${it.startedAtMillis},${it.endedAtMillis},${it.activeMillis}") }
        a.timing.pauses.forEach { sb.append("|P${it.index},${it.type},${it.startedAtMillis},${it.endedAtMillis},${it.durationMillis}") }
        a.provenance?.let { sb.append("|M${it.methodVersion},${it.inputHash}") }
        a.streams.orEmpty().sortedBy { it.kind }.forEach { s -> sb.append("|K${s.kind}"); s.tMillis.indices.forEach { sb.append(";${s.tMillis[it]}=${s.values[it]}") } }
        return MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun toJson(r: PushRequest): JSONObject = JSONObject().put("schemaVersion", r.schemaVersion).put("deviceId", r.deviceId).put("changes", JSONArray(r.changes.map(::change)))
    fun toJson(r: PushResponse): JSONObject = JSONObject().put("schemaVersion", r.schemaVersion).put("results", JSONArray(r.results.map(::result)))
    fun toJson(r: ChangesResponse): JSONObject = JSONObject().put("schemaVersion", r.schemaVersion).put("nextRevision", r.nextRevision).put("hasMore", r.hasMore)
        .put("changes", JSONArray(r.changes.map { e ->
            JSONObject().put("revision", e.revision).put("id", e.id).put("version", e.version).put("deleted", e.deleted).putOpt("deletedAtMillis", e.deletedAtMillis).putOpt("activity", e.activity?.let(::activity))
        }))

    fun pushRequest(json: JSONObject): PushRequest {
        val v = json.getInt("schemaVersion"); require(v == SYNC_SCHEMA_VERSION) { "unsupported schemaVersion $v" }
        return PushRequest(v, json.getString("deviceId"), json.getJSONArray("changes").objects().map(::change))
    }
    fun pushResponse(json: JSONObject): PushResponse = PushResponse(json.getInt("schemaVersion"), json.getJSONArray("results").objects().map(::result))
    fun changesResponse(json: JSONObject): ChangesResponse = ChangesResponse(json.getInt("schemaVersion"),
        json.getJSONArray("changes").objects().map { FeedEntry(it.getLong("revision"), it.getString("id"), it.getInt("version"), it.getBoolean("deleted"), it.optLongOrNull("deletedAtMillis"), it.optJSONObject("activity")?.let(::activity)) },
        json.getLong("nextRevision"), json.getBoolean("hasMore"))

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.optLongOrNull(k: String): Long? = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.optStringOrNull(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun change(c: ChangeDto) = JSONObject().put("id", c.id).put("deviceId", c.deviceId).put("baseVersion", c.baseVersion).put("version", c.version).put("deleted", c.deleted)
        .putOpt("deletedAtMillis", c.deletedAtMillis).putOpt("activity", c.activity?.let(::activity))
    private fun change(j: JSONObject) = ChangeDto(j.getString("id"), j.getString("deviceId"), j.getInt("baseVersion"), j.getInt("version"), j.optBoolean("deleted", false), j.optLongOrNull("deletedAtMillis"), j.optJSONObject("activity")?.let(::activity))

    private fun md(m: MetadataDto) = JSONObject().put("name", m.name ?: JSONObject.NULL).put("notes", m.notes ?: JSONObject.NULL).put("editedAtMillis", m.editedAtMillis).put("deviceId", m.deviceId)
    private fun md(j: JSONObject) = MetadataDto(j.optStringOrNull("name"), j.optStringOrNull("notes"), j.getLong("editedAtMillis"), j.getString("deviceId"))
    private fun result(r: ChangeResult) = JSONObject().put("id", r.id).put("status", r.status.name).putOpt("serverVersion", r.serverVersion).putOpt("serverRevision", r.serverRevision).putOpt("reason", r.reason)
        .putOpt("conflict", r.conflict?.let { JSONObject().put("winner", it.winner.name).put("server", md(it.server)).put("client", md(it.client)) })
    private fun result(j: JSONObject) = ChangeResult(j.getString("id"), ChangeStatus.valueOf(j.getString("status")), if (j.has("serverVersion")) j.getInt("serverVersion") else null,
        j.optLongOrNull("serverRevision"), j.optStringOrNull("reason"),
        j.optJSONObject("conflict")?.let { ConflictDto(ConflictWinner.valueOf(it.getString("winner")), md(it.getJSONObject("server")), md(it.getJSONObject("client"))) })

    fun trainingJson(training: ActivityTrainingDto): JSONObject = JSONObject()
        .put("sessionRpe", training.sessionRpe ?: JSONObject.NULL)
        .putOpt("laps", training.laps?.let { laps -> JSONArray(laps.map {
            JSONObject().put("index", it.index).put("activeMillis", it.activeMillis).put("distanceMeters", it.distanceMeters)
        }) })

    fun trainingFromJson(value: JSONObject): ActivityTrainingDto {
        require(value.has("sessionRpe")) { "sessionRpe must be present in training" }
        val rating = value.opt("sessionRpe")
        require(rating == JSONObject.NULL || rating is Number && rating.toDouble() == rating.toInt().toDouble()) { "sessionRpe must be an integer or null" }
        val laps = if (value.has("laps")) value.getJSONArray("laps").objects().map {
            LapDto(it.getInt("index"), it.getLong("activeMillis"), it.getDouble("distanceMeters"))
        } else null
        return ActivityTrainingDto(if (rating is Number) rating.toInt() else null, laps)
    }

    private fun activity(a: ActivityDto): JSONObject {
        val o = JSONObject().put("id", a.id).put("deviceId", a.deviceId).put("type", a.type).put("startedAtMillis", a.startedAtMillis).put("endedAtMillis", a.endedAtMillis)
            .putOpt("zoneOffsetSeconds", a.zoneOffsetSeconds).put("name", a.name ?: JSONObject.NULL).put("notes", a.notes ?: JSONObject.NULL)
            .put("editedAtMillis", a.editedAtMillis).put("contentHash", a.contentHash)
        a.summary?.let { s -> o.put("summary", JSONObject().put("elapsedMillis", s.elapsedMillis).put("movingMillis", s.movingMillis).put("activeMillis", s.activeMillis)
            .put("distanceMeters", s.distanceMeters).put("elevationGainMeters", s.elevationGainMeters).put("elevationLossMeters", s.elevationLossMeters)) }
        o.put("timing", JSONObject()
            .put("segments", JSONArray(a.timing.segments.map { JSONObject().put("index", it.index).put("startedAtMillis", it.startedAtMillis).put("endedAtMillis", it.endedAtMillis ?: JSONObject.NULL).put("activeMillis", it.activeMillis ?: JSONObject.NULL) }))
            .put("pauses", JSONArray(a.timing.pauses.map { JSONObject().put("index", it.index).put("type", it.type).put("startedAtMillis", it.startedAtMillis).put("endedAtMillis", it.endedAtMillis ?: JSONObject.NULL).put("durationMillis", it.durationMillis ?: JSONObject.NULL) }))
            .put("discontinuities", JSONArray(a.timing.discontinuities.map { JSONObject().put("atMillis", it.atMillis).put("kind", it.kind).put("gapMillis", it.gapMillis).put("detail", it.detail) })))
        a.provenance?.let { o.put("provenance", JSONObject().put("methodVersion", it.methodVersion).put("parameters", JSONObject(it.parameters)).put("inputHash", it.inputHash)) }
        a.streams?.let { list -> o.put("streams", JSONArray(list.map { s ->
            JSONObject().put("kind", s.kind.name).put("unit", s.unit).putOpt("source", s.source).put("tMillis", JSONArray(s.tMillis))
                .put("values", JSONArray(s.values.map { it ?: JSONObject.NULL }))
        })) }
        o.putOpt("training", a.training?.let(::trainingJson))
        return o
    }

    private fun activity(j: JSONObject): ActivityDto {
        val t = j.optJSONObject("timing")
        val timing = if (t == null) TimingDto() else TimingDto(
            t.optJSONArray("segments")?.objects().orEmpty().map { SegmentDto(it.getInt("index"), it.getLong("startedAtMillis"), it.optLongOrNull("endedAtMillis"), it.optLongOrNull("activeMillis")) },
            t.optJSONArray("pauses")?.objects().orEmpty().map { PauseDto(it.getInt("index"), it.getString("type"), it.getLong("startedAtMillis"), it.optLongOrNull("endedAtMillis"), it.optLongOrNull("durationMillis")) },
            t.optJSONArray("discontinuities")?.objects().orEmpty().map { DiscontinuityDto(it.getLong("atMillis"), it.getString("kind"), it.getLong("gapMillis"), it.getString("detail")) })
        return ActivityDto(
            j.getString("id"), j.getString("deviceId"), j.getString("type"), j.getLong("startedAtMillis"), j.getLong("endedAtMillis"),
            if (j.has("zoneOffsetSeconds")) j.getInt("zoneOffsetSeconds") else null, j.optStringOrNull("name"), j.optStringOrNull("notes"),
            j.getLong("editedAtMillis"), j.getString("contentHash"),
            j.optJSONObject("summary")?.let { SummaryDto(it.getLong("elapsedMillis"), it.getLong("movingMillis"), it.getLong("activeMillis"), it.getDouble("distanceMeters"), it.getDouble("elevationGainMeters"), it.getDouble("elevationLossMeters")) },
            timing,
            j.optJSONObject("provenance")?.let { p -> ProvenanceDto(p.getString("methodVersion"), p.getJSONObject("parameters").let { o -> o.keys().asSequence().associateWith { k -> o.getString(k) } }, p.getString("inputHash")) },
            j.optJSONArray("streams")?.objects()?.map { s ->
                val tm = s.getJSONArray("tMillis"); val vs = s.getJSONArray("values")
                StreamDto(StreamKind.valueOf(s.getString("kind")), (0 until tm.length()).map { tm.getLong(it) }, (0 until vs.length()).map { if (vs.isNull(it)) null else vs.getDouble(it) }, s.optStringOrNull("source"), s.getString("unit"))
            },
            if (j.has("training")) trainingFromJson(j.getJSONObject("training")) else null
        )
    }
}
