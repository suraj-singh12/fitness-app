package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.SyncContractJson
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Cross-account access to every owner-scoped route, and deletion of synchronized data with the account kept (docs/architecture/synchronization-semantics.md). */
class AccountIsolationTest {
    private lateinit var jdbc: String
    private lateinit var server: BackendServer
    private lateinit var http: Client

    @Before fun setUp() { jdbc = Pg.freshDatabase(); server = BackendServer(Pg.config(jdbc)).start(); http = Client("http://127.0.0.1:${server.port}") }
    @After fun tearDown() { server.close() }

    private fun push(a: Account, vararg c: com.recoveredfitness.core.sync.ChangeDto) =
        http.post("/api/v1/sync/push", Fixtures.push("phone-1", *c), a.access).also { assertEquals(it.text, 200, it.status) }.let { SyncContractJson.pushResponse(it.json) }
    private fun feed(a: Account, since: Long = 0) = http.get("/api/v1/sync/changes?since=$since&limit=100", a.access).also { assertEquals(200, it.status) }.json
    private fun docFeed(a: Account, since: Long = 0) = http.get("/api/v1/sync/documents?since=$since&limit=100", a.access).also { assertEquals(200, it.status) }.json
    private fun n(j: JSONObject) = j.getJSONArray("changes").length()
    private fun doc(a: Account, kind: String, name: String) = http.post("/api/v1/$kind", JSONObject().put("name", name).put("data", JSONObject().put("sport", "RUN").put("blocks", org.json.JSONArray())), a.access).also { assertEquals(it.text, 201, it.status) }.json.getString("id")

    @Test fun workoutsPlansProfileAndFeedsOfAnotherAccountAreNeverReachable() {
        val ann = http.register("ann@example.com"); val bob = http.register("bob@example.com")
        val w = doc(ann, "workouts", "Ann workout"); val p = doc(ann, "plans", "Ann plan")
        assertEquals(200, http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 190).put("ifVersion", 0), ann.access).status)
        for (kind in listOf("workouts" to w, "plans" to p)) {
            assertEquals(404, http.get("/api/v1/${kind.first}/${kind.second}", bob.access).status)
            assertEquals(404, http.put("/api/v1/${kind.first}/${kind.second}", JSONObject().put("name", "pwn").put("data", JSONObject()).put("ifVersion", 1), bob.access).status)
            assertEquals(404, http.delete("/api/v1/${kind.first}/${kind.second}", bob.access).status)
            assertEquals(0, http.get("/api/v1/${kind.first}", bob.access).json.getJSONArray("items").length())
        }
        assertEquals(0, http.get("/api/v1/profile", bob.access).json.getInt("version"))
        assertEquals(0, n(docFeed(bob))); assertEquals(0, n(feed(bob)))
        assertEquals("Ann workout", http.get("/api/v1/workouts/$w", ann.access).json.getString("name"))
        assertEquals(1, http.get("/api/v1/auth/sessions", bob.access).json.getJSONArray("sessions").length())
        assertEquals(bob.userId, http.get("/api/v1/account", bob.access).json.getString("id"))
    }

    @Test fun deletingSynchronizedDataNeedsThePasswordKeepsTheAccountAndTellsOtherDevices() {
        val ann = http.register("ann@example.com"); val bob = http.register("bob@example.com")
        val a1 = Fixtures.activity(); val a2 = Fixtures.activity()
        push(ann, Fixtures.create(a1), Fixtures.create(a2)); push(bob, Fixtures.create(Fixtures.activity()))
        doc(ann, "workouts", "W"); doc(ann, "plans", "P")
        http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 190).put("ifVersion", 0), ann.access)
        val cursor = feed(ann).getLong("nextRevision"); val docCursor = docFeed(ann).getLong("nextRevision")
        assertEquals(403, http.delete("/api/v1/sync/data", ann.access, JSONObject().put("password", "wrong password!!")).status)
        assertEquals(2, feed(ann).getJSONArray("changes").length())
        assertEquals(401, http.delete("/api/v1/sync/data", null, JSONObject().put("password", ann.password)).status)

        val r = http.delete("/api/v1/sync/data", ann.access, JSONObject().put("password", ann.password))
        assertEquals(r.text, 200, r.status)
        assertEquals(2, r.json.getInt("deletedActivities")); assertEquals(2, r.json.getInt("deletedDocuments")); assertTrue(r.json.getBoolean("profileCleared"))

        // Another device that already pulled to the old cursors learns about every deletion.
        val tomb = feed(ann, cursor).getJSONArray("changes")
        assertEquals(2, tomb.length()); for (i in 0 until 2) { assertTrue(tomb.getJSONObject(i).getBoolean("deleted")); assertEquals(2, tomb.getJSONObject(i).getInt("version")) }
        assertTrue(tomb.getJSONObject(0).getLong("revision") > cursor)
        val docTomb = docFeed(ann, docCursor).getJSONArray("changes")
        assertEquals(3, docTomb.length()); assertEquals(2, (0 until 3).count { docTomb.getJSONObject(it).getBoolean("deleted") })
        assertEquals(0, http.get("/api/v1/activities", ann.access).json.getJSONArray("items").length())
        assertEquals(0, http.get("/api/v1/workouts", ann.access).json.getJSONArray("items").length())

        // Streams and content are gone from the database, the account and its session still work, and another account is untouched.
        java.sql.DriverManager.getConnection(jdbc, Pg.user, Pg.password).use { c ->
            fun count(sql: String) = c.createStatement().use { s -> s.executeQuery(sql).use { rs -> rs.next(); rs.getInt(1) } }
            assertTrue(count("SELECT count(*) FROM activity_streams WHERE user_id = '${bob.userId}'") > 0)
            assertEquals(0, count("SELECT count(*) FROM activity_streams WHERE user_id = '${ann.userId}'"))
            assertEquals(0, count("SELECT count(*) FROM activities WHERE user_id = '${ann.userId}' AND NOT deleted"))
            assertEquals(0, count("SELECT count(*) FROM activities WHERE user_id = '${ann.userId}' AND (doc IS NOT NULL OR name IS NOT NULL)"))
        }
        assertEquals(1, n(feed(bob))); assertFalse(feed(bob).getJSONArray("changes").getJSONObject(0).getBoolean("deleted"))
        assertEquals(200, http.get("/api/v1/account", ann.access).status)

        // Repeating the call is harmless, and the account can sync again with revisions that keep increasing.
        assertEquals(0, http.delete("/api/v1/sync/data", ann.access, JSONObject().put("password", ann.password)).json.getInt("deletedActivities"))
        val again = Fixtures.activity()
        assertEquals(ChangeStatus.ACCEPTED, push(ann, Fixtures.create(again)).results.single().status)
        assertTrue(feed(ann, cursor).getJSONArray("changes").getJSONObject(2).getLong("revision") > tomb.getJSONObject(1).getLong("revision"))
    }

    @Test fun deletingAccountLeavesOtherAccountsAndFreesTheEmail() {
        val ann = http.register("ann@example.com"); val bob = http.register("bob@example.com")
        push(ann, Fixtures.create(Fixtures.activity())); push(bob, Fixtures.create(Fixtures.activity()))
        assertEquals(200, http.delete("/api/v1/account", ann.access, JSONObject().put("password", ann.password)).status)
        assertEquals(1, n(feed(bob)))
        assertEquals(201, http.post("/api/v1/auth/register", JSONObject().put("email", "ann@example.com").put("password", "correct horse battery")).status)
    }
}
