package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.export.ExportedSensorSample
import com.recoveredfitness.core.export.SensorTypes

/** Result of one transport call. [Unauthorized] means the access token was refused; [Retry] covers connectivity, 429 and 5xx; [Fatal] other 4xx. */
sealed interface TransportResult<out T> {
    data class Ok<T>(val value: T) : TransportResult<T>
    object Unauthorized : TransportResult<Nothing>
    data class Retry(val reason: String, val retryAfterMillis: Long? = null) : TransportResult<Nothing>
    data class Fatal(val reason: String) : TransportResult<Nothing>
}

interface SyncTransport {
    fun push(request: PushRequest): TransportResult<PushResponse>
    fun changes(sinceRevision: Long, limit: Int): TransportResult<ChangesResponse>
    /** Exchanges the stored refresh token for a new session. Returns false when the user has to sign in again. */
    fun refreshSession(): Boolean
}

data class OutboxEntry(val seq: Long, val activityId: String, val change: ChangeDto, val attempts: Int, val nextAttemptAtMillis: Long, val lastError: String?)
data class OutboxCounts(val pending: Int, val failed: Int)

/** Durable queue of changes the server has not yet acknowledged. Implementations must survive process death (the app uses SQLite). */
interface SyncOutbox {
    fun append(change: ChangeDto): Long
    /** Oldest unfinished entry of each activity that is due at [nowMillis], oldest first, at most [limit]. Failed entries are excluded. */
    fun due(nowMillis: Long, limit: Int): List<OutboxEntry>
    fun complete(seq: Long)
    fun reschedule(seq: Long, attempts: Int, nextAttemptAtMillis: Long, error: String)
    fun fail(seq: Long, error: String)
    fun counts(): OutboxCounts
    /** Last version known for an activity, either acknowledged by the server or already queued locally. */
    fun latestVersion(activityId: String): Int?
    fun setLatestVersion(activityId: String, version: Int)
    var pullCursor: Long
}

fun interface RemoteChangeApplier { fun apply(change: FeedEntry) }

enum class SyncOutcome { OK, OFFLINE_RETRY, AUTH_REQUIRED, FAILED_PERMANENTLY_SOME }

data class SyncReport(
    val outcome: SyncOutcome, val accepted: Int = 0, val duplicates: Int = 0, val conflictsResolved: Int = 0, val rejected: Int = 0, val pulled: Int = 0,
    val nextAttemptAtMillis: Long? = null, val detail: String? = null
)

/**
 * Pushes the durable outbox to a sync server and pulls remote changes (docs/api/openapi.yaml, ADR 0008).
 * Network failures never discard data: entries stay queued and are retried with capped exponential backoff.
 * Only a server rejection of a specific change moves it to the failed state, where it stays visible for the user.
 */
