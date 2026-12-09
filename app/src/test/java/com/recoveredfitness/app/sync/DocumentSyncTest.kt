package com.recoveredfitness.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.app.data.AthleteProfileStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.TrainingStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.PlanEntry
import com.recoveredfitness.core.domain.StepKind
import com.recoveredfitness.core.domain.TargetKind
import com.recoveredfitness.core.domain.TrainingPlan
import com.recoveredfitness.core.domain.Workout
import com.recoveredfitness.core.domain.WorkoutBlock
import com.recoveredfitness.core.domain.WorkoutStep
import com.recoveredfitness.core.sync.ChangeResult
import com.recoveredfitness.core.sync.ChangeStatus
import com.recoveredfitness.core.sync.ChangesResponse
import com.recoveredfitness.core.sync.DocChange
import com.recoveredfitness.core.sync.DocChangesPage
import com.recoveredfitness.core.sync.DocKinds
import com.recoveredfitness.core.sync.DocResult
import com.recoveredfitness.core.sync.DocumentSyncEngine
import com.recoveredfitness.core.sync.DocumentTransport
import com.recoveredfitness.core.sync.LocalDoc
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.PushResponse
import com.recoveredfitness.core.sync.RemoteDoc
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.SyncTransport
import com.recoveredfitness.core.sync.TokenStore
import com.recoveredfitness.core.sync.TransportResult
import java.time.LocalDate
import org.json.JSONObject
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
import org.robolectric.annotation.Config

