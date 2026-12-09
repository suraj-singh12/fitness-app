package com.recoveredfitness.backend

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.export.ExportedSensorSample
import com.recoveredfitness.core.export.SensorTypes
import com.recoveredfitness.core.sync.ActivityDtoMapper
import com.recoveredfitness.core.sync.Clock
import com.recoveredfitness.core.sync.FeedEntry
import com.recoveredfitness.core.sync.HttpSyncTransport
import com.recoveredfitness.core.sync.InMemorySyncOutbox
import com.recoveredfitness.core.sync.RemoteChangeApplier
import com.recoveredfitness.core.sync.SyncEngine
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.TokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the real client sync engine and HTTP transport against the real backend and PostgreSQL (docs/operations/backend-development.md). */
class SyncClientIntegrationTest {
    private class Tokens(override var accessToken: String? = null, override var refreshToken: String? = null) : TokenStore
    private class Clk(var now: Long = System.currentTimeMillis()) : Clock { override fun nowMillis() = now }

    private fun recorded(id: String): Pair<RecordedActivity, List<ExportedSensorSample>> {
        val start = 1_700_000_000_000
        val points = (0 until 20).map { GeoPoint(start + it * 1000L, 47.0 + it * 0.00003, 8.0, 400.0 + it, 4.0f, 3.0f) }
        val summary = ActivitySummary(id, ActivityType.RUN, start, start + 19_000, ActivityMetrics(19_000, 19_000, 63.0, 19.0, 0.0, 3.3, 3.3, 3.5), emptyList(), "Morning")
        val hr = (0 until 20).map { ExportedSensorSample(start + it * 1000L, SensorTypes.HEART_RATE, 120.0 + it, "bpm") }
        return RecordedActivity(summary, points) to hr
    }

    @Test fun clientQueueDeliversOfflineWorkRefreshesTokensAndSyncsAcrossDevices() {
        val jdbc = Pg.freshDatabase()
        BackendServer(Pg.config(jdbc)).start().use { s ->
            val base = "http://127.0.0.1:${s.port}"
            val http = Client(base)
            http.register("sync@example.com")

            // Device A signs in through the transport, then works offline against an unreachable address.
            val tokensA = Tokens(); val clock = Clk(); val outboxA = InMemorySyncOutbox()
            val transportA = HttpSyncTransport(base, tokensA)
            assertNull(transportA.login("sync@example.com", "correct horse battery", "device A"))
            val (act, hr) = recorded("11111111-1111-4111-8111-111111111111")
            val lap = com.recoveredfitness.core.domain.ActivityLap(1, 10_000, 33.0)
            val withTraining = act.copy(summary = act.summary.copy(sessionRpe = 7), laps = listOf(lap))
            val offline = SyncEngine(outboxA, HttpSyncTransport("http://127.0.0.1:1", tokensA, 500, 500), clock, "device-a")
            offline.enqueueCreate(ActivityDtoMapper.toDto(withTraining, hr, "device-a"))
            val r1 = offline.runOnce()
            assertEquals(SyncOutcome.OFFLINE_RETRY, r1.outcome); assertEquals(1, outboxA.counts().pending)

            // Back online with an expired access token: the engine refreshes once and delivers.
            val staleAccess = tokensA.accessToken
            tokensA.accessToken = "expired-token"
            clock.now += 60_000
            val engineA = SyncEngine(outboxA, transportA, clock, "device-a")
            val r2 = engineA.runOnce()
            assertEquals(SyncOutcome.OK, r2.outcome); assertEquals(1, r2.accepted); assertEquals(0, outboxA.counts().pending)
            assertTrue(tokensA.accessToken != staleAccess && tokensA.accessToken != "expired-token")

            // Idempotency: the same create sent again is a duplicate, not a second activity.
            val replay = SyncEngine(InMemorySyncOutbox(), transportA, clock, "device-a")
            replay.enqueueCreate(ActivityDtoMapper.toDto(act, hr, "device-a")); val r3 = replay.runOnce()
            assertEquals(1, r3.duplicates)

            // Device B pulls the activity, including streams, into its own store.
            val tokensB = Tokens(); val transportB = HttpSyncTransport(base, tokensB); assertNull(transportB.login("sync@example.com", "correct horse battery", "device B"))
            val seen = ArrayList<FeedEntry>(); val outboxB = InMemorySyncOutbox()
            val engineB = SyncEngine(outboxB, transportB, clock, "device-b", RemoteChangeApplier { seen += it })
            val rb = engineB.runOnce()
            assertEquals(1, rb.pulled); assertEquals(act.summary.id, seen.single().id)
            assertEquals(act.summary.metrics.distanceMeters, seen.single().activity!!.summary!!.distanceMeters, 0.0)
            assertTrue(seen.single().activity!!.streams!!.any { it.kind.name == "HEART_RATE" })

            val downloaded = ActivityDtoMapper.fromDto(seen.single().activity!!)!!.first
            assertEquals(7, downloaded.summary.sessionRpe)
            assertEquals(listOf(lap), downloaded.laps)
            val legacy = seen.single().activity!!.copy(name = "Legacy client rename", training = null, editedAtMillis = clock.now)
            engineB.enqueueEdit(legacy)
            assertEquals(1, engineB.runOnce().accepted)
            assertEquals(7, seen.last().activity!!.training?.sessionRpe)
            val clear = seen.last().activity!!.let { it.copy(training = it.training!!.copy(sessionRpe = null), editedAtMillis = clock.now + 1) }
            engineB.enqueueEdit(clear)
            assertEquals(1, engineB.runOnce().accepted)
            assertNull(seen.last().activity!!.training!!.sessionRpe)
            assertEquals(1, seen.last().activity!!.training!!.laps!!.size)
            seen.subList(0, seen.lastIndex).clear()

            // Device B renames, device A deletes: both reach the server, tombstone wins and propagates back.
            val renamed = seen.single().activity!!.copy(name = "Renamed on B", editedAtMillis = clock.now)
            engineB.enqueueEdit(renamed); assertEquals(1, engineB.runOnce().accepted)
            engineA.enqueueDelete(act.summary.id, clock.now)
            val rd = engineA.runOnce(); assertEquals(SyncOutcome.OK, rd.outcome)
            assertEquals(404, http.get("/api/v1/activities/${act.summary.id}", transportBToken(tokensB)).status)
            seen.clear(); engineB.runOnce()
            assertTrue(seen.any { it.id == act.summary.id && it.deleted })
            assertNotNull(outboxB.latestVersion(act.summary.id))
        }
    }

    private fun transportBToken(t: TokenStore) = t.accessToken
}
