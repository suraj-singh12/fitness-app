package com.recoveredfitness.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.data.sampleActivity
import com.recoveredfitness.core.sync.ActivityDtoMapper
import com.recoveredfitness.core.sync.ChangeResult
import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.ChangesResponse
import com.recoveredfitness.core.sync.FeedEntry
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.PushResponse
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.SyncTransport
import com.recoveredfitness.core.sync.TokenStore
import com.recoveredfitness.core.sync.TransportResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncTests {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: RecoveredFitnessDatabase

    private class Tokens : TokenStore { override var accessToken: String? = "a"; override var refreshToken: String? = "r" }
    private class Fake : SyncTransport {
        val sent = ArrayList<PushRequest>(); var online = true; var feed: List<FeedEntry> = emptyList()
        override fun push(request: PushRequest): TransportResult<PushResponse> {
            if (!online) return TransportResult.Retry("offline")
            sent += request
            return TransportResult.Ok(PushResponse(results = request.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, it.version, 1) }))
        }
        override fun changes(sinceRevision: Long, limit: Int): TransportResult<ChangesResponse> =
            if (!online) TransportResult.Retry("offline") else TransportResult.Ok(ChangesResponse(changes = feed.filter { it.revision > sinceRevision }, nextRevision = feed.maxOfOrNull { it.revision } ?: sinceRevision, hasMore = false))
        override fun refreshSession() = false
    }

    private var now = 1_000_000_000L
    private var scheduled = 0

    @Before fun setUp() { context.deleteDatabase("recovered-fitness.db"); context.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().clear().commit(); db = RecoveredFitnessDatabase(context) }
    @After fun tearDown() { db.close() }

    private fun coordinator(database: RecoveredFitnessDatabase = db) = SyncCoordinator(database, SyncSettings(context), Tokens(), { scheduled++ }, nowMillis = { now })

    @Test fun `outbox persists across database reopen and keeps per activity order and backoff`() {
        val o1 = SqliteSyncOutbox(db) { now }
        val c = coordinator().apply { enable("http://127.0.0.1:1") }
        assertEquals(0, o1.counts().pending)
        val a = ActivityDtoMapper.toDto(sampleActivity("x"), emptyList(), "dev")
        val e = com.recoveredfitness.core.sync.SyncEngine(o1, Fake(), object : com.recoveredfitness.core.sync.Clock { override fun nowMillis() = now }, "dev")
        e.enqueueCreate(a); e.enqueueEdit(a.copy(name = "n")); e.enqueueEdit(a.copy(name = "m"))
        db.close()
        val reopened = RecoveredFitnessDatabase(context); db = reopened
        val o2 = SqliteSyncOutbox(reopened) { now }
        assertEquals(3, o2.counts().pending)
        val due = o2.due(now, 10)
        assertEquals(1, due.size); assertEquals(0, due[0].change.baseVersion) // only the oldest entry of the activity
        o2.reschedule(due[0].seq, 1, now + 30_000, "offline")
        assertTrue(o2.due(now, 10).isEmpty()); assertEquals(1, o2.due(now + 30_000, 10).size)
        o2.complete(due[0].seq); assertEquals(1, o2.due(now + 30_000, 10)[0].change.baseVersion)
        o2.fail(o2.due(now + 30_000, 10)[0].seq, "rejected"); assertEquals(1, o2.counts().failed)
        o2.pullCursor = 42; assertEquals(42L, o2.pullCursor); assertEquals(3, o2.latestVersion("x"))
        assertNotNull(c)
    }

    @Test fun `a summary is read by id and a missing id is null`() {
        val store = ActivityStore(db); store.saveActivity(sampleActivity("a1")); store.saveActivity(sampleActivity("a2", 50_000))
        assertEquals("a2", store.summary("a2")!!.id); assertNull(store.summary("nope"))
    }

    @Test fun `sync is off by default and queues nothing`() {
        val store = ActivityStore(db)
        store.saveActivity(sampleActivity("a1"))
        val c = coordinator()
        c.onActivitySaved("a1")
        assertEquals(0, c.outbox.counts().pending); assertEquals(0, scheduled)
        assertEquals("sync is off", c.runOnce(Fake()).detail)
    }

    @Test fun `enabling sync queues nothing, consent queues existing activities and a run delivers them once`() {
        val store = ActivityStore(db)
        store.saveActivity(sampleActivity("a1", 1_000)); store.saveActivity(sampleActivity("a2", 50_000))
        val c = coordinator(); val t = Fake()
        c.enable("http://127.0.0.1:1")
        assertEquals(0, c.outbox.counts().pending); assertEquals(2, c.previewLocalMigration().activities)
        assertEquals(0, c.runOnce(t).accepted); assertTrue(t.sent.isEmpty())
        assertEquals(2, c.migrateLocalData()); scheduled = 0
        assertEquals(2, c.outbox.counts().pending)
        val r = c.runOnce(t)
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(2, r.accepted); assertEquals(0, c.outbox.counts().pending)
        assertEquals(0, c.runOnce(t).accepted)
        assertTrue(SyncSettings(context).lastReport!!.startsWith("OK"))
    }

    @Test fun `offline work is kept until the transport recovers`() {
        val store = ActivityStore(db); val c = coordinator(); val t = Fake()
        c.enable("http://127.0.0.1:1")
        store.saveActivity(sampleActivity("a1")); c.onActivitySaved("a1")
        t.online = false
        val r1 = c.runOnce(t)
        assertEquals(SyncOutcome.OFFLINE_RETRY, r1.outcome); assertEquals(1, c.outbox.counts().pending)
        c.runOnce(t); assertTrue(t.sent.isEmpty())
        now += 40_000; t.online = true // 30 s base delay plus at most 20 percent jitter
        assertEquals(1, c.runOnce(t).accepted); assertEquals(0, c.outbox.counts().pending)
    }

    @Test fun `edit and delete are queued as versioned changes and tombstone survives the activity row`() {
        val store = ActivityStore(db); val c = coordinator(); val t = Fake()
        c.enable("http://127.0.0.1:1")
        store.saveActivity(sampleActivity("a1")); c.onActivitySaved("a1"); c.runOnce(t)
        store.editActivityMetadata("a1", "New name", null, 5_000_000); c.onMetadataEdited("a1")
        store.deleteActivity("a1"); c.onDeleted(listOf("a1"))
        assertEquals(2, c.outbox.counts().pending)
        c.runOnce(t)
        val sent = t.sent.flatMap { it.changes }
        assertEquals(listOf(1 to 2, 2 to 3), sent.drop(1).map { it.baseVersion to it.version }); assertTrue(sent.last().deleted); assertEquals("New name", sent[1].activity!!.name)
    }

    @Test fun `remote changes create edit and delete local activities`() {
        val store = ActivityStore(db); val c = coordinator(); val t = Fake()
        c.enable("http://127.0.0.1:1")
        val sensors = SensorSampleStore(db)
        val remote = sampleActivity("r1", 7_000)
        val dto = ActivityDtoMapper.toDto(remote, listOf(com.recoveredfitness.core.export.ExportedSensorSample(7_000, "heart_rate", 140.0, "bpm")), "other-device")
        t.feed = listOf(FeedEntry(1, "r1", 1, false, null, dto))
        c.runOnce(t)
        assertNotNull(store.loadActivity("r1")); assertEquals(1, sensors.samplesFor("r1").size)
        t.feed = t.feed + FeedEntry(2, "r1", 2, false, null, dto.copy(name = "Edited remotely", editedAtMillis = 9_999_999_999))
        c.runOnce(t); assertEquals("Edited remotely", store.loadActivity("r1")!!.summary.name)
        t.feed = t.feed + FeedEntry(3, "r1", 3, true, 1, null)
        c.runOnce(t); assertNull(store.loadActivity("r1")); assertEquals(0, sensors.samplesFor("r1").size)
        assertEquals(3L, c.outbox.pullCursor)
    }

    @Test fun `worker succeeds with sync off and keeps the queue when sign in is required`() {
        val w = TestListenableWorkerBuilder<SyncWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), w.doWork())
        coordinator().enable("http://127.0.0.1:1")
        ActivityStore(db).saveActivity(sampleActivity("a1")); coordinator().onActivitySaved("a1")
        assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<SyncWorker>(context).build().doWork())
        assertEquals(1, SqliteSyncOutbox(db).counts().pending)
    }
}
