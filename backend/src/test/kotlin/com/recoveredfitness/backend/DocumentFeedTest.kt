package com.recoveredfitness.backend

import java.sql.DriverManager
import java.util.UUID
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The change feed for goals, workouts, plans and the profile, on a real PostgreSQL (docs/operations/backend-development.md). */
class DocumentFeedTest {
    private lateinit var jdbc: String
    private lateinit var server: BackendServer
    private lateinit var http: Client

    @Before fun setUp() { jdbc = Pg.freshDatabase(); server = BackendServer(Pg.config(jdbc)).start(); http = Client("http://127.0.0.1:${server.port}") }
    @After fun tearDown() { server.close() }

    private fun feed(a: Account, since: Long = 0, limit: Int = 100) = http.get("/api/v1/sync/documents?since=$since&limit=$limit", a.access).also { assertEquals(it.text, 200, it.status) }.json
    private fun entries(j: JSONObject) = (0 until j.getJSONArray("changes").length()).map { j.getJSONArray("changes").getJSONObject(it) }
    private fun workout(a: Account, name: String, id: String = UUID.randomUUID().toString()) =
        http.post("/api/v1/workouts", JSONObject().put("id", id).put("name", name).put("data", JSONObject().put("sport", "TRAIL_RUN").put("blocks", org.json.JSONArray())), a.access).also { assertEquals(it.text, 201, it.status) }.json

