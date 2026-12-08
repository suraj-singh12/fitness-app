package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.export.ExportedSensorSample
import com.recoveredfitness.core.export.SensorTypes

/** Result of one transport call. [Unauthorized] means the access token was refused; [Retry] covers connectivity, 429 and 5xx; [Fatal] other 4xx. */
sealed interface TransportResult<out T> {
    data class Ok<T>(val value: T) : TransportResult<T>
    object Unauthorized : TransportResult<Nothing>
    data class Retry(val reason: String, val retryAfterMillis: Long? = null, val kind: FailureKind = FailureKind.NETWORK) : TransportResult<Nothing>
    data class Fatal(val reason: String, val kind: FailureKind = FailureKind.VALIDATION) : TransportResult<Nothing>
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
    /** Moves every failed entry back to pending with a fresh retry budget (the user pressed Retry). Returns how many. */
    fun retryFailed(): Int
    /** Earliest next-attempt time among the given entries, or null when none is pending. */
    fun earliestAttempt(seqs: List<Long>): Long?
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
    val nextAttemptAtMillis: Long? = null, val detail: String? = null, val docs: DocSyncReport? = null
)

/**
 * Pushes the durable outbox to a sync server and pulls remote changes (docs/api/openapi.yaml, ADR 0008).
 * Network failures never discard data: entries stay queued and are retried with capped exponential backoff.
 * Only a server rejection of a specific change moves it to the failed state, where it stays visible for the user.
 */
