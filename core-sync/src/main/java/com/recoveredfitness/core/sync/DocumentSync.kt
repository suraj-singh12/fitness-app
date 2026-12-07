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
    data class Retry(val reason: String, val retryAfterMillis: Long? = null) : DocResult<Nothing>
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
    fun applyRemoteDelete(kind: String, id: String)
    /** Saves a losing local edit as a new document so it is not lost. Returns the new id, or null when the kind has no copies (profile, goal). */
    fun keepAsConflictCopy(local: LocalDoc): String?
    var cursor: Long
}

data class DocSyncReport(
    val outcome: SyncOutcome = SyncOutcome.OK, val pushed: Int = 0, val deleted: Int = 0, val conflicts: Int = 0, val copies: Int = 0, val pulled: Int = 0,
    val rejected: Int = 0, val notes: List<String> = emptyList(), val detail: String? = null
)

/**
 * Pushes local document changes, then pulls the document feed (docs/api/openapi.yaml, ADR 0014). Writes are conditional on the version the device last saw.
 * When another device changed the same document, the server's version wins and the local edit is kept as a copy (workouts, plans) or reported (goal, profile),
 * so no edit is dropped without a trace. Network failure leaves everything dirty for the next run.
 */
class DocumentSyncEngine(private val store: DocumentSyncStore, private val transport: DocumentTransport, private val pageSize: Int = 100) {
    private var refreshed = false
    private val notes = ArrayList<String>()

    fun runOnce(): DocSyncReport {
        refreshed = false; notes.clear()
        var report = DocSyncReport()
        for (doc in store.dirty()) {
            when (val r = pushOne(doc, report)) {
                is Step.Next -> report = r.report
                is Step.Halt -> return r.report.copy(notes = notes.toList())
            }
        }
        return pull(report).let { it.copy(notes = notes.toList()) }
    }

    private sealed interface Step { data class Next(val report: DocSyncReport) : Step; data class Halt(val report: DocSyncReport) : Step }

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

    private fun halt(report: DocSyncReport, r: DocResult<*>?): Step.Halt = when (r) {
        null, is DocResult.Unauthorized -> Step.Halt(report.copy(outcome = SyncOutcome.AUTH_REQUIRED, detail = "sign in required"))
        is DocResult.Retry -> Step.Halt(report.copy(outcome = SyncOutcome.OFFLINE_RETRY, detail = r.reason))
        is DocResult.Fatal -> Step.Halt(report.copy(outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = r.reason, rejected = report.rejected + 1))
        else -> Step.Halt(report.copy(outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = "unexpected response"))
    }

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
                // The server refuses more documents of this kind. The document stays dirty so it is retried after the user deletes some.
                "quota_exceeded" -> { notes += "${d.kind} \"${d.name}\" was not uploaded: the server's limit for this kind is reached"; Step.Next(report.copy(rejected = report.rejected + 1, outcome = SyncOutcome.FAILED_PERMANENTLY_SOME, detail = "server limit reached for ${d.kind}")) }
                else -> halt(report, DocResult.Fatal("server conflict: ${r.code}"))
            }
            // The document was deleted on the server by another device while this one edited it: the edit wins and the document is created again.
            DocResult.NotFound -> when (val c = authed { transport.createDocument(d.kind, d.id, d.name, d.data) }) {
                is DocResult.Ok -> { store.markSynced(d, c.value); notes += "${d.kind} \"${d.name}\" had been deleted elsewhere and was restored from this device"; Step.Next(report.copy(pushed = report.pushed + 1)) }
                else -> halt(report, c)
            }
            else -> halt(report, r)
        }
    }

    private fun resolveWithServer(d: LocalDoc, report: DocSyncReport): Step {
        val server = when (val g = authed { transport.getDocument(d.kind, d.id) }) {
            is DocResult.Ok -> g.value
            // Nothing there after all (the profile has no server copy yet): the next run creates it.
            DocResult.NotFound -> return Step.Next(report)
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
            val page = (r as? DocResult.Ok)?.value ?: return (halt(report, r) as Step.Halt).report
            for (c in page.changes) {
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
