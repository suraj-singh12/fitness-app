package com.recoveredfitness.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryDocStore : DocumentSyncStore {
    data class Row(var name: String, var data: String, var version: Int, var deleted: Boolean = false, var dirty: Boolean = true)
    val rows = LinkedHashMap<Pair<String, String>, Row>()
    override var cursor = 0L
    var copySeq = 0
    fun put(kind: String, id: String, name: String, data: String = "{}", version: Int = 0, dirty: Boolean = true) { rows[kind to id] = Row(name, data, version, false, dirty) }
    override fun dirty() = rows.filter { it.value.dirty }.map { (k, r) -> LocalDoc(k.first, k.second, r.name, r.data, r.version, r.deleted) }
    override fun isDirty(kind: String, id: String) = rows[kind to id]?.dirty == true
    override fun version(kind: String, id: String) = rows[kind to id]?.version
    var editDuringPush: ((LocalDoc) -> Unit)? = null
    override fun markSynced(sent: LocalDoc, version: Int) {
        editDuringPush?.invoke(sent)
        val r = rows[sent.kind to sent.id] ?: return
        if (sent.deleted) { if (r.deleted) rows.remove(sent.kind to sent.id); return }
        if (r.deleted) return
        r.version = version
        r.dirty = !(r.name == sent.name && r.data == sent.data)
    }
    override fun applyRemote(kind: String, id: String, name: String, data: String, version: Int): Boolean { rows[kind to id] = Row(name, data, version, false, false); return true }
    override fun applyRemoteDelete(kind: String, id: String) { rows.remove(kind to id) }
    override fun keepAsConflictCopy(local: LocalDoc): String? {
        if (local.kind == DocKinds.PROFILE || local.kind == DocKinds.GOAL) return null
        val id = "copy-${++copySeq}"; rows[local.kind to id] = Row(local.name + " (this device)", local.data, 0); return id
    }
}

/** A scripted server: documents with versions and a revision feed, with switches for failures. */
class FakeDocServer : DocumentTransport {
    data class Doc(var name: String, var data: String, var version: Int, var deleted: Boolean, var revision: Long)
    val docs = LinkedHashMap<Pair<String, String>, Doc>()
    var revision = 0L
    var failNext: DocResult<Nothing>? = null
    var unauthorizedUntilRefresh = false
    var refreshOk = true
    var quota: Int? = null
    var calls = 0
    private fun <T> gate(): DocResult<T>? { calls++; if (unauthorizedUntilRefresh) return DocResult.Unauthorized; failNext?.let { failNext = null; return it }; return null }
    override fun refreshSession(): Boolean { if (refreshOk) unauthorizedUntilRefresh = false; return refreshOk }
    override fun documentChanges(since: Long, limit: Int): DocResult<DocChangesPage> {
        gate<DocChangesPage>()?.let { return it }
        val all = docs.entries.filter { it.value.revision > since }.sortedBy { it.value.revision }
        val page = all.take(limit)
        return DocResult.Ok(DocChangesPage(page.map { (k, d) -> DocChange(d.revision, k.first, k.second, d.version, d.deleted, if (d.deleted) null else d.name, if (d.deleted) null else d.data) }, page.lastOrNull()?.value?.revision ?: since, all.size > limit))
    }
    override fun getDocument(kind: String, id: String): DocResult<RemoteDoc> { gate<RemoteDoc>()?.let { return it }; val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound; return DocResult.Ok(RemoteDoc(d.version, d.name, d.data)) }
    override fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int> {
        gate<Int>()?.let { return it }
        val existing = docs[kind to id]
        if (existing != null && !existing.deleted) return DocResult.Conflict("exists")
        if (quota != null && docs.count { it.key.first == kind && !it.value.deleted } >= quota!!) return DocResult.Conflict("quota_exceeded")
        val v = (existing?.version ?: 0) + 1
        docs[kind to id] = Doc(name, data, v, false, ++revision); return DocResult.Ok(v)
    }
    override fun updateDocument(kind: String, id: String, name: String, data: String, ifVersion: Int): DocResult<Int> {
        gate<Int>()?.let { return it }
        val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound
        if (d.version != ifVersion) return DocResult.Conflict("version_conflict")
        d.name = name; d.data = data; d.version++; d.revision = ++revision; return DocResult.Ok(d.version)
    }
    override fun deleteDocument(kind: String, id: String): DocResult<Unit> {
        gate<Unit>()?.let { return it }
        val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound
        d.deleted = true; d.version++; d.revision = ++revision; return DocResult.Ok(Unit)
    }
}

class DocumentSyncEngineTest {
    private val server = FakeDocServer()
    private val store = MemoryDocStore()
    private fun run() = DocumentSyncEngine(store, server).runOnce()

