package com.recoveredfitness.backend

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendMaintenanceTest {
    @Test fun compactionRetainsFeedHistoryAndRetiredIdsAndPrunesOnlyInactiveSessions() {
        val clock = Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC)
        BackendServer(Pg.config(Pg.freshDatabase()), clock).start().use { server ->
            val http = Client("http://127.0.0.1:${server.port}")
            val account = http.register("maintenance@example.com")
            val otherSession = http.login("maintenance@example.com")
            val activity = UUID.randomUUID().toString()
            val workout = UUID.randomUUID().toString()
            val body = JSONObject().put("id", workout).put("name", "Private workout")
            assertEquals(201, http.post("/api/v1/workouts", body, account.access).status)
            assertEquals(200, http.delete("/api/v1/workouts/$workout", account.access).status)
            val tombstone = JSONObject().put("id", activity).put("deviceId", "fixture").put("baseVersion", 0).put("version", 1).put("deleted", true)
            val request = JSONObject().put("schemaVersion", 1).put("deviceId", "fixture").put("changes", org.json.JSONArray().put(tombstone))
            assertEquals("ACCEPTED", http.post("/api/v1/sync/push", request, account.access).json.getJSONArray("results").getJSONObject(0).getString("status"))
            assertEquals(200, http.post("/api/v1/auth/logout", JSONObject(), otherSession.access).status)
            server.db.tx { connection ->
                connection.createStatement().use {
                    it.executeUpdate("UPDATE activities SET updated_at='2026-08-01' WHERE deleted")
                    it.executeUpdate("UPDATE user_documents SET updated_at='2026-08-01' WHERE deleted")
                    it.executeUpdate("UPDATE sessions SET revoked_at='2026-08-01' WHERE revoked_at IS NOT NULL")
                }
            }
            val maintenance = BackendMaintenance(server.db, clock)
            assertEquals(BackendMaintenance.Counts(1, 1, 1), maintenance.runBatch())
            assertEquals(BackendMaintenance.Counts(0, 0, 0), maintenance.runBatch())
            assertEquals(200, http.get("/api/v1/account", account.access).status)
            assertEquals(401, http.get("/api/v1/account", otherSession.access).status)
            val historical = http.get("/api/v1/sync/changes?since=0&limit=1", account.access).json.getJSONArray("changes").getJSONObject(0)
            assertTrue(historical.getBoolean("deleted"))
            assertEquals(activity, historical.getString("id"))
            assertEquals(1, historical.getInt("version"))
            assertEquals("DUPLICATE", http.post("/api/v1/sync/push", request, account.access).json.getJSONArray("results").getJSONObject(0).getString("status"))
            val old = Fixtures.activity(id = activity)
            val stale = com.recoveredfitness.core.sync.SyncContractJson.toJson(
                com.recoveredfitness.core.sync.PushRequest(deviceId = old.deviceId, changes = listOf(Fixtures.create(old))))
            val replay = http.post("/api/v1/sync/push", stale, account.access).json.getJSONArray("results").getJSONObject(0)
            assertEquals("REJECTED", replay.getString("status"))
            assertEquals(404, http.get("/api/v1/activities/$activity", account.access).status)
            val doc = http.get("/api/v1/sync/documents?since=0&limit=1", account.access).json.getJSONArray("changes").getJSONObject(0)
            assertEquals(workout, doc.getString("id"))
            assertTrue(doc.getBoolean("deleted"))
            assertFalse(doc.has("name"))
            assertFalse(doc.has("data"))
            assertEquals(409, http.post("/api/v1/workouts", body, account.access).status)
        }
    }

    @Test fun batchesRespectLimitAndExpiryRequiresBothTokensToExpire() {
        val clock = Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC)
        BackendServer(Pg.config(Pg.freshDatabase()), clock).start().use { server ->
            val http = Client("http://127.0.0.1:${server.port}")
            val live = http.register("limits@example.com")
            val partial = http.login("limits@example.com")
            repeat(2) { index ->
                val account = http.login("limits@example.com")
                server.db.tx { conn ->
                    conn.prepareStatement("UPDATE sessions SET access_expires_at='2026-09-30', refresh_expires_at='2026-09-30' WHERE id=?").use {
                        it.setObject(1, UUID.fromString(account.sessionId))
                        assertEquals(1, it.executeUpdate())
                    }
                }
                val created = http.post("/api/v1/workouts", JSONObject().put("name", "Fixture $index"), live.access)
                assertEquals(201, created.status)
                assertEquals(200, http.delete("/api/v1/workouts/${created.json.getString("id")}", live.access).status)
            }
            server.db.tx { conn ->
                conn.createStatement().use { it.executeUpdate("UPDATE user_documents SET updated_at='2026-08-01' WHERE deleted") }
                conn.prepareStatement("UPDATE sessions SET refresh_expires_at='2026-09-30' WHERE id=?").use {
                    it.setObject(1, UUID.fromString(partial.sessionId))
                    assertEquals(1, it.executeUpdate())
                }
            }
            val maintenance = BackendMaintenance(server.db, clock)
            repeat(2) { assertEquals(BackendMaintenance.Counts(0, 1, 1), maintenance.runBatch(limit = 1)) }
            assertEquals(BackendMaintenance.Counts(0, 0, 0), maintenance.runBatch(limit = 1))
            assertEquals(200, http.get("/api/v1/account", partial.access).status)
            val feed = http.get("/api/v1/sync/documents?since=0&limit=2", live.access).json.getJSONArray("changes")
            assertEquals(listOf(2L, 4L), (0..1).map { feed.getJSONObject(it).getLong("revision") })
        }
    }

}
