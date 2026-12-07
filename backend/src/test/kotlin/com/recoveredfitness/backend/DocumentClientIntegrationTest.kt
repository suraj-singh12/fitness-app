package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.DocKinds
import com.recoveredfitness.core.sync.DocumentSyncEngine
import com.recoveredfitness.core.sync.DocumentSyncStore
import com.recoveredfitness.core.sync.HttpSyncTransport
import com.recoveredfitness.core.sync.LocalDoc
import com.recoveredfitness.core.sync.SyncContractJson
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.TokenStore
import java.util.UUID
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The real client document sync and HTTP transport against the real backend and PostgreSQL, with two devices. */
class DocumentClientIntegrationTest {
    private class Tokens(override var accessToken: String? = null, override var refreshToken: String? = null) : TokenStore

    private class Device : DocumentSyncStore {
        data class Row(var name: String, var data: String, var version: Int, var deleted: Boolean = false, var dirty: Boolean = true)
        val rows = LinkedHashMap<Pair<String, String>, Row>()
        override var cursor = 0L
        fun put(kind: String, id: String, name: String, data: String) { rows[kind to id] = Row(name, data, rows[kind to id]?.version ?: 0) }
        fun remove(kind: String, id: String) { rows[kind to id]?.let { if (it.version == 0) rows.remove(kind to id) else { it.deleted = true; it.dirty = true } } }
        override fun dirty() = rows.filter { it.value.dirty }.map { (k, r) -> LocalDoc(k.first, k.second, r.name, r.data, r.version, r.deleted) }
        override fun isDirty(kind: String, id: String) = rows[kind to id]?.dirty == true
        override fun version(kind: String, id: String) = rows[kind to id]?.version
        override fun markSynced(sent: LocalDoc, version: Int) {
            val r = rows[sent.kind to sent.id] ?: return
            if (sent.deleted) { if (r.deleted) rows.remove(sent.kind to sent.id); return }
            r.version = version; r.dirty = !(r.name == sent.name && r.data == sent.data)
        }
        override fun applyRemote(kind: String, id: String, name: String, data: String, version: Int): Boolean { rows[kind to id] = Row(name, data, version, false, false); return true }
        override fun applyRemoteDelete(kind: String, id: String) { rows.remove(kind to id) }
        override fun keepAsConflictCopy(local: LocalDoc): String? {
            if (local.kind != DocKinds.WORKOUT && local.kind != DocKinds.PLAN) return null
            val id = UUID.randomUUID().toString(); rows[local.kind to id] = Row(local.name + " (this device)", local.data, 0); return id
        }
    }

    private lateinit var server: BackendServer
    private lateinit var base: String
    private lateinit var http: Client

    @Before fun setUp() { server = BackendServer(Pg.config(Pg.freshDatabase())).start(); base = "http://127.0.0.1:${server.port}"; http = Client(base) }
    @After fun tearDown() { server.close() }

    private fun signedIn(label: String): Pair<HttpSyncTransport, Tokens> {
        val tokens = Tokens(); val t = HttpSyncTransport(base, tokens)
        assertNull(t.login("docs@example.com", "correct horse battery", label)); return t to tokens
    }

    private val goalId = UUID.nameUUIDFromBytes("recovered-fitness:goal:weekly-distance".toByteArray()).toString()