class SyncEngine(
    private val outbox: SyncOutbox, private val transport: SyncTransport, private val clock: Clock, private val deviceId: String,
    private val applier: RemoteChangeApplier = RemoteChangeApplier { }, private val batchSize: Int = 20, private val pullPageSize: Int = 100
) {
    fun backoffMillis(attempts: Int): Long = (1L shl (attempts - 1).coerceIn(0, 7)) * 30_000L

    fun enqueueCreate(activity: ActivityDto) { append(activity.id, deleted = false, activity = activity, deletedAt = null) }
    /** Queues a metadata edit. The activity's streams are dropped from the change because edits never carry streams. */
    fun enqueueEdit(activity: ActivityDto) { append(activity.id, deleted = false, activity = activity.copy(streams = null), deletedAt = null) }
    fun enqueueDelete(activityId: String, deletedAtMillis: Long) { append(activityId, deleted = true, activity = null, deletedAt = deletedAtMillis) }

    private fun append(id: String, deleted: Boolean, activity: ActivityDto?, deletedAt: Long?) {
        val base = outbox.latestVersion(id) ?: 0
        outbox.append(ChangeDto(id, deviceId, base, base + 1, deleted, deletedAt, activity))
        outbox.setLatestVersion(id, base + 1)
    }

    fun runOnce(): SyncReport {
        var report = SyncReport(SyncOutcome.OK)
        var refreshed = false
        var rounds = 0
        while (rounds++ < 1000) {
            val entries = outbox.due(clock.nowMillis(), batchSize)
            if (entries.isEmpty()) break
            val before = report
            when (val r = pushBatch(entries, report)) {
                is Step.Continue -> report = r.report
                is Step.Unauthorized -> { if (refreshed || !transport.refreshSession()) return report.copy(outcome = SyncOutcome.AUTH_REQUIRED, detail = "sign in required"); refreshed = true }
                is Step.Stop -> return r.report
            }
            if (report == before && !refreshed) break
        }
        return pull(report, refreshedAlready = refreshed)
    }

    private sealed interface Step {
        data class Continue(val report: SyncReport) : Step
        object Unauthorized : Step
        data class Stop(val report: SyncReport) : Step
    }

    private fun pushBatch(entries: List<OutboxEntry>, start: SyncReport): Step {
        val response = transport.push(PushRequest(deviceId = deviceId, changes = entries.map { it.change }))
        when (response) {
            is TransportResult.Unauthorized -> return Step.Unauthorized
            is TransportResult.Retry -> return Step.Stop(retryAll(entries, response, start))
            is TransportResult.Fatal -> {
                if (entries.size > 1) { // one bad change must not block the others: send them one by one
                    var report = start
                    for (e in entries) when (val r = pushBatch(listOf(e), report)) { is Step.Continue -> report = r.report; else -> return r }
                    return Step.Continue(report)
                }
                outbox.fail(entries[0].seq, response.reason)
                return Step.Continue(start.copy(rejected = start.rejected + 1, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = response.reason))
            }
            is TransportResult.Ok -> {
                var report = start
                val byId = response.value.results.associateBy { it.id }
                for (e in entries) {
                    val res = byId[e.change.id]
                    if (res == null) { outbox.reschedule(e.seq, e.attempts + 1, clock.nowMillis() + backoffMillis(e.attempts + 1), "no result returned"); continue }
                    when (res.status) {
                        ChangeStatus.ACCEPTED -> { outbox.complete(e.seq); res.serverVersion?.let { outbox.setLatestVersion(e.activityId, it) }; report = report.copy(accepted = report.accepted + 1) }
                        ChangeStatus.DUPLICATE -> { outbox.complete(e.seq); res.serverVersion?.let { outbox.setLatestVersion(e.activityId, it) }; report = report.copy(duplicates = report.duplicates + 1) }
                        ChangeStatus.CONFLICT_RESOLVED -> { outbox.complete(e.seq); res.serverVersion?.let { outbox.setLatestVersion(e.activityId, it) }; report = report.copy(conflictsResolved = report.conflictsResolved + 1) }
                        ChangeStatus.REJECTED -> { outbox.fail(e.seq, res.reason ?: "rejected"); report = report.copy(rejected = report.rejected + 1, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = res.reason) }
                    }
                }
                return Step.Continue(report)
            }
        }
    }

    private fun retryAll(entries: List<OutboxEntry>, r: TransportResult.Retry, report: SyncReport): SyncReport {
        val now = clock.nowMillis()
        var earliest = Long.MAX_VALUE
        for (e in entries) {
            val attempts = e.attempts + 1
            val next = now + maxOf(backoffMillis(attempts), r.retryAfterMillis ?: 0)
            earliest = minOf(earliest, next)
            outbox.reschedule(e.seq, attempts, next, r.reason)
        }
        return report.copy(outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = earliest, detail = r.reason)
    }

    private fun pull(start: SyncReport, refreshedAlready: Boolean): SyncReport {
        var report = start
        var refreshed = refreshedAlready
        while (true) {
            when (val r = transport.changes(outbox.pullCursor, pullPageSize)) {
                is TransportResult.Unauthorized -> { if (refreshed || !transport.refreshSession()) return report.copy(outcome = SyncOutcome.AUTH_REQUIRED, detail = "sign in required"); refreshed = true }
                is TransportResult.Retry -> return report.copy(outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = clock.nowMillis() + maxOf(backoffMillis(1), r.retryAfterMillis ?: 0), detail = r.reason)
                is TransportResult.Fatal -> return report.copy(outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = r.reason)
                is TransportResult.Ok -> {
                    val page = r.value
                    page.changes.forEach { applier.apply(it); outbox.setLatestVersion(it.id, maxOf(it.version, outbox.latestVersion(it.id) ?: 0)) }
                    outbox.pullCursor = page.nextRevision
                    report = report.copy(pulled = report.pulled + page.changes.size)
                    if (!page.hasMore) return report
                }
            }
        }
    }
}

