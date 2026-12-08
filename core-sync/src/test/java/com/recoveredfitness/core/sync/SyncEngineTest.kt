package com.recoveredfitness.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineTest {
    private class Clk(var now: Long = 1_000_000) : Clock { override fun nowMillis() = now }

    private class FakeTransport : SyncTransport {
        val pushes = ArrayList<PushRequest>()
        var pushScript: (PushRequest) -> TransportResult<PushResponse> = { req -> TransportResult.Ok(PushResponse(results = req.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, it.version, 1) })) }
        var feed: List<FeedEntry> = emptyList()
        var changesScript: (Long) -> TransportResult<ChangesResponse> = { since -> TransportResult.Ok(ChangesResponse(changes = feed.filter { it.revision > since }, nextRevision = feed.maxOfOrNull { it.revision } ?: since, hasMore = false)) }
        var refreshResult = true; var refreshCalls = 0
        override fun push(request: PushRequest): TransportResult<PushResponse> { pushes += request; return pushScript(request) }
        override fun changes(sinceRevision: Long, limit: Int) = changesScript(sinceRevision)
        override fun refreshSession(): Boolean { refreshCalls++; return refreshResult }
    }

    private fun dto(id: String, name: String? = "run") = Fixtures.dto(id, name)
    private fun engine(o: SyncOutbox, t: SyncTransport, c: Clock, applier: RemoteChangeApplier = RemoteChangeApplier { }) = SyncEngine(o, t, c, "phone-1", applier, policy = RetryPolicy(random = { 0.5 }))

    @Test fun `queued activities are pushed once and removed`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("a")); e.enqueueCreate(dto("b"))
        val r = e.runOnce()
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(2, r.accepted); assertEquals(OutboxCounts(0, 0), o.counts())
        assertEquals(1, t.pushes.size); assertEquals(0, t.pushes[0].changes[0].baseVersion); assertEquals(1, t.pushes[0].changes[0].version)
        assertEquals(0, e.runOnce().accepted); assertEquals(1, t.pushes.size) // nothing left to send
    }

    @Test fun `offline keeps entries and retries with exponential backoff`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val c = Clk(); val e = engine(o, t, c)
        e.enqueueCreate(dto("a"))
        t.pushScript = { TransportResult.Retry("network unavailable") }
        val r1 = e.runOnce()
        assertEquals(SyncOutcome.OFFLINE_RETRY, r1.outcome); assertEquals(c.now + 30_000, r1.nextAttemptAtMillis); assertEquals(OutboxCounts(1, 0), o.counts())
        e.runOnce(); assertEquals(1, t.pushes.size) // not due yet, no hammering
        c.now += 30_000
        val r2 = e.runOnce(); assertEquals(c.now + 60_000, r2.nextAttemptAtMillis)
        c.now += 60_000; t.pushScript = { req -> TransportResult.Ok(PushResponse(results = req.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, 1, 1) })) }
        assertEquals(1, e.runOnce().accepted); assertEquals(OutboxCounts(0, 0), o.counts())
    }

    @Test fun `retry after header lengthens the delay and backoff is capped`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val c = Clk(); val e = engine(o, t, c)
        e.enqueueCreate(dto("a")); t.pushScript = { TransportResult.Retry("rate limited", 600_000) }
        assertEquals(c.now + 600_000, e.runOnce().nextAttemptAtMillis)
        assertEquals(128 * 30_000L, e.backoffMillis(50))
    }

    @Test fun `expired access token is refreshed once and the push is repeated`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("a")); var calls = 0
        t.pushScript = { req -> if (calls++ == 0) TransportResult.Unauthorized else TransportResult.Ok(PushResponse(results = req.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, 1, 1) })) }
        val r = e.runOnce()
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(1, r.accepted); assertEquals(1, t.refreshCalls)
    }

    @Test fun `failed refresh stops with auth required and keeps the queue`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("a")); t.pushScript = { TransportResult.Unauthorized }; t.refreshResult = false
        assertEquals(SyncOutcome.AUTH_REQUIRED, e.runOnce().outcome); assertEquals(OutboxCounts(1, 0), o.counts())
    }

    @Test fun `rejected change is marked failed and does not block others`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("bad")); e.enqueueCreate(dto("good"))
        t.pushScript = { req -> TransportResult.Ok(PushResponse(results = req.changes.map { if (it.id == "bad") ChangeResult(it.id, ChangeStatus.REJECTED, null, null, "contentHash mismatch") else ChangeResult(it.id, ChangeStatus.ACCEPTED, 1, 1) })) }
        val r = e.runOnce()
        assertEquals(1, r.accepted); assertEquals(1, r.rejected); assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, r.outcome); assertEquals(OutboxCounts(0, 1), o.counts())
    }

    @Test fun `http 4xx on a batch isolates the bad change`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("bad")); e.enqueueCreate(dto("good"))
        t.pushScript = { req -> if (req.changes.any { it.id == "bad" }) TransportResult.Fatal("HTTP 422") else TransportResult.Ok(PushResponse(results = req.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, 1, 1) })) }
        val r = e.runOnce()
        assertEquals(1, r.accepted); assertEquals(OutboxCounts(0, 1), o.counts())
    }

    @Test fun `edit and delete use the version chain and keep order per activity`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val e = engine(o, t, Clk())
        e.enqueueCreate(dto("a")); e.enqueueEdit(dto("a", "renamed")); e.enqueueDelete("a", 5)
        val r = e.runOnce()
        assertEquals(3, r.accepted)
        val sent = t.pushes.flatMap { it.changes }
        assertEquals(listOf(0 to 1, 1 to 2, 2 to 3), sent.map { it.baseVersion to it.version })
        assertTrue(sent[2].deleted); assertEquals(null, sent[1].activity!!.streams)
    }

    @Test fun `queue survives a new engine instance on the same outbox`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val c = Clk()
        engine(o, t, c).enqueueCreate(dto("a")); t.pushScript = { TransportResult.Retry("offline") }; engine(o, t, c).runOnce()
        t.pushScript = FakeTransport().pushScript; c.now += 60_000
        assertEquals(1, engine(o, t, c).runOnce().accepted)
    }

    @Test fun `pull applies remote changes advances the cursor and pages`() {
        val o = InMemorySyncOutbox(); val t = FakeTransport(); val applied = ArrayList<String>()
        val e = engine(o, t, Clk()) { applied += it.id }
        t.changesScript = { since -> when (since) {
            0L -> TransportResult.Ok(ChangesResponse(changes = listOf(FeedEntry(1, "x", 1, false, null, dto("x")), FeedEntry(2, "y", 1, false, null, dto("y"))), nextRevision = 2, hasMore = true))
            else -> TransportResult.Ok(ChangesResponse(changes = listOf(FeedEntry(3, "z", 1, false, null, dto("z"))), nextRevision = 3, hasMore = false))
        } }
        val r = e.runOnce()
        assertEquals(3, r.pulled); assertEquals(listOf("x", "y", "z"), applied); assertEquals(3L, o.pullCursor)
        assertNotNull(o.latestVersion("x"))
    }
}
