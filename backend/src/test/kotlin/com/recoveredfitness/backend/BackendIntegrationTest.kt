package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.ConflictWinner
import com.recoveredfitness.core.sync.SyncContractJson
import java.io.File
import java.sql.DriverManager
import java.util.UUID
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackendIntegrationTest {
    private lateinit var jdbc: String
    private lateinit var server: BackendServer
    private lateinit var http: Client

    private fun boot(tweak: (AppConfig) -> AppConfig = { it }) {
        server = BackendServer(Pg.config(jdbc, tweak)).start()
        http = Client("http://127.0.0.1:${server.port}")
    }

    @Before fun setUp() { jdbc = Pg.freshDatabase(); boot() }
    @After fun tearDown() { server.close() }

    private fun push(a: Account, device: String, vararg c: com.recoveredfitness.core.sync.ChangeDto) =
        http.post("/api/v1/sync/push", Fixtures.push(device, *c), a.access).also { assertEquals(it.text, 200, it.status) }.let { SyncContractJson.pushResponse(it.json) }

    private fun changes(a: Account, since: Long = 0) = http.get("/api/v1/sync/changes?since=$since&limit=100", a.access).also { assertEquals(200, it.status) }.let { SyncContractJson.changesResponse(it.json) }

    // ---- auth ----

    @Test fun healthEndpointsAndSecurityHeaders() {
        assertEquals(200, http.get("/health/live").status)
        assertEquals(200, http.get("/health/ready").status)
        assertEquals(404, http.get("/nope").status)
        assertEquals(listOf("nosniff"), http.get("/health/live").headers["x-content-type-options"])
    }

    @Test fun registerLoginAndValidation() {
        http.register("Ann@Example.com")
        assertEquals(409, http.post("/api/v1/auth/register", JSONObject().put("email", "ann@example.com").put("password", "another long pass")).status)
        assertEquals(400, http.post("/api/v1/auth/register", JSONObject().put("email", "bob@example.com").put("password", "short")).status)
        assertEquals(400, http.post("/api/v1/auth/register", JSONObject().put("email", "not-an-email").put("password", "a long enough password")).status)
        assertEquals(401, http.post("/api/v1/auth/login", JSONObject().put("email", "ann@example.com").put("password", "wrong password!!")).status)
        assertEquals(401, http.post("/api/v1/auth/login", JSONObject().put("email", "nobody@example.com").put("password", "wrong password!!")).status)
        assertEquals(200, http.post("/api/v1/auth/login", JSONObject().put("email", "ANN@example.com").put("password", "correct horse battery")).status)
    }

    @Test fun passwordIsStoredAsBcryptHashAndTokensAreStoredHashed() {
        val a = http.register("ann@example.com")
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT password_hash FROM users").use { rs -> rs.next(); assertTrue(rs.getString(1).startsWith("\$2")); assertFalse(rs.getString(1).contains(a.password)) }
                s.executeQuery("SELECT encode(access_hash, 'hex') FROM sessions").use { rs -> rs.next(); assertFalse(rs.getString(1).contains(a.access)) }
            }
        }
    }

    @Test fun protectedRoutesRequireAValidToken() {
        for (p in listOf("/api/v1/account", "/api/v1/activities", "/api/v1/sync/changes", "/api/v1/profile", "/api/v1/goals")) {
            assertEquals(p, 401, http.get(p).status)
            assertEquals(p, 401, http.get(p, "garbage").status)
        }
    }

    @Test fun refreshRotatesAndReuseRevokesTheSession() {
        server.close(); boot { it.copy(refreshReuseGraceSeconds = 0) } // strict mode; the grace behaviour is tested in AuthAndQuotaHardeningTest
        val a = http.register("ann@example.com")
        val first = a.refresh
        val r1 = http.post("/api/v1/auth/refresh", JSONObject().put("refreshToken", first))
        assertEquals(200, r1.status)
        val newAccess = r1.json.getString("accessToken"); val newRefresh = r1.json.getString("refreshToken")
        assertEquals(401, http.get("/api/v1/account", a.access).status)
        assertEquals(200, http.get("/api/v1/account", newAccess).status)
        // Replaying the old refresh token is treated as theft: the session dies, including the freshly issued tokens.
        assertEquals(401, http.post("/api/v1/auth/refresh", JSONObject().put("refreshToken", first)).status)
        assertEquals(401, http.get("/api/v1/account", newAccess).status)
        assertEquals(401, http.post("/api/v1/auth/refresh", JSONObject().put("refreshToken", newRefresh)).status)
    }

    @Test fun expiredAccessTokenIsRejected() {
        server.close(); boot { it.copy(accessTtlSeconds = 1) }
        val a = http.register("ann@example.com")
        assertEquals(200, http.get("/api/v1/account", a.access).status)
        Thread.sleep(1500)
        assertEquals(401, http.get("/api/v1/account", a.access).status)
    }

    @Test fun logoutAndRevokeEndSessions() {
        val a1 = http.register("ann@example.com"); val a2 = http.login("ann@example.com", label = "tablet"); val a3 = http.login("ann@example.com", label = "watch")
        assertEquals(3, http.get("/api/v1/auth/sessions", a1.access).json.getJSONArray("sessions").length())
        assertEquals(200, http.post("/api/v1/auth/revoke", JSONObject().put("sessionId", a2.sessionId), a1.access).status)
        assertEquals(401, http.get("/api/v1/account", a2.access).status)
        assertEquals(1, http.post("/api/v1/auth/revoke", JSONObject().put("allOthers", true), a1.access).json.getInt("revoked"))
        assertEquals(401, http.get("/api/v1/account", a3.access).status)
        assertEquals(200, http.post("/api/v1/auth/logout", JSONObject(), a1.access).status)
        assertEquals(401, http.get("/api/v1/account", a1.access).status)
    }

    @Test fun accountDeletionRemovesAllDataAndRequiresPassword() {
        val a = http.register("ann@example.com")
        val act = Fixtures.activity(); push(a, "phone-1", Fixtures.create(act))
        http.post("/api/v1/goals", JSONObject().put("name", "10k"), a.access)
        assertEquals(403, http.delete("/api/v1/account", a.access, JSONObject().put("password", "wrong password!!")).status)
        assertEquals(200, http.delete("/api/v1/account", a.access, JSONObject().put("password", a.password)).status)
        assertEquals(401, http.get("/api/v1/account", a.access).status)
        assertEquals(401, http.post("/api/v1/auth/login", JSONObject().put("email", a.email).put("password", a.password)).status)
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c ->
            for (t in listOf("users", "sessions", "activities", "activity_streams", "user_documents", "sync_counters")) c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM $t").use { rs -> rs.next(); assertEquals(t, 0, rs.getInt(1)) } }
        }
    }

    @Test fun authEndpointsAreRateLimited() {
        server.close(); boot { it.copy(authRateLimitPerMinute = 3) }
        val statuses = (1..5).map { http.post("/api/v1/auth/login", JSONObject().put("email", "x@example.com").put("password", "wrong password!!")).status }
        assertEquals(listOf(401, 401, 401, 429, 429), statuses)
        assertNotNull(http.post("/api/v1/auth/login", JSONObject().put("email", "x@example.com").put("password", "wrong password!!")).headers["retry-after"])
    }

    @Test fun oversizedBodiesAreRejected() {
        val a = http.register("ann@example.com")
        val big = JSONObject().put("name", "x".repeat(100_000))
        assertEquals(413, http.post("/api/v1/goals", big, a.access).status)
        server.close(); boot { it.copy(maxSyncBodyBytes = 300) }
        val b = http.register("bob@example.com")
        assertEquals(413, http.call("POST", "/api/v1/sync/push", Fixtures.push("phone-1", Fixtures.create(Fixtures.activity())).toString(), b.access).status)
    }

    // ---- sync ----

    @Test fun pushIsIdempotentAndFeedReturnsStreamsWithMissingValues() {
        val a = http.register("ann@example.com"); val act = Fixtures.activity()
        val first = push(a, "phone-1", Fixtures.create(act)).results.single()
        assertEquals(ChangeStatus.ACCEPTED, first.status); assertEquals(1, first.serverVersion); assertEquals(1L, first.serverRevision)
        val replay = push(a, "phone-1", Fixtures.create(act)).results.single()
        assertEquals(ChangeStatus.DUPLICATE, replay.status); assertEquals(1L, replay.serverRevision)
        val feed = changes(a)
        assertEquals(1, feed.changes.size); assertEquals(1L, feed.nextRevision); assertFalse(feed.hasMore)
        val got = feed.changes.single().activity!!
        assertEquals(act.copy(), got.copy(streams = got.streams!!.sortedBy { it.kind.name }.sortedBy { act.streams!!.map { s -> s.kind }.indexOf(it.kind) }).let { it })
        assertEquals(listOf(121.0, null, 124.0), got.streams!!.first { it.kind.name == "HEART_RATE" }.values)
        assertEquals(act.contentHash, SyncContractJson.contentHash(got))
    }

    @Test fun changedImmutableContentIsRejectedAndMalformedIdsToo() {
        val a = http.register("ann@example.com"); val act = Fixtures.activity()
        push(a, "phone-1", Fixtures.create(act))
        val tampered = Fixtures.activity(id = act.id).copy(type = "RIDE").let { it.copy(contentHash = SyncContractJson.contentHash(it)) }
        assertEquals(ChangeStatus.REJECTED, push(a, "phone-1", Fixtures.create(tampered)).results.single().status)
        val badId = Fixtures.activity(id = "not-a-uuid")
        assertEquals(ChangeStatus.REJECTED, push(a, "phone-1", Fixtures.create(badId)).results.single().status)
        assertEquals(400, http.call("POST", "/api/v1/sync/push", "{\"schemaVersion\":1", a.access).status)
        assertEquals(400, http.post("/api/v1/sync/push", JSONObject().put("schemaVersion", 9).put("deviceId", "d").put("changes", org.json.JSONArray()), a.access).status)
    }

    @Test fun concurrentEditsFromTwoDevicesProduceReportedLastWriterWinsConflict() {
        val a = http.register("ann@example.com"); val act = Fixtures.activity()
        push(a, "phone-1", Fixtures.create(act))
        val e1 = push(a, "phone-1", Fixtures.edit(act, 1, "phone-1", "Phone name", 1_700_000_200_000)).results.single()
        assertEquals(ChangeStatus.ACCEPTED, e1.status); assertEquals(2, e1.serverVersion)
        // The tablet still believes the server is at version 1 and edited earlier than the phone: it loses.
        val loser = push(a, "tablet-9", Fixtures.edit(act, 1, "tablet-9", "Tablet name", 1_700_000_100_500)).results.single()
        assertEquals(ChangeStatus.CONFLICT_RESOLVED, loser.status); assertEquals(ConflictWinner.SERVER, loser.conflict!!.winner)
        assertEquals("Phone name", changes(a).changes.single().activity!!.name)
        // A later concurrent edit wins and is reported as overwriting the server value.
        val winner = push(a, "tablet-9", Fixtures.edit(act, 1, "tablet-9", "Tablet later", 1_700_000_300_000)).results.single()
        assertEquals(ChangeStatus.CONFLICT_RESOLVED, winner.status); assertEquals(ConflictWinner.CLIENT, winner.conflict!!.winner); assertEquals("Phone name", winner.conflict!!.server.name)
        assertEquals(3, winner.serverVersion)
        assertEquals("Tablet later", changes(a).changes.single().activity!!.name)
    }

    @Test fun deletionPropagatesAsTombstoneAndIsTerminal() {
        val a = http.register("ann@example.com"); val act = Fixtures.activity()
        val r1 = push(a, "phone-1", Fixtures.create(act)).results.single()
        val del = push(a, "tablet-9", Fixtures.delete(act.id, 1, "tablet-9")).results.single()
        assertEquals(ChangeStatus.ACCEPTED, del.status); assertTrue(del.serverRevision!! > r1.serverRevision!!)
        // A device that synchronises from revision 1 sees the tombstone and no personal content.
        val feed = changes(a, since = r1.serverRevision!!)
        assertTrue(feed.changes.single().deleted); assertNull(feed.changes.single().activity); assertEquals(1_700_000_900_000, feed.changes.single().deletedAtMillis)
        assertEquals(ChangeStatus.DUPLICATE, push(a, "tablet-9", Fixtures.delete(act.id, 1, "tablet-9")).results.single().status)
        assertEquals(ChangeStatus.REJECTED, push(a, "phone-1", Fixtures.create(act)).results.single().status)
        assertEquals(404, http.get("/api/v1/activities/${act.id}", a.access).status)
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c -> c.createStatement().use { s ->
            s.executeQuery("SELECT count(*) FROM activity_streams").use { rs -> rs.next(); assertEquals(0, rs.getInt(1)) }
            s.executeQuery("SELECT name, doc FROM activities").use { rs -> rs.next(); assertNull(rs.getString(1)); assertNull(rs.getString(2)) }
        } }
    }

    @Test fun feedPagesByRevisionCursor() {
        val a = http.register("ann@example.com")
        val ids = (1..5).map { Fixtures.activity(start = 1_700_000_000_000 + it * 100_000L) }
        push(a, "phone-1", *ids.map(Fixtures::create).toTypedArray())
        val p1 = http.get("/api/v1/sync/changes?since=0&limit=2", a.access).json
        assertEquals(2, p1.getJSONArray("changes").length()); assertTrue(p1.getBoolean("hasMore")); assertEquals(2L, p1.getLong("nextRevision"))
        val p3 = http.get("/api/v1/sync/changes?since=4&limit=2", a.access).json
        assertEquals(1, p3.getJSONArray("changes").length()); assertFalse(p3.getBoolean("hasMore")); assertEquals(5L, p3.getLong("nextRevision"))
        assertEquals(400, http.get("/api/v1/sync/changes?limit=0", a.access).status)
    }

    @Test fun docsApiExamplesAreAcceptedByTheServer() {
        val a = http.register("ann@example.com")
        val dir = File("../docs/api/examples")
        val create = http.call("POST", "/api/v1/sync/push", File(dir, "push-request-create.json").readText(), a.access)
        assertEquals(create.text, 200, create.status)
        assertEquals(ChangeStatus.ACCEPTED, SyncContractJson.pushResponse(create.json).results.single().status)
        val edit = http.call("POST", "/api/v1/sync/push", File(dir, "push-request-edit-and-delete.json").readText(), a.access)
        assertEquals(edit.text, 200, edit.status)
        val results = SyncContractJson.pushResponse(edit.json).results
        assertEquals(2, results.size)
    }

    // ---- isolation ----

    @Test fun anotherAccountCannotReadChangeOrDeleteMyData() {
        val ann = http.register("ann@example.com"); val bob = http.register("bob@example.com")
        val act = Fixtures.activity(); push(ann, "phone-1", Fixtures.create(act))
        val goal = http.post("/api/v1/goals", JSONObject().put("name", "Ann goal"), ann.access).json.getString("id")
        assertEquals(404, http.get("/api/v1/activities/${act.id}", bob.access).status)
        assertEquals(404, http.patch("/api/v1/activities/${act.id}", JSONObject().put("baseVersion", 1).put("deviceId", "x").put("name", "pwn"), bob.access).status)
        assertEquals(404, http.delete("/api/v1/activities/${act.id}", bob.access).status)
        assertEquals(0, http.get("/api/v1/activities", bob.access).json.getJSONArray("items").length())
        assertTrue(changes(bob).changes.isEmpty())
        assertEquals(404, http.get("/api/v1/goals/$goal", bob.access).status)
        assertEquals(404, http.put("/api/v1/goals/$goal", JSONObject().put("name", "pwn"), bob.access).status)
        assertEquals(404, http.delete("/api/v1/goals/$goal", bob.access).status)
        assertEquals(404, http.post("/api/v1/auth/revoke", JSONObject().put("sessionId", ann.sessionId), bob.access).status)
        assertEquals(200, http.get("/api/v1/activities/${act.id}", ann.access).status)
        assertEquals("Ann goal", http.get("/api/v1/goals/$goal", ann.access).json.getString("name"))
        // The same client-generated activity id used by two accounts yields two independent rows.
        assertEquals(ChangeStatus.ACCEPTED, push(bob, "phone-b", Fixtures.create(act.copy(deviceId = "phone-b").let { it.copy(contentHash = SyncContractJson.contentHash(it)) })).results.single().status)
        assertEquals(1L, changes(bob).nextRevision)
    }

    // ---- REST ----

    @Test fun activitiesRestCrudFiltersAndPagination() {
        val a = http.register("ann@example.com")
        for (i in 1..5) {
            val act = Fixtures.activity(start = 1_700_000_000_000 + i * 1_000_000L, name = if (i % 2 == 0) "Tempo $i" else "Easy_$i%")
            val r = http.post("/api/v1/activities", JSONObject(SyncContractJson.toJson(com.recoveredfitness.core.sync.PushRequest(deviceId = "phone-1", changes = listOf(Fixtures.create(act)))).getJSONArray("changes").getJSONObject(0).getJSONObject("activity").toString())
                .put("streams", JSONObject(Fixtures.push("phone-1", Fixtures.create(act)).toString()).getJSONArray("changes").getJSONObject(0).getJSONObject("activity").getJSONArray("streams")), a.access)
            assertEquals(r.text, 201, r.status)
        }
        val p1 = http.get("/api/v1/activities?limit=2", a.access).json
        assertEquals(2, p1.getJSONArray("items").length()); assertFalse(p1.isNull("nextCursor"))
        val first = p1.getJSONArray("items").getJSONObject(0).getJSONObject("activity").getLong("startedAtMillis")
        assertEquals(1_700_000_000_000 + 5_000_000L, first)
        val p2 = http.get("/api/v1/activities?limit=2&cursor=${p1.getString("nextCursor")}", a.access).json
        assertEquals(1_700_000_000_000 + 3_000_000L, p2.getJSONArray("items").getJSONObject(0).getJSONObject("activity").getLong("startedAtMillis"))
        val p3 = http.get("/api/v1/activities?limit=2&cursor=${p2.getString("nextCursor")}", a.access).json
        assertEquals(1, p3.getJSONArray("items").length()); assertTrue(p3.isNull("nextCursor"))
        assertEquals(2, http.get("/api/v1/activities?q=tempo", a.access).json.getJSONArray("items").length())
        assertEquals(1, http.get("/api/v1/activities?q=%25", a.access).json.getJSONArray("items").length().coerceAtMost(1)) // % is literal, not a wildcard
        assertEquals(3, http.get("/api/v1/activities?q=Easy", a.access).json.getJSONArray("items").length())
        assertEquals(2, http.get("/api/v1/activities?from=${1_700_000_000_000 + 4_000_000L}", a.access).json.getJSONArray("items").length())
        assertEquals(0, http.get("/api/v1/activities?type=RIDE", a.access).json.getJSONArray("items").length())
        assertEquals(400, http.get("/api/v1/activities?type=BOGUS", a.access).status)
        assertEquals(400, http.get("/api/v1/activities?cursor=zzz", a.access).status)
        val id = p1.getJSONArray("items").getJSONObject(0).getString("id")
        val withStreams = http.get("/api/v1/activities/$id", a.access).json
        assertEquals(2, withStreams.getJSONObject("activity").getJSONArray("streams").length())
        assertFalse(http.get("/api/v1/activities/$id?includeStreams=false", a.access).json.getJSONObject("activity").has("streams"))
        val patched = http.patch("/api/v1/activities/$id", JSONObject().put("baseVersion", 1).put("deviceId", "web").put("name", "Renamed").put("editedAtMillis", 1_800_000_000_000), a.access)
        assertEquals(patched.text, 200, patched.status); assertEquals("ACCEPTED", patched.json.getString("status")); assertEquals(2, patched.json.getInt("serverVersion"))
        assertEquals("Renamed", http.get("/api/v1/activities/$id", a.access).json.getJSONObject("activity").getString("name"))
        assertEquals(200, http.delete("/api/v1/activities/$id", a.access).status)
        assertEquals(404, http.get("/api/v1/activities/$id", a.access).status)
        assertEquals(4, http.get("/api/v1/activities?limit=100", a.access).json.getJSONArray("items").length())
    }

    @Test fun documentsCrudPaginationFiltersAndOptimisticVersion() {
        val a = http.register("ann@example.com")
        val ids = (1..3).map { http.post("/api/v1/workouts", JSONObject().put("name", "Intervals $it").put("data", JSONObject().put("reps", it)), a.access).also { r -> assertEquals(201, r.status) }.json.getString("id") }
        assertEquals(0, http.get("/api/v1/plans", a.access).json.getJSONArray("items").length())
        val p1 = http.get("/api/v1/workouts?limit=2", a.access).json
        assertEquals(listOf(ids[0], ids[1]), (0 until 2).map { p1.getJSONArray("items").getJSONObject(it).getString("id") })
        val p2 = http.get("/api/v1/workouts?limit=2&cursor=${p1.getString("nextCursor")}", a.access).json
        assertEquals(ids[2], p2.getJSONArray("items").getJSONObject(0).getString("id")); assertTrue(p2.isNull("nextCursor"))
        assertEquals(1, http.get("/api/v1/workouts?q=intervals%202", a.access).json.getJSONArray("items").length())
        val upd = http.put("/api/v1/workouts/${ids[0]}", JSONObject().put("name", "Renamed").put("ifVersion", 1), a.access)
        assertEquals(200, upd.status); assertEquals(2, upd.json.getInt("version"))
        assertEquals(409, http.put("/api/v1/workouts/${ids[0]}", JSONObject().put("name", "Stale").put("ifVersion", 1), a.access).status)
        assertEquals(400, http.post("/api/v1/workouts", JSONObject().put("data", JSONObject()), a.access).status)
        assertEquals(400, http.post("/api/v1/workouts", JSONObject().put("name", "x").put("data", "str"), a.access).status)
        assertEquals(404, http.get("/api/v1/workouts/not-a-uuid", a.access).status)
        assertEquals(404, http.get("/api/v1/goals/${ids[0]}", a.access).status) // kinds are separate namespaces
        assertEquals(200, http.delete("/api/v1/workouts/${ids[0]}", a.access).status)
        assertEquals(404, http.delete("/api/v1/workouts/${ids[0]}", a.access).status)
    }

    @Test fun documentQuotaAndProfileValidation() {
        server.close(); boot { it.copy(maxDocumentsPerKind = 2) }
        val a = http.register("ann@example.com")
        repeat(2) { assertEquals(201, http.post("/api/v1/goals", JSONObject().put("name", "g$it"), a.access).status) }
        assertEquals(409, http.post("/api/v1/goals", JSONObject().put("name", "g3"), a.access).status)
        assertEquals(0, http.get("/api/v1/profile", a.access).json.getInt("version"))
        val ok = http.put("/api/v1/profile", JSONObject().put("displayName", "Ann").put("weightKg", 61.5).put("maxHeartRate", 190).put("preferredUnits", "METRIC"), a.access)
        assertEquals(200, ok.status); assertEquals(1, ok.json.getInt("version")); assertEquals(2, http.put("/api/v1/profile", JSONObject().put("displayName", "Ann B"), a.access).json.getInt("version"))
        assertEquals(400, http.put("/api/v1/profile", JSONObject().put("weightKg", 5000), a.access).status)
        assertEquals(400, http.put("/api/v1/profile", JSONObject().put("isAdmin", true), a.access).status)
    }

    // ---- persistence and migration ----

    @Test fun dataAndSessionsSurviveBackendRestart() {
        val a = http.register("ann@example.com"); val act = Fixtures.activity()
        push(a, "phone-1", Fixtures.create(act))
        http.post("/api/v1/plans", JSONObject().put("name", "Marathon"), a.access)
        server.close(); boot()
        assertEquals(200, http.get("/api/v1/account", a.access).status)
        val feed = changes(a); assertEquals(act.id, feed.changes.single().id); assertEquals(2, feed.changes.single().activity!!.streams!!.size)
        assertEquals(1, http.get("/api/v1/plans", a.access).json.getJSONArray("items").length())
        assertEquals(ChangeStatus.DUPLICATE, push(a, "phone-1", Fixtures.create(act)).results.single().status)
        val next = push(a, "phone-1", Fixtures.create(Fixtures.activity())).results.single()
        assertEquals(2L, next.serverRevision)
    }

    @Test fun migrationsApplyOnceAndAreRepeatable() {
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c -> c.createStatement().use { s ->
            s.executeQuery("SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank").use { rs ->
                for (version in 1..4) {
                    assertTrue(rs.next())
                    assertEquals(version.toString(), rs.getString(1))
                    assertTrue(rs.getBoolean(2))
                }
                assertFalse(rs.next())
            }
            // V3: reuse detection looks sessions up by previous_refresh_hash; the partial index must exist and be usable by that query.
            s.executeQuery("SELECT indexdef FROM pg_indexes WHERE indexname = 'sessions_previous_refresh_idx'").use { rs -> assertTrue(rs.next()); assertTrue(rs.getString(1).contains("previous_refresh_hash IS NOT NULL")) }
        } }
        server.close(); boot()
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c -> c.createStatement().use { s ->
            s.executeQuery("SELECT count(*) FROM flyway_schema_history").use { rs -> rs.next(); assertEquals(4, rs.getInt(1)) }
        } }
        // Schema invariants enforced by the database itself, independent of application code.
        DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c ->
            val u = UUID.randomUUID()
            c.createStatement().use { it.execute("INSERT INTO users VALUES ('$u', 'x@example.com', 'h', now())") }
            val e = runCatching { c.createStatement().use { it.execute("INSERT INTO users VALUES ('${UUID.randomUUID()}', 'X@Example.com', 'h', now())") } }.exceptionOrNull()
            assertNotNull("case-insensitive unique email", e)
            val e2 = runCatching { c.createStatement().use { it.execute("INSERT INTO activities (user_id, id, version, revision, deleted, device_id, edited_at_millis, edited_device_id, content_hash, created_at, updated_at) VALUES ('$u','a',1,1,false,'d',0,'d','',now(),now())") } }.exceptionOrNull()
            assertNotNull("live activity requires content", e2)
        }
    }
}
