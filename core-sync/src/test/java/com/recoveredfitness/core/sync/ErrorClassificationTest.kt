package com.recoveredfitness.core.sync

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Error classification, bounded retry with jitter and budgets, using a fake clock and a fixed random source. */
class ErrorClassificationTest {
    private class Clk(var now: Long = 1_000_000) : Clock { override fun nowMillis() = now }
    private class T : SyncTransport {
        var pushes = 0
        var script: () -> TransportResult<PushResponse> = { TransportResult.Retry("offline") }
        override fun push(request: PushRequest): TransportResult<PushResponse> { pushes++; return script() }
        override fun changes(sinceRevision: Long, limit: Int): TransportResult<ChangesResponse> = TransportResult.Ok(ChangesResponse(changes = emptyList(), nextRevision = sinceRevision, hasMore = false))
        override fun refreshSession() = false
    }
    private var server: HttpServer? = null
    @After fun stop() { server?.stop(0) }

    private fun engine(o: SyncOutbox, t: SyncTransport, c: Clock, policy: RetryPolicy = RetryPolicy(random = { 0.5 })) = SyncEngine(o, t, c, "d", policy = policy)

    @Test fun `http statuses map to kinds`() {
        assertEquals(FailureKind.UNAUTHORIZED, FailureClassifier.fromHttp(401)); assertEquals(FailureKind.FORBIDDEN, FailureClassifier.fromHttp(403))
        assertEquals(FailureKind.NOT_FOUND, FailureClassifier.fromHttp(404)); assertEquals(FailureKind.TIMEOUT, FailureClassifier.fromHttp(408))
        assertEquals(FailureKind.CONFLICT, FailureClassifier.fromHttp(409)); assertEquals(FailureKind.RATE_LIMITED, FailureClassifier.fromHttp(429))
        assertEquals(FailureKind.SERVER, FailureClassifier.fromHttp(503)); assertEquals(FailureKind.VALIDATION, FailureClassifier.fromHttp(400)); assertEquals(FailureKind.VALIDATION, FailureClassifier.fromHttp(422))
        assertEquals(listOf(true, true, true, true, false, false, false, false, false), FailureKind.values().map { it.retryable })
    }

    @Test fun `retry after accepts seconds and dates and rejects junk`() {
        assertEquals(120_000L, FailureClassifier.retryAfterMillis("120", 0)); assertNull(FailureClassifier.retryAfterMillis("-5", 0)); assertNull(FailureClassifier.retryAfterMillis("soon", 0)); assertNull(FailureClassifier.retryAfterMillis(null, 0))
        assertEquals(60_000L, FailureClassifier.retryAfterMillis("Thu, 01 Jan 1970 00:01:00 GMT", 0))
    }

    @Test fun `delay doubles, is capped, is jittered within the fraction and honours retry after up to its bound`() {
        val p = RetryPolicy(random = { 0.5 })
        assertEquals(30_000L, p.delayMillis(1)); assertEquals(60_000L, p.delayMillis(2)); assertEquals(128 * 30_000L, p.delayMillis(50))
        assertEquals(24_000L, RetryPolicy(random = { 0.0 }).delayMillis(1)); assertEquals(36_000L, RetryPolicy(random = { 1.0 }).delayMillis(1))
        assertEquals(600_000L, p.delayMillis(1, 600_000)); assertEquals(p.maxRetryAfterMillis, p.delayMillis(1, Long.MAX_VALUE))
    }