    @Test fun `a new local document is created on the server and becomes clean at the server version`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills", """{"sport":"RUN"}""")
        val r = run()
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(1, r.pushed)
        assertEquals(1, store.rows[DocKinds.WORKOUT to "w1"]!!.version); assertFalse(store.rows[DocKinds.WORKOUT to "w1"]!!.dirty)
        assertEquals(0, run().pushed); assertEquals(0, run().pulled)
    }

    @Test fun `an edit is sent conditionally on the known version`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills"); run()
        store.rows[DocKinds.WORKOUT to "w1"]!!.apply { name = "Hills 2"; dirty = true }
        assertEquals(1, run().pushed)
        assertEquals(2, server.docs[DocKinds.WORKOUT to "w1"]!!.version); assertEquals("Hills 2", server.docs[DocKinds.WORKOUT to "w1"]!!.name)
    }

    @Test fun `remote documents and deletions are applied on pull and the cursor advances`() {
        server.createDocument(DocKinds.PLAN, "p1", "Base", "{}"); server.createDocument(DocKinds.GOAL, "g1", "Weekly", """{"targetValue":30000}""")
        val r = run()
        assertEquals(2, r.pulled); assertEquals(setOf(DocKinds.PLAN to "p1", DocKinds.GOAL to "g1"), store.rows.keys); assertEquals(server.revision, store.cursor)
        server.deleteDocument(DocKinds.PLAN, "p1")
        assertEquals(1, run().pulled); assertNull(store.rows[DocKinds.PLAN to "p1"])
        assertEquals("a tombstone for something never held is not counted", 0, run().pulled)
    }

    @Test fun `a deletion is pushed and then forgotten`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills"); run()
        store.rows[DocKinds.WORKOUT to "w1"]!!.apply { deleted = true; dirty = true }
        val r = run()
        assertEquals(1, r.deleted); assertNull(store.rows[DocKinds.WORKOUT to "w1"]); assertTrue(server.docs[DocKinds.WORKOUT to "w1"]!!.deleted)
        // already gone on the server is also fine
        store.put(DocKinds.WORKOUT, "w2", "X", version = 4, dirty = true); store.rows[DocKinds.WORKOUT to "w2"]!!.deleted = true
        assertEquals(1, run().deleted); assertNull(store.rows[DocKinds.WORKOUT to "w2"])
    }

    @Test fun `when both devices edited, the server version wins and this device's edit is kept as a copy`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills", """{"a":1}"""); run()
        server.updateDocument(DocKinds.WORKOUT, "w1", "Hills from B", """{"a":2}""", 1)
        store.rows[DocKinds.WORKOUT to "w1"]!!.apply { name = "Hills from A"; data = """{"a":3}"""; dirty = true }
        val r = run()
        assertEquals(1, r.conflicts); assertEquals(1, r.copies)
        assertEquals("Hills from B", store.rows[DocKinds.WORKOUT to "w1"]!!.name); assertEquals(2, store.rows[DocKinds.WORKOUT to "w1"]!!.version)
        val copy = store.rows.entries.first { it.key.second.startsWith("copy-") }
        assertEquals("""{"a":3}""", copy.value.data); assertTrue(r.notes.single().contains("saved as a copy"))
        // the copy is uploaded on the next run as its own document
        assertEquals(1, run().pushed); assertEquals(2, server.docs.keys.count { it.first == DocKinds.WORKOUT })
    }

    @Test fun `an edit at version 0 of a document the server already holds, as after sign out and the same account signing in again, becomes a copy and loses nothing`() {
        server.createDocument(DocKinds.WORKOUT, "w1", "Hills", """{"a":1}""") // the server copy at version 1, which the device forgot (version reset to 0)
        server.updateDocument(DocKinds.WORKOUT, "w1", "Hills v2", """{"a":2}""", 1)
        store.put(DocKinds.WORKOUT, "w1", "Hills edited offline", """{"a":3}""", version = 0)
        val r = run()
        assertEquals(1, r.conflicts); assertEquals(1, r.copies)
        assertEquals("Hills v2", store.rows[DocKinds.WORKOUT to "w1"]!!.name); assertEquals(2, store.rows[DocKinds.WORKOUT to "w1"]!!.version)
        assertEquals("""{"a":3}""", store.rows.entries.first { it.key.second.startsWith("copy-") }.value.data)
        assertEquals(1, run().pushed); assertEquals(2, server.docs.keys.count { it.first == DocKinds.WORKOUT }) // one server document, one copy: no duplicate and no lost edit
    }

    @Test fun `identical content on both sides is not a conflict`() {
        store.put(DocKinds.GOAL, "g1", "Weekly", """{"targetValue":30000.0,"period":"weekly"}""")
        server.createDocument(DocKinds.GOAL, "g1", "Weekly", """{"period":"weekly","targetValue":30000}""")
        val r = run()
        assertEquals(0, r.conflicts); assertEquals(1, store.rows[DocKinds.GOAL to "g1"]!!.version); assertFalse(store.rows[DocKinds.GOAL to "g1"]!!.dirty)
    }

    @Test fun `a goal or profile conflict keeps the server value and reports the lost one`() {
        store.put(DocKinds.PROFILE, "profile", "Profile", """{"maxHeartRate":190}""")
        server.createDocument(DocKinds.PROFILE, "profile", "Profile", """{"maxHeartRate":185}""")
        val r = run()
        assertEquals(1, r.conflicts); assertEquals(0, r.copies)
        assertEquals("""{"maxHeartRate":185}""", store.rows[DocKinds.PROFILE to "profile"]!!.data)
        assertTrue(r.notes.single().contains("""{"maxHeartRate":190}"""))
    }

    @Test fun `an edit of a document deleted on another device is kept for explicit recovery`() {
        store.put(DocKinds.PLAN, "p1", "Base"); run()
        server.deleteDocument(DocKinds.PLAN, "p1")
        store.rows[DocKinds.PLAN to "p1"]!!.apply { name = "Base edited"; dirty = true }
        val r = run()
        assertEquals(0, r.pushed)
        assertTrue(server.docs[DocKinds.PLAN to "p1"]!!.deleted)
        assertTrue(store.isDirty(DocKinds.PLAN, "p1"))
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, r.outcome)
    }

    @Test fun `a dirty local document is not overwritten by pull`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills"); run()
        server.updateDocument(DocKinds.WORKOUT, "w1", "Remote", "{}", 1)
        store.rows[DocKinds.WORKOUT to "w1"]!!.apply { name = "Local"; dirty = true }
        server.failNext = DocResult.Retry("offline")
        val r = run() // push fails, so the pull never runs
        assertEquals(SyncOutcome.OFFLINE_RETRY, r.outcome); assertEquals("Local", store.rows[DocKinds.WORKOUT to "w1"]!!.name); assertTrue(store.rows[DocKinds.WORKOUT to "w1"]!!.dirty)
    }

    @Test fun `network failure stops the run, keeps everything dirty and loses nothing`() {
        store.put(DocKinds.WORKOUT, "w1", "A"); store.put(DocKinds.WORKOUT, "w2", "B")
        server.failNext = DocResult.Retry("network unavailable")
        val r = run()
        assertEquals(SyncOutcome.OFFLINE_RETRY, r.outcome); assertEquals(2, store.dirty().size); assertEquals(0L, store.cursor)
        assertEquals(2, run().pushed)
    }

    @Test fun `an expired session is refreshed once and a failed refresh asks for sign in`() {
        store.put(DocKinds.WORKOUT, "w1", "A")
        server.unauthorizedUntilRefresh = true
        assertEquals(SyncOutcome.OK, run().outcome); assertEquals(1, server.docs.size)
        store.put(DocKinds.WORKOUT, "w2", "B"); server.unauthorizedUntilRefresh = true; server.refreshOk = false
        assertEquals(SyncOutcome.AUTH_REQUIRED, run().outcome); assertTrue(store.isDirty(DocKinds.WORKOUT, "w2"))
    }

    @Test fun `a server limit leaves the document dirty and is reported without blocking others`() {
        server.quota = 1
        store.put(DocKinds.WORKOUT, "w1", "A"); store.put(DocKinds.WORKOUT, "w2", "B"); store.put(DocKinds.PLAN, "p1", "P")
        val r = run()
        assertEquals(1, r.rejected); assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, r.outcome); assertEquals(2, r.pushed)
        assertTrue(store.isDirty(DocKinds.WORKOUT, "w2")); assertTrue(r.notes.single().contains("limit"))
    }

    @Test fun `pulling follows pages until the feed is drained`() {
        repeat(5) { server.createDocument(DocKinds.WORKOUT, "w$it", "W$it", "{}") }
        val r = DocumentSyncEngine(store, server, pageSize = 2).runOnce()
        assertEquals(5, r.pulled); assertEquals(5L, store.cursor); assertNotNull(store.rows[DocKinds.WORKOUT to "w4"])
    }

    @Test fun `own writes echoed by the feed are not counted as pulled`() {
        store.put(DocKinds.WORKOUT, "w1", "A")
        val r = run()
        assertEquals(1, r.pushed); assertEquals(0, r.pulled)
    }

    @Test fun `an edit made while the push was in flight stays dirty and is sent next time`() {
        store.put(DocKinds.WORKOUT, "w1", "Hills", """{"a":1}""")
        store.editDuringPush = { sent -> store.rows[sent.kind to sent.id]!!.data = """{"a":2}""" }
        run()
        assertTrue(store.isDirty(DocKinds.WORKOUT, "w1")); assertEquals(1, store.version(DocKinds.WORKOUT, "w1"))
        store.editDuringPush = null
        assertEquals(1, run().pushed)
        assertEquals("""{"a":2}""", server.docs[DocKinds.WORKOUT to "w1"]!!.data); assertFalse(store.isDirty(DocKinds.WORKOUT, "w1"))
    }
}
