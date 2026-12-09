package com.recoveredfitness.core.sync

/** Goal, workout and plan documents and the athlete profile travel through their own change feed (ADR 0014). Profile uses kind [PROFILE] and id [PROFILE]. */
object DocKinds {
    const val WORKOUT = "workout"; const val PLAN = "plan"; const val GOAL = "goal"; const val PROFILE = "profile"
    val ALL = listOf(WORKOUT, PLAN, GOAL, PROFILE)
}

data class DocChange(val revision: Long, val kind: String, val id: String, val version: Int, val deleted: Boolean, val name: String?, val data: String?)
data class DocChangesPage(val changes: List<DocChange>, val nextRevision: Long, val hasMore: Boolean)
data class RemoteDoc(val version: Int, val name: String, val data: String)

/** Result of a document call. [Conflict] carries the server's error code (`version_conflict`, `exists`, `quota_exceeded`). */
sealed interface DocResult<out T> {
    data class Ok<T>(val value: T) : DocResult<T>
    data class Conflict(val code: String) : DocResult<Nothing>
    object NotFound : DocResult<Nothing>
    object Unauthorized : DocResult<Nothing>
    data class Retry(val reason: String, val retryAfterMillis: Long? = null, val kind: FailureKind = FailureKind.NETWORK) : DocResult<Nothing>
    data class Fatal(val reason: String) : DocResult<Nothing>
}

interface DocumentTransport {
    fun documentChanges(since: Long, limit: Int): DocResult<DocChangesPage>
    fun getDocument(kind: String, id: String): DocResult<RemoteDoc>
    /** Creates a document with a client chosen id. Returns the server version. For the profile this is a write conditional on "no profile yet". */
    fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int>
    fun updateDocument(kind: String, id: String, name: String, data: String, ifVersion: Int): DocResult<Int>
    fun deleteDocument(kind: String, id: String): DocResult<Unit>
    fun refreshSession(): Boolean
}

/** A document as the device holds it. [version] is the last server version seen, 0 when the server has never accepted it. */
data class LocalDoc(val kind: String, val id: String, val name: String, val data: String, val version: Int, val deleted: Boolean)

data class DocumentRetry(val attempts: Int, val nextAttemptAtMillis: Long, val reason: String, val failed: Boolean)

interface DocumentRetries {
    fun get(document: LocalDoc): DocumentRetry?
    fun save(document: LocalDoc, state: DocumentRetry)
    fun clear(document: LocalDoc)
}

private class InMemoryDocumentRetries : DocumentRetries {
    private val entries = mutableMapOf<LocalDoc, DocumentRetry>()
    override fun get(document: LocalDoc) = entries[document]
    override fun save(document: LocalDoc, state: DocumentRetry) { entries[document] = state }
    override fun clear(document: LocalDoc) { entries.remove(document) }
}

/** What the document sync needs from local storage. Implementations must make each call atomic and durable. */
interface DocumentSyncStore {
    /** Documents with local changes the server has not accepted, tombstones included, oldest first. */
    fun dirty(): List<LocalDoc>
    fun isDirty(kind: String, id: String): Boolean
    fun version(kind: String, id: String): Int?
    /**
     * The server accepted [sent] at [version]. The version is always recorded, but the document only becomes clean when it still holds exactly what was sent:
     * an edit made while the request was in flight keeps it dirty, so it is pushed next time and never lost. A tombstone that was accepted is removed.
     */
    fun markSynced(sent: LocalDoc, version: Int)
    /** Replaces the local document with the server's and marks it clean. Returns false when this device does not keep that document (an unknown goal). */
    fun applyRemote(kind: String, id: String, name: String, data: String, version: Int): Boolean
    fun recordRemoteDeletion(kind: String, id: String, version: Int) {}
    fun applyRemoteDelete(kind: String, id: String)
    /** Saves a losing local edit as a new document so it is not lost. Returns the new id, or null when the kind has no copies (profile, goal). */
    fun keepAsConflictCopy(local: LocalDoc): String?
    var cursor: Long
}

data class DocSyncReport(
    val outcome: SyncOutcome = SyncOutcome.OK, val pushed: Int = 0, val deleted: Int = 0, val conflicts: Int = 0, val copies: Int = 0, val pulled: Int = 0,
    val rejected: Int = 0, val notes: List<String> = emptyList(), val detail: String? = null, val nextAttemptAtMillis: Long? = null
)