    @Test fun `a transient failure is retried only until the budget is spent, then fails terminally and visibly`() {
        val o = InMemorySyncOutbox(); val t = T(); val c = Clk(); val e = engine(o, t, c, RetryPolicy(maxAttempts = 3, random = { 0.5 }))
        e.enqueueCreate(Fixtures.dto("a"))
        assertEquals(SyncOutcome.OFFLINE_RETRY, e.runOnce().outcome); c.now += 3_600_000
        assertEquals(SyncOutcome.OFFLINE_RETRY, e.runOnce().outcome); c.now += 3_600_000
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, e.runOnce().outcome)
        assertEquals(OutboxCounts(0, 1), o.counts()); assertEquals(3, t.pushes)
        c.now += 10_000_000; e.runOnce(); assertEquals(3, t.pushes) // no more attempts
        assertEquals(1, o.retryFailed()); assertEquals(OutboxCounts(1, 0), o.counts())
        t.script = { TransportResult.Ok(PushResponse(results = listOf(ChangeResult("a", ChangeStatus.ACCEPTED, 1, 1)))) }
        assertEquals(1, e.runOnce().accepted); assertEquals(OutboxCounts(0, 0), o.counts())
    }

    @Test fun `a conflict is terminal at once for the whole batch and is not retried`() {
        val o = InMemorySyncOutbox(); val t = T(); val c = Clk(); val e = engine(o, t, c)
        e.enqueueCreate(Fixtures.dto("a")); e.enqueueCreate(Fixtures.dto("b"))
        t.script = { TransportResult.Fatal("HTTP", FailureKind.CONFLICT) }
        val r = e.runOnce()
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, r.outcome); assertEquals(OutboxCounts(0, 2), o.counts()); assertEquals(1, t.pushes)
        c.now += 100_000_000; e.runOnce(); assertEquals(1, t.pushes)
    }

    @Test fun `forbidden and not found are retried a few times as a gateway may answer them, then parked for the whole batch`() {
        for (kind in listOf(FailureKind.FORBIDDEN, FailureKind.NOT_FOUND)) {
            val o = InMemorySyncOutbox(); val t = T(); val c = Clk(); val e = engine(o, t, c)
            e.enqueueCreate(Fixtures.dto("a")); e.enqueueCreate(Fixtures.dto("b"))
            t.script = { TransportResult.Fatal("HTTP", kind) }
            assertEquals(SyncOutcome.OFFLINE_RETRY, e.runOnce().outcome); assertEquals(OutboxCounts(2, 0), o.counts())
            c.now += 3_600_000; assertEquals(SyncOutcome.OFFLINE_RETRY, e.runOnce().outcome)
            c.now += 3_600_000; assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, e.runOnce().outcome)
            assertEquals(OutboxCounts(0, 2), o.counts()); assertEquals(3, t.pushes)
            c.now += 100_000_000; e.runOnce(); assertEquals(3, t.pushes)
        }
    }

    @Test fun `a gateway refusal that clears is delivered on the next run`() {
        val o = InMemorySyncOutbox(); val t = T(); val c = Clk(); val e = engine(o, t, c)
        e.enqueueCreate(Fixtures.dto("a"))
        t.script = { TransportResult.Fatal("HTTP 404", FailureKind.NOT_FOUND) }
        assertEquals(SyncOutcome.OFFLINE_RETRY, e.runOnce().outcome)
        t.script = { TransportResult.Ok(PushResponse(results = listOf(ChangeResult("a", ChangeStatus.ACCEPTED, 1, 1)))) }
        c.now += 3_600_000; assertEquals(1, e.runOnce().accepted); assertEquals(OutboxCounts(0, 0), o.counts())
    }

    @Test fun `validation failure isolates the bad change and the rest is delivered`() {
        val o = InMemorySyncOutbox(); val t = T(); val e = engine(o, t, Clk())
        e.enqueueCreate(Fixtures.dto("bad")); e.enqueueCreate(Fixtures.dto("ok"))
        t.script = { TransportResult.Fatal("HTTP 422", FailureKind.VALIDATION) }
        var n = 0
        val t2 = object : SyncTransport by t {
            override fun push(request: PushRequest): TransportResult<PushResponse> = if (request.changes.any { it.id == "bad" }) TransportResult.Fatal("HTTP 422", FailureKind.VALIDATION)
            else TransportResult.Ok(PushResponse(results = request.changes.map { n++; ChangeResult(it.id, ChangeStatus.ACCEPTED, 1, 1) }))
        }
        val r = engine(o, t2, Clk()).runOnce()
        assertEquals(1, n); assertEquals(OutboxCounts(0, 1), o.counts()); assertEquals(1, r.rejected)
    }

    @Test fun `rate limit with retry after waits at least that long and a later change of a failed activity does not overtake`() {
        val o = InMemorySyncOutbox(); val t = T(); val c = Clk(); val e = engine(o, t, c)
        e.enqueueCreate(Fixtures.dto("a")); t.script = { TransportResult.Retry("rate limited", 900_000, FailureKind.RATE_LIMITED) }
        assertTrue(e.runOnce().nextAttemptAtMillis!! >= c.now + 900_000)
        val o2 = InMemorySyncOutbox(); val e2 = engine(o2, T(), c)
        e2.enqueueCreate(Fixtures.dto("x")); e2.enqueueEdit(Fixtures.dto("x", "n"))
        o2.fail(1, "rejected"); assertTrue(o2.due(c.now, 10).isEmpty())
    }

    private fun serve(code: Int, headers: Map<String, String> = emptyMap()): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex -> headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }; ex.requestBody.readBytes(); ex.sendResponseHeaders(code, -1); ex.close() }
        s.start(); server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @Test fun `the http transport classifies real responses`() {
        fun push(code: Int, h: Map<String, String> = emptyMap()): TransportResult<*> {
            val base = serve(code, h)
            return HttpSyncTransport(base, InMemoryTokenStore("a", "r")).push(PushRequest(deviceId = "d", changes = emptyList())).also { server?.stop(0) }
        }
        assertEquals(TransportResult.Fatal("server rejected request with HTTP 403", FailureKind.FORBIDDEN), push(403))
        assertEquals(TransportResult.Fatal("server rejected request with HTTP 404", FailureKind.NOT_FOUND), push(404))
        assertEquals(TransportResult.Fatal("server rejected request with HTTP 409", FailureKind.CONFLICT), push(409))
        assertEquals(TransportResult.Fatal("server rejected request with HTTP 422", FailureKind.VALIDATION), push(422))
        assertEquals(FailureKind.TIMEOUT, (push(408) as TransportResult.Retry).kind)
        assertEquals(FailureKind.SERVER, (push(503) as TransportResult.Retry).kind)
        val limited = push(429, mapOf("Retry-After" to "90")) as TransportResult.Retry
        assertEquals(FailureKind.RATE_LIMITED, limited.kind); assertEquals(90_000L, limited.retryAfterMillis)
        assertEquals(TransportResult.Unauthorized, push(401))
    }

    @Test fun `an unreachable server is a network failure`() {
        val r = HttpSyncTransport("http://127.0.0.1:1", InMemoryTokenStore("a", "r")).push(PushRequest(deviceId = "d", changes = emptyList()))
        assertEquals(FailureKind.NETWORK, (r as TransportResult.Retry).kind)
    }
}
