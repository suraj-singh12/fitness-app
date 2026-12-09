package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.SyncContractJson
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Review follow-up: refresh races, invalid-token load, per-account quotas, page bounds, concurrent pushes and tombstone content. */
class AuthAndQuotaHardeningTest {
    private lateinit var jdbc: String
    private lateinit var server: BackendServer
    private lateinit var http: Client

    private fun boot(tweak: (AppConfig) -> AppConfig = { it }) {
        server = BackendServer(Pg.config(jdbc, tweak)).start()
        http = Client("http://127.0.0.1:${server.port}")
    }
    @Before fun setUp() { jdbc = Pg.freshDatabase(); boot() }
    @After fun tearDown() { server.close() }

    private fun refresh(token: String) = http.post("/api/v1/auth/refresh", JSONObject().put("refreshToken", token))
    private fun push(a: Account, vararg c: com.recoveredfitness.core.sync.ChangeDto) = http.post("/api/v1/sync/push", Fixtures.push("phone-1", *c), a.access)
        .also { assertEquals(it.text, 200, it.status) }.let { SyncContractJson.pushResponse(it.json) }
    private fun id() = UUID.randomUUID().toString()

    // ---- refresh reuse ----

    @Test fun aReplayedRefreshTokenInsideTheGracePeriodGetsAFreshPairAndTheSessionSurvives() {
        val a = http.register("ann@example.com")
        val r1 = refresh(a.refresh); assertEquals(200, r1.status)
        val r2 = refresh(a.refresh); assertEquals("replay inside the grace period", 200, r2.status) // a lost response or a racing client
        assertEquals(200, http.get("/api/v1/account", r2.json.getString("accessToken")).status)
        assertEquals(200, refresh(r2.json.getString("refreshToken")).status)
    }

    @Test fun aReplayAfterTheGracePeriodRevokesTheSession() {
        server.close(); boot { it.copy(refreshReuseGraceSeconds = 1) }
        val a = http.register("ann@example.com")
        val r1 = refresh(a.refresh); assertEquals(200, r1.status)
        Thread.sleep(1500)
        assertEquals(401, refresh(a.refresh).status)
        assertEquals(401, http.get("/api/v1/account", r1.json.getString("accessToken")).status)
        assertEquals(401, refresh(r1.json.getString("refreshToken")).status)
    }

    @Test fun twoConcurrentRefreshesWithTheSameTokenDoNotRevokeTheSession() {
        val a = http.register("ann@example.com")
        val start = CountDownLatch(1); val pool = Executors.newFixedThreadPool(2)
        val results = (1..2).map { pool.submit<Resp> { start.await(); refresh(a.refresh) } }
        start.countDown()
        val done = results.map { it.get() }; pool.shutdown()
        assertEquals(listOf(200, 200), done.map { it.status })
        // The most recently issued pair works, so the user is not forced to sign in again.
        assertTrue(done.any { http.get("/api/v1/account", it.json.getString("accessToken")).status == 200 })
        assertTrue(done.any { refresh(it.json.getString("refreshToken")).status == 200 })
    }

    @Test fun zeroGraceKeepsStrictReuseDetection() {
        server.close(); boot { it.copy(refreshReuseGraceSeconds = 0) }
        val a = http.register("ann@example.com")
        assertEquals(200, refresh(a.refresh).status)
        assertEquals(401, refresh(a.refresh).status)
    }

    // ---- invalid-token abuse ----

    @Test fun invalidTokensAreCountedPerAddressAndRefusedBeforeTheDatabaseIsTouched() {
        server.close(); boot { it.copy(invalidTokenLimitPerMinute = 5) }
        val good = http.register("ann@example.com")
        val statuses = (1..8).map { http.get("/api/v1/account", "garbage-$it").status }
        assertEquals(listOf(401, 401, 401, 401, 401, 429, 429, 429), statuses)
        assertNotNull(http.get("/api/v1/account", "garbage-x").headers["retry-after"])
        // The address is now refused outright, so even a valid token is turned away until the window ends: the lookup is skipped.
        assertEquals(429, http.get("/api/v1/account", good.access).status)
    }

    @Test fun missingAndMalformedAuthorizationHeadersCountAsInvalidAttempts() {
        server.close(); boot { it.copy(invalidTokenLimitPerMinute = 2) }
        assertEquals(401, http.get("/api/v1/account").status)
        assertEquals(401, http.call("GET", "/api/v1/account", null, null).status)
        assertEquals(429, http.get("/api/v1/account", "x").status)
    }

    @Test fun validRequestsNeverCountAgainstTheInvalidTokenLimit() {
        server.close(); boot { it.copy(invalidTokenLimitPerMinute = 3) }
        val a = http.register("ann@example.com")
        repeat(20) { assertEquals(200, http.get("/api/v1/account", a.access).status) }
    }

    // ---- quotas ----