/** A server that keeps documents in memory. Versions and revisions follow the backend contract; activity sync is empty. */
class DocServer : SyncTransport, DocumentTransport {
    data class Doc(var name: String, var data: String, var version: Int, var deleted: Boolean, var revision: Long)
    val docs = LinkedHashMap<Pair<String, String>, Doc>()
    var revision = 0L
    var offline = false
    override fun push(request: PushRequest): TransportResult<PushResponse> = TransportResult.Ok(PushResponse(results = request.changes.map { ChangeResult(it.id, ChangeStatus.ACCEPTED, it.version, 1) }))
    override fun changes(sinceRevision: Long, limit: Int): TransportResult<ChangesResponse> = TransportResult.Ok(ChangesResponse(changes = emptyList(), nextRevision = sinceRevision, hasMore = false))
    override fun refreshSession() = false
    private fun <T> down(): DocResult<T>? = if (offline) DocResult.Retry("offline") else null
    override fun documentChanges(since: Long, limit: Int): DocResult<DocChangesPage> {
        down<DocChangesPage>()?.let { return it }
        val all = docs.entries.filter { it.value.revision > since }.sortedBy { it.value.revision }
        return DocResult.Ok(DocChangesPage(all.take(limit).map { (k, d) -> DocChange(d.revision, k.first, k.second, d.version, d.deleted, if (d.deleted) null else d.name, if (d.deleted) null else d.data) }, all.take(limit).lastOrNull()?.value?.revision ?: since, all.size > limit))
    }
    override fun getDocument(kind: String, id: String): DocResult<RemoteDoc> { down<RemoteDoc>()?.let { return it }; val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound; return DocResult.Ok(RemoteDoc(d.version, d.name, d.data)) }
    override fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int> {
        down<Int>()?.let { return it }
        val e = docs[kind to id]; if (e != null && !e.deleted) return DocResult.Conflict("exists")
        val v = (e?.version ?: 0) + 1; docs[kind to id] = Doc(name, data, v, false, ++revision); return DocResult.Ok(v)
    }
    override fun updateDocument(kind: String, id: String, name: String, data: String, ifVersion: Int): DocResult<Int> {
        down<Int>()?.let { return it }
        val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound
        if (d.version != ifVersion) return DocResult.Conflict("version_conflict")
        d.name = name; d.data = data; d.version++; d.revision = ++revision; return DocResult.Ok(d.version)
    }
    override fun deleteDocument(kind: String, id: String): DocResult<Unit> {
        down<Unit>()?.let { return it }
        val d = docs[kind to id]?.takeIf { !it.deleted } ?: return DocResult.NotFound; d.deleted = true; d.version++; d.revision = ++revision; return DocResult.Ok(Unit)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentSyncTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private class Tokens : TokenStore { override var accessToken: String? = "a"; override var refreshToken: String? = "r" }
    private lateinit var db: RecoveredFitnessDatabase
    private lateinit var training: TrainingStore
    private lateinit var goals: GoalStore
    private lateinit var profile: AthleteProfileStore
    private lateinit var store: AppDocumentStore
    private var now = 1_000L

    @Before fun setUp() {
        context.deleteDatabase("recovered-fitness.db"); context.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().clear().commit()
        db = RecoveredFitnessDatabase(context); training = TrainingStore(db) { now++ }; goals = GoalStore(db); profile = AthleteProfileStore(db) { now++ }; store = AppDocumentStore(db, training, goals, profile)
    }
    @After fun tearDown() { db.close() }

    private fun workout(id: String, name: String = "Hills", sport: ActivityType = ActivityType.TRAIL_RUN) =
        Workout(id, name, sport, listOf(WorkoutBlock(4, listOf(WorkoutStep(StepKind.WORK, 120, null, TargetKind.NONE, null, null), WorkoutStep(StepKind.RECOVERY, 60, null, TargetKind.NONE, null, null)))), "notes")
    private fun engine(server: DocServer, s: AppDocumentStore = store) = DocumentSyncEngine(s, server)
    private fun device(name: String): Triple<RecoveredFitnessDatabase, AppDocumentStore, TrainingStore> {
        context.deleteDatabase(name)
        val d = RecoveredFitnessDatabase(context, name)
        val t = TrainingStore(d) { now++ }
        return Triple(d, AppDocumentStore(d, t, GoalStore(d), AthleteProfileStore(d) { now++ }), t)
    }

    @Test fun `saved workouts, plans, goal and profile are all pending with the shapes the backend stores`() {
        training.saveWorkout(workout("11111111-1111-4111-8111-111111111111"))
        training.savePlan(TrainingPlan("22222222-2222-4222-8222-222222222222", "Base", listOf(PlanEntry("e1", LocalDate.of(2025, 5, 5), "11111111-1111-4111-8111-111111111111")), LocalDate.of(2025, 5, 5)))
        goals.saveWeeklyDistanceGoal(30_000.0)
        profile.save(AthleteProfile(maxHeartRate = 188, ftpWatts = 240, sex = "FEMALE"))
        val pending = store.dirty().associateBy { it.kind }
        assertEquals(setOf("workout", "plan", "goal", "profile"), pending.keys)
        assertEquals(AppDocumentStore.GOAL_ID, pending.getValue("goal").id); assertEquals(30_000.0, JSONObject(pending.getValue("goal").data).getDouble("targetValue"), 0.0)
        assertEquals(188, JSONObject(pending.getValue("profile").data).getInt("maxHeartRate")); assertFalse(JSONObject(pending.getValue("profile").data).has("restingHeartRate"))
        assertEquals("TRAIL_RUN", JSONObject(pending.getValue("workout").data).getString("sport"))
        assertTrue(AppDocumentStore.GOAL_ID == java.util.UUID.nameUUIDFromBytes("recovered-fitness:goal:weekly-distance".toByteArray()).toString())
    }

    @Test fun `a full sync uploads everything once and a second device receives it`() {
        val server = DocServer()
        training.saveWorkout(workout("11111111-1111-4111-8111-111111111111")); goals.saveWeeklyDistanceGoal(42_000.0); profile.save(AthleteProfile(maxHeartRate = 190, birthYear = 1990))
        val r = engine(server).runOnce()
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(3, r.pushed); assertEquals(0, store.dirty().size)
        assertEquals(1, store.version(DocKinds.WORKOUT, "11111111-1111-4111-8111-111111111111")); assertEquals(1, store.version(DocKinds.GOAL, AppDocumentStore.GOAL_ID))
        assertEquals(0, engine(server).runOnce().pushed)

        val (d2, store2, training2) = device("second-device.db")
        val r2 = engine(server, store2).runOnce()
        assertEquals(3, r2.pulled)
        assertEquals("Hills", training2.workouts().single().name); assertEquals(ActivityType.TRAIL_RUN, training2.workouts().single().sport)
        assertEquals(42_000.0, GoalStore(d2).weeklyDistanceGoal()!!.targetValue, 0.0); assertEquals(190, AthleteProfileStore(d2).load().maxHeartRate)
        assertEquals("a pulled document is clean", 0, store2.dirty().size)
        d2.close()
    }

    @Test fun `edits, deletions and conflicts between two devices end in the documented state`() {
        val server = DocServer()
        val id = "11111111-1111-4111-8111-111111111111"
        training.saveWorkout(workout(id)); engine(server).runOnce()
        val (d2, store2, training2) = device("second-device.db")
        engine(server, store2).runOnce()
        // both change the workout
        training.saveWorkout(workout(id, "Hills from A"))
        training2.saveWorkout(workout(id, "Hills from B", ActivityType.RUN))
        engine(server, store2).runOnce() // B wins the race
        val report = engine(server).runOnce()
        assertEquals(1, report.conflicts); assertEquals(1, report.copies)
        assertEquals("Hills from B", training.workout(id)!!.name)
        val names = training.workouts().map { it.name }.sorted()
        assertEquals(listOf("Hills from A (this device)", "Hills from B"), names)
        engine(server).runOnce(); engine(server, store2).runOnce()
        assertEquals(2, training2.workouts().size)
        // deletion propagates
        training.deleteWorkout(id); engine(server).runOnce(); engine(server, store2).runOnce()
        assertEquals(listOf("Hills from A (this device)"), training2.workouts().map { it.name })
        d2.close()
    }

    @Test fun `goal and profile edits made offline are sent later and an offline run loses nothing`() {
        val server = DocServer(); server.offline = true
        goals.saveWeeklyDistanceGoal(10_000.0)
        assertEquals(SyncOutcome.OFFLINE_RETRY, engine(server).runOnce().outcome); assertEquals(1, store.dirty().size)
        server.offline = false
        engine(server).runOnce()
        goals.saveWeeklyDistanceGoal(20_000.0); assertEquals("a new goal value keeps the synced version", 1, store.version(DocKinds.GOAL, AppDocumentStore.GOAL_ID))
        assertTrue(store.isDirty(DocKinds.GOAL, AppDocumentStore.GOAL_ID))
        engine(server).runOnce()
        assertEquals(2, store.version(DocKinds.GOAL, AppDocumentStore.GOAL_ID)); assertEquals(20_000.0, JSONObject(server.docs.getValue(DocKinds.GOAL to AppDocumentStore.GOAL_ID).data).getDouble("targetValue"), 0.0)
    }

    @Test fun `profile saves keep the server version, and a conflicting profile is replaced with the server one and reported`() {
        val server = DocServer()
        profile.save(AthleteProfile(maxHeartRate = 190)); engine(server).runOnce()
        assertEquals(1, store.version(DocKinds.PROFILE, "profile"))
        profile.save(AthleteProfile(maxHeartRate = 191)); assertEquals(1, store.version(DocKinds.PROFILE, "profile"))
        server.docs.getValue(DocKinds.PROFILE to "profile").apply { data = """{"maxHeartRate":185}"""; version = 2; revision = ++server.revision }
        val r = engine(server).runOnce()
        assertEquals(1, r.conflicts); assertEquals(185, profile.load().maxHeartRate); assertTrue(r.notes.single().contains("191"))
        assertEquals(0, store.dirty().size)
    }

    @Test fun `an unreadable or out of range remote document is skipped and never reaches the lists`() {
        val server = DocServer()
        server.createDocument(DocKinds.WORKOUT, "33333333-3333-4333-8333-333333333333", "Broken", """{"sport":"RUN"}""")
        server.createDocument(DocKinds.PROFILE, "profile", "Profile", """{"maxHeartRate":9999}""")
        server.createDocument(DocKinds.GOAL, "99999999-9999-4999-8999-999999999999", "Some other goal", """{"targetValue":5}""")
        server.createDocument(DocKinds.WORKOUT, "44444444-4444-4444-8444-444444444444", "Fine", com.recoveredfitness.app.data.TrainingJson.workout(workout("44444444-4444-4444-8444-444444444444", "Fine", ActivityType.RUN)).toString())
        val r = engine(server).runOnce()
        assertEquals(1, r.pulled); assertEquals(listOf("Fine"), training.workouts().map { it.name }); assertNull(profile.syncState()); assertNull(goals.weeklyDistanceGoal())
    }

    @Test fun `an edit made while the document was being sent stays pending`() {
        val server = object : DocumentTransport by DocServer() {
            val inner = DocServer()
            override fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int> { training.saveWorkout(workout("11111111-1111-4111-8111-111111111111", "Edited while sending")); return inner.createDocument(kind, id, name, data) }
            override fun documentChanges(since: Long, limit: Int) = inner.documentChanges(since, limit)
        }
        training.saveWorkout(workout("11111111-1111-4111-8111-111111111111", "Original"))
        DocumentSyncEngine(store, server).runOnce()
        val pending = store.dirty().single()
        assertEquals("Edited while sending", pending.name); assertEquals(1, pending.version)
    }

    @Test fun `the coordinator syncs documents after activities and reports them, and skips them for a transport without documents`() {
        val server = DocServer()
        var scheduled = 0
        val coordinator = SyncCoordinator(db, SyncSettings(context), Tokens(), { scheduled++ }, nowMillis = { now })
        coordinator.enable("http://127.0.0.1:1", "account")
        TrainingStore(db, owner = { "account" }).saveWorkout(workout("11111111-1111-4111-8111-111111111111"))
        coordinator.onDocumentsChanged(); assertTrue(scheduled >= 2)
        val r = coordinator.runOnce(server)
        assertEquals(SyncOutcome.OK, r.outcome); assertEquals(1, r.docs!!.pushed)
        assertTrue(SyncSettings(context).lastReport!!.contains("documents: sent=1"))
        server.offline = true; GoalStore(db) { "account" }.saveWeeklyDistanceGoal(5_000.0)
        assertEquals("a document failure makes the worker retry", SyncOutcome.OFFLINE_RETRY, coordinator.runOnce(server).outcome)
        val plain = object : SyncTransport { override fun push(request: PushRequest) = TransportResult.Ok(PushResponse(results = emptyList())); override fun changes(sinceRevision: Long, limit: Int) = TransportResult.Ok(ChangesResponse(changes = emptyList(), nextRevision = sinceRevision, hasMore = false)); override fun refreshSession() = false }
        assertNull(coordinator.runOnce(plain).docs)
        coordinator.disable(); scheduled = 0; coordinator.onDocumentsChanged(); assertEquals(0, scheduled)
    }

    @Test fun `retry budget and server deadline survive reopening and stay scoped to the pending payload`() {
        val id = "11111111-1111-4111-8111-111111111111"
        val owner = "account-a"
        var calls = 0
        val broken = object : DocumentTransport by DocServer() {
            override fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int> {
                calls++
                return DocResult.Retry("gateway unavailable", 90_000, com.recoveredfitness.core.sync.FailureKind.FORBIDDEN)
            }
        }
        fun run(): com.recoveredfitness.core.sync.DocSyncReport = RecoveredFitnessDatabase(context).use { reopened ->
            val policy = com.recoveredfitness.core.sync.RetryPolicy(jitterFraction = 0.0)
            DocumentSyncEngine(AppDocumentStore(reopened) { owner }, broken,
                retries = SqliteDocumentRetries(reopened, owner), nowMillis = { now }, policy = policy).runOnce()
        }
        val ownedTraining = TrainingStore(db, owner = { owner })
        ownedTraining.saveWorkout(workout(id))
        val until = now + 90_000
        assertEquals(until, run().nextAttemptAtMillis)
        assertEquals(until, run().nextAttemptAtMillis)
        assertEquals(1, calls)
        val pending = AppDocumentStore(db) { owner }.dirty().single()
        assertNull(SqliteDocumentRetries(db, "account-b").get(pending))
        now = until
        assertEquals(SyncOutcome.OFFLINE_RETRY, run().outcome)
        now += 90_000
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, run().outcome)
        assertEquals(SyncOutcome.FAILED_PERMANENTLY_SOME, run().outcome)
        assertEquals(3, calls)
        val retries = SqliteDocumentRetries(db, owner)
        assertEquals(1, retries.retryFailed(listOf(pending)))
        assertEquals(SyncOutcome.OFFLINE_RETRY, run().outcome)
        assertEquals(4, calls)
        ownedTraining.saveWorkout(workout(id, "edited before the old deadline"))
        assertEquals(SyncOutcome.OFFLINE_RETRY, run().outcome)
        assertEquals(5, calls)
    }

    @Test fun `the document cursor survives reopening the database`() {
        store.cursor = 17; db.close(); db = RecoveredFitnessDatabase(context)
        assertEquals(17L, AppDocumentStore(db).cursor)
    }
}