    @Test fun twoDevicesShareDocumentsGoalAndProfileAndResolveConflictsWithoutLosingEdits() {
        http.register("docs@example.com")
        val (ta, _) = signedIn("A"); val (tb, tokensB) = signedIn("B")
        val a = Device(); val b = Device(); val ea = DocumentSyncEngine(a, ta); val eb = DocumentSyncEngine(b, tb)
        val w = UUID.randomUUID().toString(); val p = UUID.randomUUID().toString()

        a.put(DocKinds.WORKOUT, w, "Hills", """{"sport":"TRAIL_RUN","blocks":[]}""")
        a.put(DocKinds.PLAN, p, "Base", """{"entries":[]}""")
        a.put(DocKinds.GOAL, goalId, "Weekly distance", """{"period":"weekly","targetType":"distance_m","targetValue":30000.0}""")
        a.put(DocKinds.PROFILE, "profile", "Profile", """{"maxHeartRate":188,"sex":"FEMALE","ftpWatts":240,"thresholdPaceSecondsPerKm":300,"birthYear":1990}""")
        val r1 = ea.runOnce()
        assertEquals(r1.detail, SyncOutcome.OK, r1.outcome); assertEquals(4, r1.pushed); assertTrue(a.dirty().isEmpty())

        val rb = eb.runOnce()
        assertEquals(4, rb.pulled); assertEquals("Hills", b.rows[DocKinds.WORKOUT to w]!!.name)
        assertEquals(188, JSONObject(b.rows[DocKinds.PROFILE to "profile"]!!.data).getInt("maxHeartRate"))
        assertEquals(30000.0, JSONObject(b.rows[DocKinds.GOAL to goalId]!!.data).getDouble("targetValue"), 0.0)
        assertEquals(0, eb.runOnce().pulled); assertEquals(0, ea.runOnce().pulled)

        // The same workout is edited on both devices. B reaches the server first; A's edit becomes a copy.
        a.put(DocKinds.WORKOUT, w, "Hills A", """{"sport":"RUN","blocks":[]}""")
        b.put(DocKinds.WORKOUT, w, "Hills B", """{"sport":"RUN","blocks":[1]}""")
        eb.runOnce()
        val r2 = ea.runOnce()
        assertEquals(1, r2.conflicts); assertEquals(1, r2.copies); assertEquals("Hills B", a.rows[DocKinds.WORKOUT to w]!!.name)
        assertEquals(1, a.rows.keys.count { it.first == DocKinds.WORKOUT && it.second != w })
        ea.runOnce(); eb.runOnce()
        assertEquals(2, b.rows.keys.count { it.first == DocKinds.WORKOUT })

        // Both devices set the goal before seeing each other: same server document, one wins and says so.
        a.put(DocKinds.GOAL, goalId, "Weekly distance", """{"period":"weekly","targetType":"distance_m","targetValue":50000.0}""")
        b.put(DocKinds.GOAL, goalId, "Weekly distance", """{"period":"weekly","targetType":"distance_m","targetValue":20000.0}""")
        ea.runOnce(); val r3 = eb.runOnce()
        assertEquals(1, r3.conflicts); assertEquals(50000.0, JSONObject(b.rows[DocKinds.GOAL to goalId]!!.data).getDouble("targetValue"), 0.0); assertTrue(r3.notes.single().contains("20000"))

        // A profile written on a device that never saw the server's: creation conflicts with 'exists'-style 409 and the server's profile is kept.
        val c = Device(); val (tc, _) = signedIn("C"); c.put(DocKinds.PROFILE, "profile", "Profile", """{"maxHeartRate":170}""")
        val r4 = DocumentSyncEngine(c, tc).runOnce()
        assertEquals(1, r4.conflicts); assertEquals(188, JSONObject(c.rows[DocKinds.PROFILE to "profile"]!!.data).getInt("maxHeartRate"))

        // Deleting on A reaches B as a tombstone, and an expired access token is refreshed during the run.
        a.remove(DocKinds.PLAN, p); ea.runOnce()
        tokensB.accessToken = "expired"
        val r5 = eb.runOnce()
        assertEquals(r5.detail, SyncOutcome.OK, r5.outcome); assertFalse(b.rows.containsKey(DocKinds.PLAN to p)); assertEquals(1, r5.pulled)
        assertEquals(404, http.get("/api/v1/plans/$p", signedInToken()).status)

        // Server restarts do not lose the feed: a third device pulls everything from revision 0.
        val d = Device(); val (td, _) = signedIn("D"); DocumentSyncEngine(d, td).runOnce()
        assertEquals(setOf(DocKinds.WORKOUT, DocKinds.GOAL, DocKinds.PROFILE), d.rows.keys.map { it.first }.toSet()); assertEquals(2, d.rows.keys.count { it.first == DocKinds.WORKOUT })
    }

    private fun signedInToken(): String = http.login("docs@example.com").access

    @Test fun quotaAndOfflineLeaveDocumentsPendingAndTheNewSportsAreAcceptedForActivities() {
        server.close(); server = BackendServer(Pg.config(Pg.freshDatabase()) { it.copy(maxDocumentsPerKind = 1) }).start(); base = "http://127.0.0.1:${server.port}"; http = Client(base)
        val acct = http.register("docs@example.com")
        val (t, _) = signedIn("A"); val dev = Device()
        dev.put(DocKinds.WORKOUT, UUID.randomUUID().toString(), "One", "{}"); dev.put(DocKinds.WORKOUT, UUID.randomUUID().toString(), "Two", "{}")
        val r = DocumentSyncEngine(dev, t).runOnce()
        assertEquals(1, r.pushed); assertEquals(1, r.rejected); assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, r.outcome); assertEquals(1, dev.dirty().size)

        val offline = DocumentSyncEngine(dev, HttpSyncTransport("http://127.0.0.1:1", Tokens("x", "y"), 300, 300)).runOnce()
        assertEquals(SyncOutcome.OFFLINE_RETRY, offline.outcome); assertEquals(1, dev.dirty().size)

        // activity push with a new sport name is accepted and listed under that type
        val act = Fixtures.activity().let { a -> val t2 = a.copy(type = "TRAIL_RUN"); t2.copy(contentHash = SyncContractJson.contentHash(t2.copy(contentHash = ""))) }
        val pushed = http.post("/api/v1/sync/push", Fixtures.push("phone-1", Fixtures.create(act)), acct.access)
        assertEquals(pushed.text, 200, pushed.status); assertEquals("ACCEPTED", pushed.json.getJSONArray("results").getJSONObject(0).getString("status"))
        assertEquals(1, http.get("/api/v1/activities?type=TRAIL_RUN", acct.access).json.getJSONArray("items").length())
        assertEquals(400, http.get("/api/v1/activities?type=KAYAK", acct.access).status)
    }
}
