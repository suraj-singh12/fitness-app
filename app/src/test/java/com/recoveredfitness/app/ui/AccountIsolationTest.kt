package com.recoveredfitness.app.ui

import androidx.work.ListenableWorker
import com.recoveredfitness.app.sync.SyncWorker
import com.recoveredfitness.core.sync.ActivityDtoMapper
import com.recoveredfitness.core.sync.ChangeResult
import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.ChangesResponse
import com.recoveredfitness.core.sync.FeedEntry
import com.recoveredfitness.core.sync.HttpSyncTransport
import com.recoveredfitness.core.sync.InMemoryTokenStore
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.PushResponse
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.SyncTransport
import com.recoveredfitness.core.sync.TransportResult
import com.recoveredfitness.core.sync.TokenStore
import com.recoveredfitness.app.sync.SyncCoordinator
import com.recoveredfitness.app.sync.SyncSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Regression tests for account and server isolation: multiple accounts, different servers, failed or interrupted sign in, pending sync, logout,
 * account deletion, synchronized-data deletion and anonymous activities. The server is a MockWebServer that issues per-email tokens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountIsolationTest {
    private lateinit var server: MockWebServer
    private val seen = mutableListOf<String>()
    private lateinit var tokens: MemoryTokens
    private lateinit var container: AppContainer
    private lateinit var vm: YouViewModel
    private var deletePassword = "correct-password"
    private val url get() = server.url("/").toString().trimEnd('/').replace("localhost", "127.0.0.1")

    private class Fake : SyncTransport {
        val sent = ArrayList<PushRequest>(); var feed: List<FeedEntry> = emptyList()
        override fun push(request: PushRequest): TransportResult<PushResponse> { sent += request; return TransportResult.Ok(PushResponse(results = request.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, it.version, 1) })) }
        override fun changes(sinceRevision: Long, limit: Int) = TransportResult.Ok(ChangesResponse(changes = feed.filter { it.revision > sinceRevision }, nextRevision = feed.maxOfOrNull { it.revision } ?: sinceRevision, hasMore = false))
        override fun refreshSession() = false
    }

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/v1/auth/login" -> {
                    val body = request.body.readUtf8(); val email = Regex("\"email\":\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: "?"
                    seen += "login:$email"
                    if (body.contains("wrong")) MockResponse().setResponseCode(401).setBody("""{"error":"bad"}""") else MockResponse().setBody("""{"accessToken":"acc-$email","refreshToken":"ref-$email"}""")
                }
                "/api/v1/auth/logout" -> { seen += "logout:" + request.getHeader("Authorization"); MockResponse().setBody("""{"loggedOut":true}""") }
                "/api/v1/account", "/api/v1/sync/data" -> {
                    val ok = request.body.readUtf8().contains("\"password\":\"$deletePassword\"")
                    seen += "${request.method}:${request.path}:${if (ok) "ok" else "refused"}"
                    if (ok) MockResponse().setBody("""{"deleted":true}""") else MockResponse().setResponseCode(403).setBody("""{"error":{"code":"forbidden"}}""")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        tokens = MemoryTokens(); container = UiTestSupport.freshContainer(tokens)
        vm = YouViewModel(container, 2025) { u, t -> HttpSyncTransport(u, t) }
    }
    @After fun tearDown() { server.shutdown() }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun signIn(email: String, password: String = "correct-password", base: String = url) { vm.signIn(base, email, password, false); idle() }
    private fun save(id: String) { container.activities.saveActivity(UiTestSupport.run(id)) }
    private fun queued(id: String) = container.sync.outbox.latestVersion(id)

    @Test fun `signing in does not upload activities that were on the device and the offer lists them`() {
        save("local1"); save("local2")
        signIn("a@example.org")
        assertEquals(0, container.sync.outbox.counts().pending)
        val offer = vm.state.value.sync.offer!!
        assertEquals(2, offer.activities); assertTrue(offer.withLocation >= 0)
        assertTrue(vm.state.value.sync.message!!.contains("Nothing has been uploaded"))
    }

    @Test fun `declining the offer uploads nothing and the activities stay visible and local`() {
        save("local1"); signIn("a@example.org")
        vm.declineMigration(); idle()
        assertNull(vm.state.value.sync.offer); assertEquals(0, container.sync.outbox.counts().pending)
        assertNotNull(container.activities.loadActivity("local1")); assertEquals(1, vm.state.value.sync.localOnly)
        val t = Fake(); container.sync.runOnce(t); assertTrue(t.sent.isEmpty())
    }

    @Test fun `confirming the offer queues the local activities once, records consent and a rerun does not duplicate`() {
        save("local1"); save("local2"); signIn("a@example.org")
        vm.confirmMigration(false); idle()
        assertEquals(2, container.sync.outbox.counts().pending); assertEquals(1, container.sync.membership.consentCount())
        val t = Fake()
        assertEquals(2, container.sync.runOnce(t).accepted)
        assertEquals(0, container.sync.runOnce(t).accepted); assertEquals(2, t.sent.sumOf { it.changes.size })
        vm.confirmMigration(false); idle() // asking again finds nothing local-only
        assertEquals(0, container.sync.outbox.counts().pending)
    }

    @Test fun `an activity recorded while signed in with sync on goes to that account and one recorded before sign in does not`() {
        save("before"); container.sync.onActivitySaved("before")
        assertEquals(0, container.sync.outbox.counts().pending)
        signIn("a@example.org")
        save("during"); container.sync.onActivitySaved("during")
        assertEquals(1, container.sync.outbox.counts().pending); assertEquals(1, queued("during")); assertNull(queued("before"))
    }

    @Test fun `switching accounts never queues the previous account's activities for the new one`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        val t = Fake(); container.sync.runOnce(t); assertEquals(1, t.sent.size)
        signIn("b@example.org")
        assertEquals(0, container.sync.outbox.counts().pending); assertNull(queued("a1"))
        assertNull("account A's activity is not offered to account B", vm.state.value.sync.offer)
        assertEquals(0, container.sync.previewLocalMigration().activities)
        val tb = Fake(); container.sync.runOnce(tb); assertTrue(tb.sent.isEmpty())
        assertNotNull("still visible on the device", container.activities.loadActivity("a1"))
    }

    @Test fun `pending changes of the previous account survive a switch and are intact on return`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        assertEquals(1, container.sync.outbox.counts().pending)
        signIn("b@example.org")
        assertEquals(0, container.sync.outbox.counts().pending)
        val t = Fake(); container.sync.runOnce(t); assertTrue("A's queue is not sent to B's server session", t.sent.isEmpty())
        signIn("a@example.org")
        assertEquals(1, container.sync.outbox.counts().pending)
        assertEquals(1, container.sync.runOnce(t).accepted)
    }

    @Test fun `interrupted credential replacement leaves sync disabled and preserves the old account queue`() {
        signIn("a@example.org")
        save("pending"); container.sync.onActivitySaved("pending")
        val oldKey = container.syncSettings.accountKey
        val failing = object : TokenStore {
            override var accessToken: String?
                get() = tokens.accessToken
                set(value) { tokens.accessToken = value }
            override var refreshToken: String?
                get() = tokens.refreshToken
                set(_) { error("storage interrupted") }
        }
        val switching = SyncCoordinator(container.database, SyncSettings(container.context), failing, {})
        val newKey = switching.accountKeyFor(url, "b@example.org")
        assertTrue(runCatching {
            switching.replaceSession(url, newKey, InMemoryTokenStore("acc-b", "ref-b"))
        }.isFailure)
        assertFalse(SyncSettings(container.context).enabled)
        assertEquals(oldKey, container.syncSettings.accountKey)
        val transport = Fake()
        assertEquals("sync is off", container.sync.runOnce(transport).detail)
        assertTrue(transport.sent.isEmpty())
        assertEquals(1, container.sync.outbox.counts().pending)
    }

    @Test fun `consent shown for a previous account cannot queue data into the replacement account`() {
        save("local")
        signIn("a@example.org")
        val account = container.syncSettings.accountKey!!
        container.sync.replaceSession(url, container.sync.accountKeyFor(url, "b@example.org"),
            InMemoryTokenStore("acc-b", "ref-b"))
        assertTrue(runCatching { container.sync.migrateLocalData(expectedAccountKey = account) }.isFailure)
        assertEquals(0, container.sync.outbox.counts().pending)
        assertEquals(1, container.sync.previewLocalMigration().activities)
    }

    @Test fun `account switch waits for a running sync from another coordinator before changing its credentials`() {
        signIn("a@example.org")
        save("pending"); container.sync.onActivitySaved("pending")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val switching = CountDownLatch(1)
        val worker = SyncCoordinator(container.database, SyncSettings(container.context), tokens, {})
        val fake = Fake()
        val delayed = object : SyncTransport by fake {
            override fun push(request: PushRequest): TransportResult<PushResponse> {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                assertEquals("acc-a@example.org", tokens.accessToken)
                return fake.push(request)
            }
        }
        val threads = Executors.newFixedThreadPool(2)
        try {
            val run = threads.submit<Int> { worker.runOnce(delayed).accepted }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val next = threads.submit {
                switching.countDown()
                container.sync.replaceSession(url, container.sync.accountKeyFor(url, "b@example.org"),
                    InMemoryTokenStore("acc-b", "ref-b"))
            }
            assertTrue(switching.await(5, TimeUnit.SECONDS))
            assertTrue(runCatching { next.get(200, TimeUnit.MILLISECONDS) }.exceptionOrNull() is TimeoutException)
            release.countDown()
            assertEquals(1, run.get(5, TimeUnit.SECONDS))
            next.get(5, TimeUnit.SECONDS)
            assertEquals("acc-b", tokens.accessToken)
            assertEquals(0, container.sync.outbox.counts().pending)
        } finally {
            release.countDown()
            threads.shutdownNow()
        }
    }

    @Test fun `an upgraded version 13 install signing in as a different account does not hand the old queue, versions or memberships to it`() {
        // State of a v13 install after the v14 migration (SchemaMigrationTest proves the migration): sync on, tokens of account A, no account key, rows with scope ''.
        save("a1"); save("local")
        container.tokens.accessToken = "acc-a@example.org"; container.tokens.refreshToken = "ref-a@example.org"
        container.syncSettings.baseUrl = url; container.syncSettings.enabled = true
        val db = container.database.writableDatabase
        db.execSQL("INSERT INTO sync_outbox(scope,activity_id,change_json,state,created_at) VALUES('','a1','{}','PENDING',1)")
        db.execSQL("INSERT INTO sync_versions(scope,activity_id,version) VALUES('','a1',3)")
        db.execSQL("INSERT INTO sync_membership(scope,activity_id,origin,at) VALUES('','a1','LEGACY',1)")
        assertNull(container.syncSettings.accountKey)
        signIn("b@example.org")
        assertEquals("A's pending change is not B's", 0, container.sync.outbox.counts().pending); assertNull(queued("a1"))
        assertFalse("A's activity is not a member of B", container.sync.membership.isMember("a1"))
        val t = Fake(); container.sync.runOnce(t); assertTrue("nothing of A is pushed to B's server", t.sent.isEmpty())
        assertEquals("only the truly local activity is offered", 1, vm.state.value.sync.offer!!.activities)
        fun count(sql: String) = db.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE scope=''")); assertEquals(1, count("SELECT COUNT(*) FROM sync_versions WHERE scope=''"))
        assertEquals(0, count("SELECT COUNT(*) FROM sync_outbox WHERE scope<>''"))
    }

    @Test fun `the same email on a different server is a separate account scope`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        val other = MockWebServer().apply { dispatcher = server.dispatcher; start() }
        try {
            signIn("a@example.org", base = other.url("/").toString().trimEnd('/').replace("localhost", "127.0.0.1"))
            assertEquals(0, container.sync.outbox.counts().pending); assertNull(queued("a1"))
        } finally { other.shutdown() }
    }

    @Test fun `a failed sign in leaves the previous session, queue and data usable`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        signIn("a@example.org", "wrong")
        signIn("b@example.org", "wrong")
        val s = vm.state.value.sync
        assertTrue(s.signedIn); assertTrue(s.enabled); assertEquals("ref-a@example.org", tokens.refreshToken)
        assertTrue(s.message!!.contains("still signed in")); assertEquals(1, container.sync.outbox.counts().pending)
        assertFalse(seen.any { it.startsWith("logout") })
        assertEquals(1, container.sync.runOnce(Fake()).accepted)
    }

    @Test fun `an unreachable server or a crashing transport during a switch leaves the previous session untouched`() {
        signIn("a@example.org")
        signIn("b@example.org", base = "http://127.0.0.1:1")
        assertEquals("ref-a@example.org", tokens.refreshToken); assertTrue(vm.state.value.sync.message!!.contains("still signed in"))
        val crashing = YouViewModel(container, 2025) { u, t -> if (t.refreshToken == null && u.endsWith("1")) error("boom") else HttpSyncTransport(u, t) }
        crashing.signIn("http://127.0.0.1:1", "c@example.org", "correct-password", false); idle()
        assertEquals("ref-a@example.org", tokens.refreshToken); assertEquals(url, container.syncSettings.baseUrl)
        assertTrue(crashing.state.value.sync.message!!.contains("unexpected error"))
    }

    @Test fun `a switch that is abandoned after authentication but before it is committed changes nothing`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        // Authenticating against a candidate store models the first half of a switch. The process dying here never touches the stored session.
        val candidate = com.recoveredfitness.core.sync.InMemoryTokenStore()
        assertNull(HttpSyncTransport(url, candidate).login("b@example.org", "correct-password"))
        assertEquals("ref-b@example.org", candidate.refreshToken)
        assertEquals("ref-a@example.org", tokens.refreshToken); assertEquals(1, container.sync.outbox.counts().pending)
        assertTrue(container.syncSettings.accountKey == container.sync.accountKeyFor(url, "a@example.org"))
    }

    @Test fun `logout keeps activities visible and local and keeps the account queue for a later return`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        vm.signOut(); idle()
        assertFalse(vm.state.value.sync.enabled); assertNotNull(container.activities.loadActivity("a1"))
        val t = Fake(); container.sync.runOnce(t); assertTrue(t.sent.isEmpty())
        signIn("a@example.org")
        assertEquals(1, container.sync.outbox.counts().pending)
        signOut(); signIn("b@example.org")
        assertNull("a kept activity belongs to account A, not to B", vm.state.value.sync.offer)
    }

    private fun signOut(remove: Boolean = false) { vm.signOut(remove); idle() }

    @Test fun `logout with removal deletes only what the server holds and keeps unsent activities as local`() {
        signIn("a@example.org"); save("sent"); container.sync.onActivitySaved("sent")
        container.sync.runOnce(Fake())
        save("unsent"); container.sync.onActivitySaved("unsent")
        save("local-only")
        signOut(remove = true)
        assertNull(container.activities.loadActivity("sent")); assertNotNull(container.activities.loadActivity("unsent")); assertNotNull(container.activities.loadActivity("local-only"))
        assertEquals(0, container.sync.outbox.counts().pending)
        assertTrue(vm.state.value.sync.message!!.contains("1 activities"))
        signIn("a@example.org"); assertEquals(2, vm.state.value.sync.offer!!.activities)
    }

    @Test fun `activities pulled from an account are never offered to or sent to another account`() {
        signIn("a@example.org")
        val dto = ActivityDtoMapper.toDto(UiTestSupport.run("pulled"), emptyList(), "other-device")
        val t = Fake(); t.feed = listOf(FeedEntry(1, "pulled", 1, false, null, dto))
        assertEquals(1, container.sync.runOnce(t).pulled); assertNotNull(container.activities.loadActivity("pulled"))
        signIn("b@example.org")
        assertNull(vm.state.value.sync.offer); assertNull(queued("pulled"))
        val tb = Fake(); tb.feed = listOf(FeedEntry(1, "pulled", 2, true, 1, null)) // B's feed deleting an id it does not own must not delete A's copy
        container.sync.runOnce(tb); assertNotNull(container.activities.loadActivity("pulled"))
    }

    @Test fun `deleting a local-only activity or one of another account sends no deletion to the signed in account`() {
        save("local"); signIn("a@example.org"); container.sync.onDeleted(listOf("local"))
        assertEquals(0, container.sync.outbox.counts().pending)
    }

    @Test fun `account deletion needs the password, a refusal changes nothing and success forgets the account`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        vm.deleteAccount("nope", false); idle()
        assertTrue(vm.state.value.sync.message!!.startsWith("Account was not deleted: password rejected"))
        assertEquals("ref-a@example.org", tokens.refreshToken); assertEquals(1, container.sync.outbox.counts().pending)
        vm.deleteAccount("correct-password", false); idle()
        assertTrue(seen.contains("DELETE:/api/v1/account:ok"))
        assertNull(tokens.refreshToken); assertFalse(vm.state.value.sync.enabled); assertNull(container.syncSettings.accountKey)
        assertNotNull("local data is kept by default", container.activities.loadActivity("a1"))
        signIn("a@example.org"); assertEquals(0, container.sync.outbox.counts().pending)
    }

    @Test fun `account deletion can also remove the account's activities from the device`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1"); container.sync.runOnce(Fake())
        vm.deleteAccount("correct-password", true); idle()
        assertNull(container.activities.loadActivity("a1"))
    }

    @Test fun `synchronized data deletion keeps the account and the device copies and starts the scope from empty`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1"); container.sync.runOnce(Fake()).also { assertEquals(1, it.accepted) }
        vm.deleteSyncedData("nope"); idle()
        assertTrue(vm.state.value.sync.message!!.contains("password rejected")); assertEquals(1, queuedVersion("a1"))
        vm.deleteSyncedData("correct-password"); idle()
        assertTrue(seen.contains("DELETE:/api/v1/sync/data:ok"))
        assertTrue(vm.state.value.sync.signedIn); assertNotNull(container.activities.loadActivity("a1")); assertNull(queued("a1"))
        assertEquals("the device copy is local-only again and can be offered", 1, container.sync.previewLocalMigration().activities)
        val t = Fake(); t.feed = listOf(FeedEntry(5, "a1", 2, true, 1, null))
        container.sync.runOnce(t); assertNotNull("a tombstone for a no longer owned id leaves the device copy alone", container.activities.loadActivity("a1"))
    }
    private fun queuedVersion(id: String) = container.sync.outbox.latestVersion(id)

    @Test fun `documents that existed before sign in are not marked for upload until the user agrees`() {
        container.goals.saveWeeklyDistanceGoal(30_000.0)
        signIn("a@example.org")
        assertEquals("local goal is not dirty", false, container.sync.documents.dirty().any())
        val offer = vm.state.value.sync.offer!!; assertTrue(offer.hasGoal)
        vm.confirmMigration(true); idle()
        assertEquals(1, container.sync.documents.dirty().size)
    }

    @Test fun `training identity is isolated by account and server across edits deletes and sign-out`() {
        val local = com.recoveredfitness.app.data.GoalStore(container.database)
        local.saveWeeklyDistanceGoal(5_000.0)
        signIn("a@example.org")
        val a = container.sync.documents
        val workout = """{"sport":"RUN","blocks":[{"repeats":1,"steps":[{"kind":"WORK","durationSeconds":90}]}]}"""
        val plan = """{"entries":[{"id":"e","date":"2026-09-07","workoutId":"w"}]}"""
        assertTrue(a.applyRemote("workout", "w", "Account A workout", workout, 2))
        assertTrue(a.applyRemote("plan", "p", "Account A plan", plan, 3))
        container.goals.saveWeeklyDistanceGoal(10_000.0)
        container.profile.save(com.recoveredfitness.app.data.AthleteProfile(maxHeartRate = 185))
        signIn("b@example.org")
        assertTrue(container.training.workouts().isEmpty())
        assertTrue(container.training.plans().isEmpty())
        assertNull(container.goals.weeklyDistanceGoal())
        assertNull(container.profile.load().maxHeartRate)
        val b = container.sync.documents
        b.applyRemoteDelete("workout", "w")
        assertTrue(b.applyRemote("workout", "w", "Account B workout", workout, 1))
        signIn("a@example.org")
        assertEquals("Account A workout", container.training.workout("w")?.name)
        assertEquals("Account A plan", container.training.plans().single().name)
        assertEquals(10_000.0, container.goals.weeklyDistanceGoal()?.targetValue)
        assertEquals(185, container.profile.load().maxHeartRate)
        signOut(remove = true)
        assertEquals(5_000.0, container.goals.weeklyDistanceGoal()?.targetValue)
        assertNull(a.version("workout", "w"))
        assertNull(a.version("plan", "p"))
        assertEquals(1, b.version("workout", "w"))
        assertFalse(container.sync.accountKeyFor("https://localhost/Server", "a@example.org") ==
            container.sync.accountKeyFor("https://localhost/server", "a@example.org"))
    }

    @Test fun `legacy recovery stays device only and never replays historical queue or versions`() {
        save("old")
        val db = container.database.writableDatabase
        db.execSQL("INSERT INTO sync_membership(scope,activity_id,origin,at) VALUES('','old','LEGACY',0)")
        db.execSQL("INSERT INTO sync_outbox(scope,activity_id,change_json,created_at) VALUES('','old','{}',0)")
        db.execSQL("INSERT INTO goals(owner,id,period,target_type,target_value,created_at,version,dirty) VALUES('legacy','weekly-distance','weekly','distance_m',8000,0,4,0)")
        signIn("a@example.org")
        assertNull(vm.state.value.sync.offer)
        assertTrue(runCatching { container.sync.recoverLegacyLocally() }.isFailure)
        signOut()
        assertEquals(1 to 1, container.sync.recoverLegacyLocally())
        assertEquals(8_000.0, container.goals.weeklyDistanceGoal()?.targetValue)
        signIn("a@example.org")
        assertTrue(container.sync.documents.dirty().isEmpty())
        assertNull(container.sync.outbox.latestVersion("old"))
        assertTrue(container.sync.runOnce(Fake()).let { it.accepted == 0 })
        assertEquals(1, vm.state.value.sync.offer?.activities)
        assertTrue(vm.state.value.sync.offer?.hasGoal == true)
    }

    @Test fun `the worker retries a limited number of times and then stops`() {
        assertEquals(ListenableWorker.Result.retry(), SyncWorker.resultFor(SyncOutcome.OFFLINE_RETRY, 0))
        assertEquals(ListenableWorker.Result.retry(), SyncWorker.resultFor(SyncOutcome.OFFLINE_RETRY, SyncWorker.MAX_WORKER_ATTEMPTS - 2))
        assertEquals(ListenableWorker.Result.failure(), SyncWorker.resultFor(SyncOutcome.OFFLINE_RETRY, SyncWorker.MAX_WORKER_ATTEMPTS - 1))
        assertEquals(ListenableWorker.Result.success(), SyncWorker.resultFor(SyncOutcome.FAILED_PERMANENTLY_SOME, 0))
        assertEquals(ListenableWorker.Result.success(), SyncWorker.resultFor(SyncOutcome.AUTH_REQUIRED, 0))
    }

    @Test fun `terminal failures are visible and the user can retry them`() {
        signIn("a@example.org"); save("a1"); container.sync.onActivitySaved("a1")
        val forbidden = object : SyncTransport by Fake() {
            override fun push(request: PushRequest) = TransportResult.Fatal("server rejected request with HTTP 409", com.recoveredfitness.core.sync.FailureKind.CONFLICT)
        }
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, container.sync.runOnce(forbidden).outcome)
        vm.refresh(); idle()
        val s = vm.state.value.sync
        assertEquals(1, s.failed); assertTrue(s.failures.single().contains("CONFLICT"))
        assertEquals(1, container.sync.retryFailed()); assertEquals(1, container.sync.outbox.counts().pending)
        assertEquals(1, container.sync.runOnce(Fake()).accepted)
    }
}