class SyncEngine(
    private val outbox: SyncOutbox, private val transport: SyncTransport, private val clock: Clock, private val deviceId: String,
    private val applier: RemoteChangeApplier = RemoteChangeApplier { }, private val batchSize: Int = 20, private val pullPageSize: Int = 100,
    private val policy: RetryPolicy = RetryPolicy()
) {
    /** Backoff without jitter, capped at 64 minutes. */
    fun backoffMillis(attempts: Int): Long = policy.baseDelayMillis(attempts)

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
                if (response.kind == FailureKind.FORBIDDEN || response.kind == FailureKind.NOT_FOUND) { // maybe a proxy or gateway: a short bounded retry before parking
                    val kept = entries.filter { e ->
                        val attempts = e.attempts + 1
                        if (policy.refusalExhausted(attempts)) { outbox.fail(e.seq, "[${response.kind}] gave up after $attempts attempts: ${response.reason}"); false }
                        else { outbox.reschedule(e.seq, attempts, clock.nowMillis() + policy.delayMillis(attempts), "[${response.kind}] ${response.reason}"); true }
                    }
                    return Step.Stop(if (kept.isNotEmpty()) start.copy(outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = outbox.earliestAttempt(kept.map { it.seq }), detail = "[${response.kind}] ${response.reason}")
                        else start.copy(rejected = start.rejected + entries.size, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = "[${response.kind}] ${response.reason}"))
                }
                if (response.kind.requestLevel) { // refused as a whole (conflict): splitting would only repeat the refusal
                    entries.forEach { outbox.fail(it.seq, "[${response.kind}] ${response.reason}") }
                    return Step.Stop(start.copy(rejected = start.rejected + entries.size, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = "[${response.kind}] ${response.reason}"))
                }
                if (entries.size > 1) { // one bad change must not block the others: send them one by one
                    var report = start
                    for (e in entries) when (val r = pushBatch(listOf(e), report)) { is Step.Continue -> report = r.report; else -> return r }
                    return Step.Continue(report)
                }
                outbox.fail(entries[0].seq, "[${response.kind}] ${response.reason}")
                return Step.Continue(start.copy(rejected = start.rejected + 1, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = response.reason))
            }
            is TransportResult.Ok -> {
                var report = start
                val byId = response.value.results.associateBy { it.id }
                for (e in entries) {
                    val res = byId[e.change.id]
                    if (res == null) { retryOrFail(e, "no result returned", null, FailureKind.SERVER); continue }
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

    /** Reschedules one entry, or moves it to the terminal failed state when its retry budget is spent. Returns true when it was rescheduled. */
    private fun retryOrFail(e: OutboxEntry, reason: String, retryAfterMillis: Long?, kind: FailureKind): Boolean {
        val attempts = e.attempts + 1
        if (policy.exhausted(attempts)) { outbox.fail(e.seq, "[$kind] gave up after $attempts attempts: $reason"); return false }
        outbox.reschedule(e.seq, attempts, clock.nowMillis() + policy.delayMillis(attempts, retryAfterMillis), "[$kind] $reason")
        return true
    }

    private fun retryAll(entries: List<OutboxEntry>, r: TransportResult.Retry, report: SyncReport): SyncReport {
        val kept = entries.filter { retryOrFail(it, r.reason, r.retryAfterMillis, r.kind) }
        val next = outbox.earliestAttempt(kept.map { it.seq })
        return if (kept.isNotEmpty()) report.copy(outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = next, detail = r.reason)
        else report.copy(outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, rejected = report.rejected + entries.size, detail = "retry budget spent: ${r.reason}")
    }

    private fun pull(start: SyncReport, refreshedAlready: Boolean): SyncReport {
        var report = start
        var refreshed = refreshedAlready
        while (true) {
            when (val r = transport.changes(outbox.pullCursor, pullPageSize)) {
                is TransportResult.Unauthorized -> { if (refreshed || !transport.refreshSession()) return report.copy(outcome = SyncOutcome.AUTH_REQUIRED, detail = "sign in required"); refreshed = true }
                is TransportResult.Retry -> return report.copy(outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = clock.nowMillis() + policy.delayMillis(1, r.retryAfterMillis), detail = r.reason)
                is TransportResult.Fatal -> return report.copy(outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = "[${r.kind}] ${r.reason}")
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

    /** An activity entered by hand has no position streams. It is rebuilt from its summary, and only when its provenance says it was manual. */
    private fun manualFromDto(dto: ActivityDto): Pair<RecordedActivity, List<ExportedSensorSample>>? {
        if (dto.provenance?.methodVersion?.startsWith("manual-entry/") != true) return null
        val sum = dto.summary ?: return null
        val elapsed = dto.endedAtMillis - dto.startedAtMillis
        val speed = if (sum.movingMillis > 0) sum.distanceMeters / (sum.movingMillis / 1000.0) else 0.0
        val metrics = com.recoveredfitness.core.domain.ActivityMetrics(elapsed, sum.movingMillis, sum.distanceMeters, sum.elevationGainMeters, sum.elevationLossMeters, speed, speed, speed, sum.activeMillis)
        val type = com.recoveredfitness.core.domain.ActivityType.parse(dto.type)
        val summary = com.recoveredfitness.core.domain.ActivitySummary(dto.id, type, dto.startedAtMillis, dto.endedAtMillis, metrics, emptyList(), dto.name, dto.notes, dto.editedAtMillis, manual = true)
        return RecordedActivity(summary, emptyList(), provenance = dto.provenance?.let { com.recoveredfitness.core.domain.CalculationProvenance(it.methodVersion, it.parameters, it.inputHash) }) to emptyList()
    }

    /**
     * Rebuilds a stored activity from a canonical DTO that carries streams. Splits are not part of the contract and come back empty;
     * average speeds are derived from the summary. Returns null when the DTO has no position streams.
     */
    fun fromDto(dto: ActivityDto): Pair<RecordedActivity, List<ExportedSensorSample>>? {
        val streams = dto.streams ?: return null
        val lat = streams.firstOrNull { it.kind == StreamKind.LATITUDE } ?: return manualFromDto(dto)
        val lon = streams.firstOrNull { it.kind == StreamKind.LONGITUDE } ?: return manualFromDto(dto)
        fun byTime(kind: StreamKind): Map<Long, Double?> = streams.firstOrNull { it.kind == kind }?.let { st -> st.tMillis.indices.associate { st.tMillis[it] to st.values[it] } }.orEmpty()
        val lonAt = byTime(StreamKind.LONGITUDE); val alt = byTime(StreamKind.ALTITUDE); val acc = byTime(StreamKind.HORIZONTAL_ACCURACY); val spd = byTime(StreamKind.SPEED)
        val points = lat.tMillis.indices.mapNotNull { i ->
            val t = lat.tMillis[i]; val la = lat.values[i]; val lo = lonAt[t]
            if (la == null || lo == null) null else com.recoveredfitness.core.domain.GeoPoint(t, la, lo, alt[t], acc[t]?.toFloat(), spd[t]?.toFloat())
        }
        val sum = dto.summary
        val elapsed = sum?.elapsedMillis ?: (dto.endedAtMillis - dto.startedAtMillis)
        val distance = sum?.distanceMeters ?: 0.0
        fun rate(millis: Long) = if (millis > 0) distance / (millis / 1000.0) else 0.0
        val metrics = com.recoveredfitness.core.domain.ActivityMetrics(elapsed, sum?.movingMillis ?: elapsed, distance, sum?.elevationGainMeters ?: 0.0, sum?.elevationLossMeters ?: 0.0,
            rate(elapsed), rate(sum?.movingMillis ?: elapsed), spd.values.filterNotNull().maxOrNull() ?: 0.0, sum?.activeMillis ?: elapsed)
        val type = runCatching { com.recoveredfitness.core.domain.ActivityType.valueOf(dto.type) }.getOrDefault(com.recoveredfitness.core.domain.ActivityType.OTHER)
        val timing = com.recoveredfitness.core.domain.ActivityTiming(
            dto.timing.segments.map { com.recoveredfitness.core.domain.RecordingSegment(it.index, it.startedAtMillis, 0, it.endedAtMillis, it.activeMillis) },
            dto.timing.pauses.map { com.recoveredfitness.core.domain.PauseInterval(it.index, runCatching { com.recoveredfitness.core.domain.PauseType.valueOf(it.type) }.getOrDefault(com.recoveredfitness.core.domain.PauseType.SYSTEM), it.startedAtMillis, 0, it.endedAtMillis, it.durationMillis) },
            dto.timing.discontinuities.map { com.recoveredfitness.core.domain.Discontinuity(it.atMillis, runCatching { com.recoveredfitness.core.domain.DiscontinuityKind.valueOf(it.kind) }.getOrDefault(com.recoveredfitness.core.domain.DiscontinuityKind.PROCESS_RESTART), it.gapMillis, it.detail) })
        val summary = ActivitySummaryFactory.create(dto, type, metrics)
        fun sensors(kind: StreamKind, type: String, unit: String) = streams.firstOrNull { it.kind == kind }?.let { st ->
            st.tMillis.indices.mapNotNull { i -> st.values[i]?.let { ExportedSensorSample(st.tMillis[i], type, it, unit) } }
        }.orEmpty()
        val samples = sensors(StreamKind.HEART_RATE, SensorTypes.HEART_RATE, "bpm") + sensors(StreamKind.CADENCE, SensorTypes.CADENCE, "rpm") + sensors(StreamKind.POWER, SensorTypes.POWER, "W")
        return RecordedActivity(summary, points, timing, dto.provenance?.let { com.recoveredfitness.core.domain.CalculationProvenance(it.methodVersion, it.parameters, it.inputHash) }) to samples
    }
}

private object ActivitySummaryFactory {
    fun create(dto: ActivityDto, type: com.recoveredfitness.core.domain.ActivityType, metrics: com.recoveredfitness.core.domain.ActivityMetrics) =
        com.recoveredfitness.core.domain.ActivitySummary(dto.id, type, dto.startedAtMillis, dto.endedAtMillis, metrics, emptyList(), dto.name, dto.notes, dto.editedAtMillis)
}