/**
 * Pushes local document changes, then pulls the document feed (docs/api/openapi.yaml, ADR 0014). Writes are conditional on the version the device last saw.
 * When another device changed the same document, the server's version wins and the local edit is kept as a copy (workouts, plans) or reported (goal, profile),
 * so no edit is dropped without a trace. Network failure leaves everything dirty for the next run.
 */
class DocumentSyncEngine(
    private val store: DocumentSyncStore,
    private val transport: DocumentTransport,
    private val pageSize: Int = 100,
    private val retries: DocumentRetries = InMemoryDocumentRetries(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val policy: RetryPolicy = RetryPolicy()
) {
    private var refreshed = false
    private val notes = ArrayList<String>()

    fun runOnce(): DocSyncReport {
        refreshed = false; notes.clear()
        var report = DocSyncReport()
        for (doc in store.dirty()) {
            val previous = retries.get(doc)
            if (previous != null) {
                if (previous.failed) {
                    report = reject(report, previous.reason)
                    continue
                }
                if (previous.nextAttemptAtMillis > nowMillis()) {
                    report = waitUntil(report, previous.nextAttemptAtMillis, previous.reason)
                    continue
                }
            }
            when (val step = pushOne(doc, report)) {
                is Step.Next -> {
                    retries.clear(doc)
                    report = step.report
                }
                is Step.Halt -> when (val failure = step.failure) {
                    null, DocResult.Unauthorized -> return step.report.copy(notes = notes.toList())
                    is DocResult.Retry -> {
                        val attempts = (previous?.attempts ?: 0) + 1
                        val terminal = if (failure.kind == FailureKind.FORBIDDEN || failure.kind == FailureKind.NOT_FOUND)
                            policy.refusalExhausted(attempts) else policy.exhausted(attempts)
                        val due = if (terminal) 0 else nowMillis() + policy.delayMillis(attempts, failure.retryAfterMillis)
                        val reason = "[${failure.kind}] ${failure.reason}"
                        retries.save(doc, DocumentRetry(attempts, due, reason, terminal))
                        if (terminal) report = reject(report, reason)
                        else return waitUntil(report, due, reason).copy(notes = notes.toList())
                    }
                    else -> {
                        val reason = step.report.detail ?: "unexpected document response"
                        retries.save(doc, DocumentRetry((previous?.attempts ?: 0) + 1, 0, reason, true))
                        report = reject(report, reason)
                    }
                }
            }
        }
        if (report.nextAttemptAtMillis != null) return report.copy(notes = notes.toList())
        return pull(report).copy(notes = notes.toList())
    }

    private sealed interface Step {
        data class Next(val report: DocSyncReport) : Step
        data class Halt(val report: DocSyncReport, val failure: DocResult<*>?) : Step
    }

    private fun reject(report: DocSyncReport, reason: String) = report.copy(
        outcome = if (report.nextAttemptAtMillis == null) SyncOutcome.FAILED_PERMANENTLY_SOME else SyncOutcome.OFFLINE_RETRY,
        rejected = report.rejected + 1, detail = reason
    )

    private fun waitUntil(report: DocSyncReport, due: Long, reason: String) = report.copy(
        outcome = SyncOutcome.OFFLINE_RETRY, nextAttemptAtMillis = minOf(report.nextAttemptAtMillis ?: due, due), detail = reason
    )

    /** Runs [call], refreshing the session once on 401. Returns null when the user has to sign in again. */
    private fun <T> authed(call: () -> DocResult<T>): DocResult<T>? {
        var r = call()
        if (r is DocResult.Unauthorized) {
            if (refreshed || !transport.refreshSession()) return null
            refreshed = true; r = call()
            if (r is DocResult.Unauthorized) return null
        }
        return r
    }

    private fun halt(report: DocSyncReport, result: DocResult<*>?): Step.Halt = Step.Halt(
        when (result) {
            null, DocResult.Unauthorized -> report.copy(outcome = SyncOutcome.AUTH_REQUIRED, detail = "sign in required")
            is DocResult.Retry -> waitUntil(report, nowMillis() + policy.delayMillis(1, result.retryAfterMillis), result.reason)
            is DocResult.Fatal -> reject(report, result.reason)
            else -> reject(report, "unexpected document response")
        },
        result
    )

    private fun pushOne(d: LocalDoc, report: DocSyncReport): Step {
        if (d.deleted) {
            val r = authed { transport.deleteDocument(d.kind, d.id) }
            return when (r) {
                is DocResult.Ok, DocResult.NotFound -> { store.markSynced(d, 0); Step.Next(report.copy(deleted = report.deleted + 1)) }
                else -> halt(report, r)
            }
        }
        val r = if (d.version == 0) authed { transport.createDocument(d.kind, d.id, d.name, d.data) } else authed { transport.updateDocument(d.kind, d.id, d.name, d.data, d.version) }
        return when (r) {
            is DocResult.Ok -> { store.markSynced(d, r.value); Step.Next(report.copy(pushed = report.pushed + 1)) }
            is DocResult.Conflict -> when (r.code) {
                "version_conflict", "exists" -> resolveWithServer(d, report)
                // Keep the document dirty and park it until the user frees space and requests a retry.
                "quota_exceeded" -> { notes += "${d.kind} \"${d.name}\" was not uploaded: the server's limit for this kind is reached"; halt(report, DocResult.Fatal("server limit reached for ${d.kind}")) }
                else -> halt(report, DocResult.Fatal("server conflict: ${r.code}"))
            }
            DocResult.NotFound -> halt(report, DocResult.Fatal("server document was deleted; local changes were kept"))
            else -> halt(report, r)
        }
    }

    private fun resolveWithServer(d: LocalDoc, report: DocSyncReport): Step {
        val server = when (val g = authed { transport.getDocument(d.kind, d.id) }) {
            is DocResult.Ok -> g.value
            // Nothing there after all (the profile has no server copy yet): the next run creates it.
            DocResult.NotFound -> return halt(report, DocResult.Retry("document changed during reconciliation", kind = FailureKind.SERVER))
            else -> return halt(report, g)
        }
        if (server.name == d.name && sameJson(server.data, d.data)) { store.markSynced(d, server.version); return Step.Next(report) }
        val copy = store.keepAsConflictCopy(d)
        store.applyRemote(d.kind, d.id, server.name, server.data, server.version)
        notes += when {
            copy != null -> "${d.kind} \"${d.name}\" was changed on another device too. The other version was kept and this device's edit was saved as a copy."
            else -> "${d.kind} \"${d.name}\" was changed on another device too. The other version was kept. This device's version was: ${d.data}"
        }
        return Step.Next(report.copy(conflicts = report.conflicts + 1, copies = report.copies + if (copy != null) 1 else 0))
    }

    private fun pull(start: DocSyncReport): DocSyncReport {
        var report = start
        var rounds = 0
        while (rounds++ < 10_000) {
            val r = authed { transport.documentChanges(store.cursor, pageSize) }
            val page = (r as? DocResult.Ok)?.value ?: return halt(report, r).report.copy(nextAttemptAtMillis = null)
            for (c in page.changes) {
                if (c.deleted) store.recordRemoteDeletion(c.kind, c.id, c.version)
                if (store.isDirty(c.kind, c.id)) continue // handled when this device's edit is pushed
                val applied = when {
                    c.deleted -> { if (store.version(c.kind, c.id) != null) { store.applyRemoteDelete(c.kind, c.id); true } else false }
                    store.version(c.kind, c.id) == c.version -> false // an echo of our own write
                    else -> store.applyRemote(c.kind, c.id, c.name ?: "", c.data ?: "{}", c.version)
                }
                if (applied) report = report.copy(pulled = report.pulled + 1)
            }
            store.cursor = page.nextRevision
            if (!page.hasMore) break
        }
        return report
    }

    private fun sameJson(a: String, b: String): Boolean = try { canonical(org.json.JSONObject(a)) == canonical(org.json.JSONObject(b)) } catch (e: org.json.JSONException) { a == b }

    private fun canonical(v: Any?): String = when (v) {
        is org.json.JSONObject -> v.keySet().sorted().joinToString(",", "{", "}") { "\"$it\":" + canonical(v.get(it)) }
        is org.json.JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.get(it)) }
        is Number -> java.math.BigDecimal(v.toString()).stripTrailingZeros().toPlainString()
        else -> org.json.JSONObject.quote(v?.toString() ?: "null")
    }
}