/** Builds the canonical sync DTO of a stored activity. Streams keep strictly increasing times by dropping repeated or older timestamps. */
object ActivityDtoMapper {
    fun toDto(activity: RecordedActivity, sensors: List<ExportedSensorSample>, deviceId: String, zoneOffsetSeconds: Int? = null): ActivityDto {
        val s = activity.summary; val m = s.metrics
        fun stream(kind: StreamKind, source: String, items: List<Pair<Long, Double?>>): StreamDto? {
            val t = ArrayList<Long>(); val v = ArrayList<Double?>(); var last = Long.MIN_VALUE
            for ((time, value) in items) if (time > last) { t += time; v += value; last = time }
            return if (t.isEmpty() || v.all { it == null }) null else StreamDto(kind, t, v, source)
        }
        val pts = activity.points
        fun sensor(type: String, kind: StreamKind) = stream(kind, "ble", sensors.filter { it.sensorType == type }.sortedBy { it.timestampMillis }.map { it.timestampMillis to it.value })
        val streams = listOfNotNull(
            stream(StreamKind.LATITUDE, "gps", pts.map { it.timestampMillis to it.latitudeDegrees }), stream(StreamKind.LONGITUDE, "gps", pts.map { it.timestampMillis to it.longitudeDegrees }),
            stream(StreamKind.ALTITUDE, "gps", pts.map { it.timestampMillis to it.altitudeMeters }),
            stream(StreamKind.HORIZONTAL_ACCURACY, "gps", pts.map { it.timestampMillis to it.horizontalAccuracyMeters?.toDouble() }),
            stream(StreamKind.SPEED, "gps", pts.map { it.timestampMillis to it.sensorSpeedMetersPerSecond?.toDouble() }),
            sensor(SensorTypes.HEART_RATE, StreamKind.HEART_RATE), sensor(SensorTypes.POWER, StreamKind.POWER), sensor(SensorTypes.CADENCE, StreamKind.CADENCE)
        )
        val timing = TimingDto(
            activity.timing.segments.map { SegmentDto(it.index, it.startedAtMillis, it.endedAtMillis, it.activeMillis) },
            activity.timing.pauses.map { PauseDto(it.index, it.type.name, it.startedAtMillis, it.endedAtMillis, it.durationMillis) },
            activity.timing.discontinuities.map { DiscontinuityDto(it.atMillis, it.kind.name, it.gapMillis, it.detail) })
        val dto = ActivityDto(s.id, deviceId, s.type.name, s.startedAtMillis, s.endedAtMillis, zoneOffsetSeconds, s.name, s.notes, s.editedAtMillis ?: s.endedAtMillis, "",
            SummaryDto(m.elapsedMillis, m.movingMillis, m.activeMillis, m.distanceMeters, m.elevationGainMeters, m.elevationLossMeters), timing,
            activity.provenance?.let { ProvenanceDto(it.methodVersion, it.parameters, it.inputHash) }, streams)
        return dto.copy(contentHash = SyncContractJson.contentHash(dto))
    }
}