    @Test fun everyWriteAppearsOnTheFeedInRevisionOrderWithKindsAndTombstones() {
        val a = http.register("feed@example.com")
        assertEquals(0, entries(feed(a)).size)
        val w = workout(a, "Hills")
        val plan = http.post("/api/v1/plans", JSONObject().put("name", "Base").put("data", JSONObject().put("entries", org.json.JSONArray())), a.access).json
        val goalId = UUID.nameUUIDFromBytes("recovered-fitness:goal:weekly-distance".toByteArray()).toString()
        http.post("/api/v1/goals", JSONObject().put("id", goalId).put("name", "Weekly distance").put("data", JSONObject().put("targetValue", 30000)), a.access)
        http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 188).put("sex", "FEMALE").put("ftpWatts", 240).put("thresholdPaceSecondsPerKm", 300), a.access)
        http.put("/api/v1/workouts/${w.getString("id")}", JSONObject().put("name", "Hills 2").put("data", JSONObject().put("sport", "RUN")).put("ifVersion", 1), a.access)
        assertEquals(200, http.delete("/api/v1/plans/${plan.getString("id")}", a.access).status)

        val all = entries(feed(a))
        // The feed reports the latest state of each document, like the activity feed: the first workout and plan revisions were superseded.
        assertEquals(listOf(3L, 4L, 5L, 6L), all.map { it.getLong("revision") })
        assertEquals(listOf("goal", "profile", "workout", "plan"), all.map { it.getString("kind") })
        val latestWorkout = all[2]
        assertEquals("Hills 2", latestWorkout.getString("name")); assertEquals(2, latestWorkout.getInt("version")); assertFalse(latestWorkout.getBoolean("deleted"))
        val tombstone = all[3]
        assertTrue(tombstone.getBoolean("deleted")); assertFalse(tombstone.has("data")); assertEquals(2, tombstone.getInt("version")); assertEquals(plan.getString("id"), tombstone.getString("id"))
        val profile = all[1]
        assertEquals("profile", profile.getString("id")); assertEquals(188, profile.getJSONObject("data").getInt("maxHeartRate")); assertEquals("FEMALE", profile.getJSONObject("data").getString("sex"))
    }

    @Test fun cursorPagingResumesWithoutGapsOrRepeats() {
        val a = http.register("page@example.com")
        repeat(5) { workout(a, "W$it") }
        val first = feed(a, 0, 2)
        assertEquals(2, entries(first).size); assertTrue(first.getBoolean("hasMore")); assertEquals(2L, first.getLong("nextRevision"))
        val second = feed(a, first.getLong("nextRevision"), 2)
        val third = feed(a, second.getLong("nextRevision"), 2)
        assertEquals(listOf(3L, 4L), entries(second).map { it.getLong("revision") }); assertEquals(listOf(5L), entries(third).map { it.getLong("revision") }); assertFalse(third.getBoolean("hasMore"))
        assertEquals("an empty page keeps the cursor", 5L, feed(a, 5).getLong("nextRevision"))
        assertEquals(400, http.get("/api/v1/sync/documents?since=-1", a.access).status)
        assertEquals(400, http.get("/api/v1/sync/documents?limit=0", a.access).status)
        assertEquals(401, http.get("/api/v1/sync/documents").status)
    }

    @Test fun rejectedWritesKeepRevisionsContiguousAndDeletedIdsStayRetired() {
        val a = http.register("rev@example.com")
        val w = workout(a, "One"); val id = w.getString("id")
        assertEquals(409, http.put("/api/v1/workouts/$id", JSONObject().put("name", "Stale").put("ifVersion", 7), a.access).status)
        assertEquals(404, http.put("/api/v1/workouts/${UUID.randomUUID()}", JSONObject().put("name", "Nope"), a.access).status)
        assertEquals(409, http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 180).put("ifVersion", 3), a.access).status)
        assertEquals("failed writes leave no gap", 2L, workout(a, "Two").getLong("revision"))
        assertEquals(200, http.delete("/api/v1/workouts/$id", a.access).status)
        assertEquals(404, http.get("/api/v1/workouts/$id", a.access).status)
        assertEquals("a deleted document is not listed", 1, http.get("/api/v1/workouts", a.access).json.getJSONArray("items").length())
        val oldId = JSONObject().put("id", id).put("name", "Old offline copy").put("data", JSONObject())
        val rejected = http.post("/api/v1/workouts", oldId, a.access)
        assertEquals(409, rejected.status)
        assertEquals("deleted", rejected.json.getJSONObject("error").getString("code"))
        val next = workout(a, "New workout")
        assertEquals(1, next.getInt("version"))
        assertEquals(4L, next.getLong("revision"))
        val deletion = entries(feed(a, 2, 1)).single()
        assertEquals(id, deletion.getString("id"))
        assertTrue(deletion.getBoolean("deleted"))
    }

    @Test fun profileWritesAreConditionalAndIncludeTheRevision() {
        val a = http.register("prof@example.com")
        assertEquals(200, http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 190).put("ifVersion", 0), a.access).status)
        assertEquals(409, http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 191).put("ifVersion", 0), a.access).status)
        val r = http.put("/api/v1/profile", JSONObject().put("maxHeartRate", 192).put("ifVersion", 1), a.access)
        assertEquals(2, r.json.getInt("version")); assertEquals(2L, r.json.getLong("revision"))
        assertEquals(400, http.put("/api/v1/profile", JSONObject().put("sex", "OTHER"), a.access).status)
        assertEquals(400, http.put("/api/v1/profile", JSONObject().put("ifVersion", -1), a.access).status)
        assertEquals(1, entries(feed(a)).size)
    }

    @Test fun quotaIgnoresTombstonesAndFeedsAreIsolatedPerAccount() {
        server.close(); server = BackendServer(Pg.config(jdbc) { it.copy(maxDocumentsPerKind = 2) }).start(); http = Client("http://127.0.0.1:${server.port}")
        val a = http.register("q1@example.com"); val b = http.register("q2@example.com")
        val w1 = workout(a, "A1"); workout(a, "A2")
        assertEquals(409, http.post("/api/v1/workouts", JSONObject().put("name", "A3").put("data", JSONObject()), a.access).status)
        http.delete("/api/v1/workouts/${w1.getString("id")}", a.access)
        assertEquals("a deleted document frees quota", 201, http.post("/api/v1/workouts", JSONObject().put("name", "A3").put("data", JSONObject()), a.access).status)
        assertEquals(0, entries(feed(b)).size)
        assertEquals(404, http.get("/api/v1/workouts/${w1.getString("id")}", b.access).status)
        workout(b, "B1")
        assertEquals(1, entries(feed(b)).size); assertEquals(1L, entries(feed(b))[0].getLong("revision"))
    }

    @Test fun v2MigrationRunsOnADatabaseThatAlreadyHasDocumentsAndProfiles() {
        // Apply V1 only (through Flyway with a target), insert documents and a profile, then migrate to V2 and read them through the feed.
        val db = Pg.freshDatabase()
        val flyway = org.flywaydb.core.Flyway.configure().dataSource(db, Pg.user, Pg.password).locations("classpath:db/migration").target("1").load()
        flyway.migrate()
        val user = UUID.randomUUID()
        DriverManager.getConnection(db, Pg.user, Pg.password).use { c ->
            c.createStatement().use { s ->
                s.execute("INSERT INTO users (id, email, password_hash, created_at) VALUES ('$user', 'mig@example.com', 'x', now())")
                s.execute("INSERT INTO user_documents (user_id, kind, id, name, data, version, created_at, updated_at) VALUES ('$user','workout','${UUID.randomUUID()}','Old W','{\"a\":1}',1,'2024-01-01T10:00:00Z','2024-01-01T10:00:00Z'), ('$user','plan','${UUID.randomUUID()}','Old P','{}',3,'2024-01-02T10:00:00Z','2024-01-05T10:00:00Z')")
                s.execute("INSERT INTO profiles (user_id, data, version, updated_at) VALUES ('$user', '{\"maxHeartRate\":190}', 2, '2024-01-03T10:00:00Z')")
            }
        }
        org.flywaydb.core.Flyway.configure().dataSource(db, Pg.user, Pg.password).locations("classpath:db/migration").load().migrate()
        DriverManager.getConnection(db, Pg.user, Pg.password).use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT 'doc' AS t, kind AS k, revision FROM user_documents UNION ALL SELECT 'profile', 'profile', revision FROM profiles ORDER BY 3").use { rs ->
                    val seen = ArrayList<Pair<String, Long>>(); while (rs.next()) seen += rs.getString(2) to rs.getLong(3)
                    assertEquals(listOf("workout" to 1L, "plan" to 2L, "profile" to 3L), seen)
                }
                s.executeQuery("SELECT last_doc_revision FROM sync_counters WHERE user_id = '$user'").use { rs -> rs.next(); assertEquals(3L, rs.getLong(1)) }
            }
        }
    }
}