    @Test fun anAccountCannotStoreMoreThanItsActivityQuotaAndTombstonesDoNotCount() {
        server.close(); boot { it.copy(maxActivitiesPerUser = 2) }
        val a = http.register("ann@example.com")
        val first = Fixtures.activity(id()); val second = Fixtures.activity(id()); val third = Fixtures.activity(id())
        assertEquals(ChangeStatus.ACCEPTED, push(a, Fixtures.create(first)).results.single().status)
        assertEquals(ChangeStatus.ACCEPTED, push(a, Fixtures.create(second)).results.single().status)
        val over = push(a, Fixtures.create(third)).results.single()
        assertEquals(ChangeStatus.REJECTED, over.status); assertTrue(over.reason!!, over.reason!!.contains("quota"))
        // Deleting frees a slot, and the quota is enforced inside one push too.
        assertEquals(ChangeStatus.ACCEPTED, push(a, Fixtures.delete(first.id, 1)).results.single().status)
        val both = push(a, Fixtures.create(third), Fixtures.create(Fixtures.activity(id()))).results
        assertEquals(listOf(ChangeStatus.ACCEPTED, ChangeStatus.REJECTED), both.map { it.status })
    }

    @Test fun anAccountCannotStoreMoreStreamPointsThanItsQuota() {
        server.close(); boot { it.copy(maxStreamPointsPerUser = 7) } // each fixture activity stores 2 streams x 3 points
        val a = http.register("ann@example.com")
        assertEquals(ChangeStatus.ACCEPTED, push(a, Fixtures.create(Fixtures.activity(id()))).results.single().status)
        val over = push(a, Fixtures.create(Fixtures.activity(id()))).results.single()
        assertEquals(ChangeStatus.REJECTED, over.status); assertTrue(over.reason!!.contains("stream points"))
    }

    @Test fun quotasAreCountedPerAccount() {
        server.close(); boot { it.copy(maxActivitiesPerUser = 1) }
        val a = http.register("ann@example.com"); val b = http.register("bob@example.com")
        assertEquals(ChangeStatus.ACCEPTED, push(a, Fixtures.create(Fixtures.activity(id()))).results.single().status)
        assertEquals(ChangeStatus.ACCEPTED, push(b, Fixtures.create(Fixtures.activity(id()))).results.single().status)
    }

    @Test fun aChangesPageIsCutAtThePointBudgetButAlwaysCarriesOneChange() {
        server.close(); boot { it.copy(maxChangesPagePoints = 7) } // 6 points per activity: one fits, two do not
        val a = http.register("ann@example.com")
        repeat(3) { push(a, Fixtures.create(Fixtures.activity(id()))) }
        var since = 0L; val sizes = ArrayList<Int>(); var guard = 0
        while (guard++ < 10) {
            val r = http.get("/api/v1/sync/changes?since=$since&limit=100", a.access).json
            sizes += r.getJSONArray("changes").length(); since = r.getLong("nextRevision")
            if (!r.getBoolean("hasMore")) break
        }
        assertEquals(listOf(1, 1, 1), sizes)
        server.close(); boot { it.copy(maxChangesPagePoints = 1) } // smaller than a single activity: still delivered, one per page
        val b = http.register("bob@example.com"); push(b, Fixtures.create(Fixtures.activity(id())))
        assertEquals(1, http.get("/api/v1/sync/changes?since=0&limit=100", b.access).json.getJSONArray("changes").length())
    }

    // ---- concurrent pushes ----

    @Test fun concurrentPushesFromTwoDevicesGetDistinctGapFreeRevisions() {
        val a = http.register("ann@example.com")
        val start = CountDownLatch(1); val pool = Executors.newFixedThreadPool(4)
        val jobs = (1..8).map { n -> pool.submit<List<Long?>> {
            start.await()
            val dev = if (n % 2 == 0) "phone-1" else "phone-2"
            val r = http.post("/api/v1/sync/push", Fixtures.push(dev, Fixtures.create(Fixtures.activity(id(), device = dev))), a.access)
            assertEquals(r.text, 200, r.status)
            SyncContractJson.pushResponse(r.json).results.map { it.serverRevision }
        } }
        start.countDown()
        val revisions = jobs.flatMap { it.get() }.filterNotNull().sorted(); pool.shutdown()
        assertEquals((1L..8L).toList(), revisions)
    }

    // ---- tombstones ----

    @Test fun aDeletedDocumentKeepsNoNameOrData() {
        val a = http.register("ann@example.com")
        val id = http.post("/api/v1/goals", JSONObject().put("name", "Secret marathon plan").put("data", JSONObject().put("x", 1)), a.access).json.getString("id")
        assertEquals(200, http.delete("/api/v1/goals/$id", a.access).status)
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c -> c.createStatement().use { s ->
            s.executeQuery("SELECT name, data::text, deleted FROM user_documents").use { rs ->
                assertTrue(rs.next()); assertTrue(rs.getBoolean(3)); assertFalse(rs.getString(1).contains("Secret")); assertEquals("{}", rs.getString(2))
            }
        } }
        // The feed still reports the deletion, without a name.
        val feed = http.get("/api/v1/sync/documents?since=0&limit=50", a.access).json.getJSONArray("changes")
        val e = (0 until feed.length()).map { feed.getJSONObject(it) }.first { it.getString("id") == id }
        assertTrue(e.getBoolean("deleted")); assertFalse(e.has("name"))
        val fresh = JSONObject().put("id", id).put("name", "Again")
        assertEquals(409, http.post("/api/v1/goals", fresh, a.access).status)
        assertEquals(404, http.put("/api/v1/goals/$id", fresh.put("ifVersion", e.getInt("version") - 1), a.access).status)
        assertEquals(200, http.put("/api/v1/goals/$id", fresh.put("ifVersion", e.getInt("version")), a.access).status)
    }
}
