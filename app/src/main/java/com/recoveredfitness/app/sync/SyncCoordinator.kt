package com.recoveredfitness.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.core.sync.ActivityDtoMapper
import com.recoveredfitness.core.sync.Clock
import com.recoveredfitness.core.sync.FeedEntry
import com.recoveredfitness.core.sync.DocumentSyncEngine
import com.recoveredfitness.core.sync.DocumentTransport
import com.recoveredfitness.core.sync.HttpSyncTransport
import com.recoveredfitness.core.sync.InMemoryTokenStore
import com.recoveredfitness.core.sync.RemoteChangeApplier
import com.recoveredfitness.core.sync.SyncEngine
import com.recoveredfitness.core.sync.SyncOutcome
import com.recoveredfitness.core.sync.SyncReport
import com.recoveredfitness.core.sync.SyncTransport
import com.recoveredfitness.core.sync.TokenStore
import java.util.UUID
import java.util.concurrent.TimeUnit

/** User choices for synchronization. Sync is off and has no server until the user enables it (location data leaves the device only then). */
class SyncSettings(context: Context) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    var enabled: Boolean get() = prefs.getBoolean("enabled", false); set(v) { prefs.edit().putBoolean("enabled", v).apply() }
    var baseUrl: String? get() = prefs.getString("base_url", null); set(v) { prefs.edit().putString("base_url", v).apply() }
    val deviceId: String get() = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }
    /** Hash of the server address and email the current sync bookkeeping belongs to; null when signed out. Every queue, version and cursor is stored under this scope. */
    var accountKey: String? get() = prefs.getString("account_key", null); set(v) { prefs.edit().putString("account_key", v).apply() }
    var lastReport: String? get() = prefs.getString("last_report", null); set(v) { prefs.edit().putString("last_report", v).apply() }

    internal fun suspendSession() {
        check(prefs.edit().putBoolean("enabled", false).commit()) { "Could not suspend synchronization" }
    }

    internal fun activateSession(url: String, key: String?) {
        val edit = prefs.edit().putString("base_url", url).putString("account_key", key).putBoolean("enabled", true)
        if (accountKey != key) edit.remove("last_report")
        if (!edit.commit()) {
            prefs.edit().putBoolean("enabled", false).apply()
            error("Could not activate synchronization")
        }
    }
}

fun interface SyncScheduler { fun schedule() }

/** Runs the sync as unique work that needs a network connection and backs off exponentially when WorkManager retries. */
class WorkManagerSyncScheduler(private val context: Context) : SyncScheduler {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(SyncWorker.UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
    }
}

/**
 * Applies server changes to local storage. Own changes echoed by the feed are recognised by id and change nothing. An activity that already exists locally
 * and does not belong to this account (no membership) is never edited or deleted by the feed.
 */
class AppRemoteChangeApplier(private val store: ActivityStore, private val membership: SyncMembership? = null) : RemoteChangeApplier {
    override fun apply(change: FeedEntry) {
        val existing = store.summary(change.id)
        val member = membership?.isMember(change.id) ?: true
        if (change.deleted) { if (existing != null && member) store.deleteActivity(change.id); return }
        val dto = change.activity ?: return
        if (existing == null) {
            ActivityDtoMapper.fromDto(dto)?.let { (activity, sensors) -> store.saveActivityWithSensors(activity, sensors); membership?.add(change.id, "PULLED") }
        } else if (member && dto.editedAtMillis > (existing.editedAtMillis ?: 0) && (dto.name != existing.name || dto.notes != existing.notes)) {
            store.editActivityMetadata(change.id, dto.name, dto.notes, dto.editedAtMillis)
        }
    }
}

class SyncCoordinator(
    private val database: RecoveredFitnessDatabase, private val settings: SyncSettings, private val tokens: TokenStore, private val scheduler: SyncScheduler,
    private val transportFactory: (String, TokenStore) -> SyncTransport = { url, t -> HttpSyncTransport(url, t) },
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    private val store = ActivityStore(database)
    private val sensors = SensorSampleStore(database)
    /** The account and server the current bookkeeping belongs to. Empty means none: bookkeeping from before schema v14 that is never assigned to an account (see the note above [isolateDocuments]). */
    private val scope: () -> String = { settings.accountKey ?: "" }
    val outbox = SqliteSyncOutbox(database, scope, nowMillis)
    val membership = SyncMembership(database, scope, nowMillis)
    private val clock = object : Clock { override fun nowMillis() = this@SyncCoordinator.nowMillis() }

    private fun engine(transport: SyncTransport) = SyncEngine(outbox, transport, clock, settings.deviceId, AppRemoteChangeApplier(store, membership))
    private fun offlineEngine() = engine(object : SyncTransport { // used only to enqueue, never to send
        override fun push(request: com.recoveredfitness.core.sync.PushRequest) = com.recoveredfitness.core.sync.TransportResult.Retry("not used")
        override fun changes(sinceRevision: Long, limit: Int) = com.recoveredfitness.core.sync.TransportResult.Retry("not used")
        override fun refreshSession() = false
    })

    private fun dtoOf(id: String) = store.loadActivity(id)?.let { ActivityDtoMapper.toDto(it, sensors.samplesFor(id), settings.deviceId) }

    /** A recording finished while signed in with sync on is sent to the account the user is signed in to. Without sync it stays local-only. */
    fun onActivitySaved(id: String): Unit = synchronized(scopeLock) {
        if (!settings.enabled) return@synchronized
        dtoOf(id)?.let { membership.add(id, "NEW_WHILE_SYNCING"); offlineEngine().enqueueCreate(it); scheduler.schedule() }
        Unit
    }

    fun onMetadataEdited(id: String): Unit = synchronized(scopeLock) {
        if (!settings.enabled || !membership.isMember(id) || outbox.latestVersion(id) == null) return@synchronized
        dtoOf(id)?.let { offlineEngine().enqueueEdit(it); scheduler.schedule() }
        Unit
    }

    /** Local deletion is propagated as a tombstone only for activities that belong to the signed in account and that the server knows about or has been sent. */
    fun onDeleted(ids: List<String>) = synchronized(scopeLock) {
        if (!settings.enabled) return
        val known = ids.filter { membership.isMember(it) && outbox.latestVersion(it) != null }
        known.forEach { offlineEngine().enqueueDelete(it, nowMillis()) }
        if (known.isNotEmpty()) scheduler.schedule()
    }

    // Bookkeeping written before schema v14 carries scope '' and is deliberately never re-labelled. The settings do not say which account created it, so
    // assigning it to whoever signs in next would send one account's queue and versions to another. While no account key is set (an upgraded install whose
    // session is still the one that built it) the scope is '' and sync continues unchanged. After a sign in the rows stay under '' and are unused. Their
    // LEGACY memberships keep those activities from being offered to the new account.

    /**
     * Makes workouts, plans, the goal and the profile that exist now local-only: they are not marked for upload and forget the server versions of any previous
     * account. Items the user edits afterwards are marked dirty again by the normal save path. Uploading what exists is the user's choice ([migrateLocalData]).
     */
    private fun isolateDocuments() {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM training_docs WHERE deleted=1"); db.execSQL("UPDATE training_docs SET version=0, dirty=0")
            db.execSQL("UPDATE goals SET version=0, dirty=0"); db.execSQL("UPDATE athlete_profile SET version=0, dirty=0")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Removes the queue, versions, cursors and membership of one account scope. Activities and documents on the device are not touched. */
    fun clearScope(scopeKey: String) {
        val db = database.writableDatabase
        db.beginTransaction()
        try { for (t in listOf("sync_outbox", "sync_versions", "sync_state", "sync_membership")) db.execSQL("DELETE FROM $t WHERE scope=?", arrayOf(scopeKey)); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    /** The identity the bookkeeping belongs to: the server address and email, hashed so the email is not stored. */
    fun accountKeyFor(baseUrl: String, email: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("${baseUrl.trim().trimEnd('/').lowercase()}|${email.trim().lowercase()}".toByteArray()).joinToString("") { "%02x".format(it) }

    /** True when sync was last used for another server or account (or for none that is known). */
    fun isDifferentAccount(accountKey: String): Boolean = settings.accountKey != accountKey

    /**
     * Called when sign in has succeeded and the session is committed. Switches to the bookkeeping of [accountKey] (created empty the first time, found intact when
     * the user returns to an account) and turns sync on. It never queues existing local activities: those are offered by [previewLocalMigration] and uploaded only
     * by [migrateLocalData]. The queue of another account stays on the device and is not touched.
     */
    fun enable(baseUrl: String, accountKey: String? = null) = withSession {
        synchronized(scopeLock) { activate(baseUrl, accountKey) }
        scheduler.schedule()
    }

    private fun activate(baseUrl: String, accountKey: String?) {
        if (settings.accountKey != accountKey) isolateDocuments()
        settings.activateSession(baseUrl, accountKey)
    }

    /** Workers and account operations share this lock across coordinator instances in the app process. */
    internal fun <T> withSession(block: () -> T): T = synchronized(sessionLock, block)

    internal fun replaceSession(baseUrl: String, accountKey: String, candidate: TokenStore): Pair<String?, TokenStore> = withSession {
        val access = checkNotNull(candidate.accessToken)
        val refresh = checkNotNull(candidate.refreshToken)
        val previous = if (settings.enabled) settings.baseUrl to InMemoryTokenStore(tokens.accessToken, tokens.refreshToken)
            else null to InMemoryTokenStore()
        synchronized(scopeLock) {
            // A crash between the two preference files must leave sync disabled on disk.
            settings.suspendSession()
            if (tokens is TokenVault) tokens.replaceSession(access, refresh)
            else { tokens.accessToken = access; tokens.refreshToken = refresh }
            activate(baseUrl, accountKey)
        }
        scheduler.schedule()
        previous
    }

    fun previewLocalMigration(): MigrationPreview = membership.preview()

    /**
     * The user's informed consent to upload what is local-only to the signed in account. Queues the chosen activities ([ids] null means all local-only ones) and,
     * when [includeDocuments], marks workouts, plans, the goal and the profile for upload. The consent is recorded. Returns the number of activities queued.
     */
    fun migrateLocalData(ids: List<String>? = null, includeDocuments: Boolean = false, expectedAccountKey: String? = null): Int = synchronized(scopeLock) {
        check(settings.enabled) { "sign in first" }
        check(expectedAccountKey == null || settings.accountKey == expectedAccountKey) { "account changed; review the upload again" }
        val preview = membership.preview()
        val candidates = membership.localOnlyIds().let { all -> if (ids == null) all else all.filter { it in ids.toSet() } }
        var queued = 0
        for (id in candidates) dtoOf(id)?.let { membership.add(id, "CONSENT"); offlineEngine().enqueueCreate(it); queued++ }
        if (includeDocuments) {
            val db = database.writableDatabase
            db.execSQL("UPDATE training_docs SET dirty=1 WHERE deleted=0"); db.execSQL("UPDATE goals SET dirty=1"); db.execSQL("UPDATE athlete_profile SET dirty=1")
        }
        val categories = listOfNotNull("activities", if (preview.withLocation > 0) "location" else null, if (preview.withHeartRate > 0) "heart rate" else null,
            if (preview.withPowerOrCadence > 0) "power/cadence" else null, if (includeDocuments) "workouts, plans, goal, profile" else null).joinToString(",")
        membership.logConsent(queued, if (includeDocuments) preview.documents else 0, categories)
        scheduler.schedule()
        queued
    }

    /** Sync stops. Tokens are the caller's concern. Bookkeeping is kept under the account scope, which is released so nothing is attributed to the next account. */
    fun disable() = synchronized(scopeLock) { settings.suspendSession() }

    /**
     * Sign out. [removeAccountData] also removes this account's activities from the device, but only those the server has acknowledged (nothing queued or failed);
     * the rest stay on the device as local-only. The account's queue, versions and cursors are dropped in that case. Returns how many activities were removed.
     */
    fun signedOut(removeAccountData: Boolean): Int = withSession { synchronized(scopeLock) {
        val key = settings.accountKey
        settings.enabled = false
        var removed = 0
        if (removeAccountData && key != null) removed = purgeScope(key)
        settings.accountKey = null; settings.lastReport = null
        removed
    } }

    private fun purgeScope(key: String): Int {
        val db = database.readableDatabase
        val queued = HashSet<String>()
        db.rawQuery("SELECT DISTINCT activity_id FROM sync_outbox WHERE scope=?", arrayOf(key)).use { while (it.moveToNext()) queued += it.getString(0) }
        val members = ArrayList<String>()
        db.rawQuery("SELECT activity_id FROM sync_membership WHERE scope=?", arrayOf(key)).use { while (it.moveToNext()) members += it.getString(0) }
        val removable = members.filter { it !in queued && store.summary(it) != null }
        if (removable.isNotEmpty()) store.deleteActivities(removable)
        clearScope(key)
        return removable.size
    }

    /**
     * After the server confirmed that the account was deleted: its queue, versions and cursors are dropped. With [removeAccountData] the activities that were
     * acknowledged are removed from the device first; otherwise all copies stay as local-only. Tokens are the caller's concern.
     */
    fun accountDeleted(removeAccountData: Boolean): Int {
        if (removeAccountData) return signedOut(true)
        settings.accountKey?.let { clearScope(it) } // the queue and versions describe an account that no longer exists
        return signedOut(false)
    }

    /** After the server confirmed deletion of the synchronized data: this device keeps its copies as local-only and starts the account from empty bookkeeping. */
    fun syncedDataDeleted() = synchronized(scopeLock) {
        val key = settings.accountKey ?: ""
        clearScope(key); isolateDocuments(); settings.lastReport = null
    }

    /** The user pressed Retry on failed changes: they get a fresh retry budget and a sync run is requested. */
    fun retryFailed(): Int = synchronized(scopeLock) {
        outbox.retryFailed().also { if (it > 0 && settings.enabled) scheduler.schedule() }
    }

    /** Discards failed changes. The activities stay on the device and remain members of the account; they are not sent again unless edited. */
    fun discardFailed() = synchronized(scopeLock) { outbox.clearFailed() }

    fun hasPendingWork(): Boolean = outbox.counts().let { it.pending + it.failed > 0 }

    /** Workouts, plans, the goal and the profile are saved with a dirty flag; this only asks for a sync run when sync is on. */
    fun onDocumentsChanged() { if (settings.enabled) scheduler.schedule() }

    val documents by lazy { AppDocumentStore(database, scope = scope) }

    fun runOnce(transport: SyncTransport? = null): SyncReport = withSession {
        val url = settings.baseUrl
        if (!settings.enabled || (transport == null && url == null)) return@withSession SyncReport(SyncOutcome.OK, detail = "sync is off")
        val t = transport ?: transportFactory(url!!, tokens)
        val activities = engine(t).runOnce()
        // Documents follow activities. A run that already needs a sign in does not try again with the same token.
        val docs = if (activities.outcome != SyncOutcome.AUTH_REQUIRED && t is DocumentTransport) DocumentSyncEngine(documents, t).runOnce() else null
        val outcome = when { activities.outcome != SyncOutcome.OK -> activities.outcome; docs != null -> docs.outcome; else -> SyncOutcome.OK }
        val report = activities.copy(outcome = outcome, docs = docs)
        settings.lastReport = "${report.outcome}: accepted=${report.accepted} duplicates=${report.duplicates} conflicts=${report.conflictsResolved} rejected=${report.rejected} pulled=${report.pulled}" +
            (report.detail?.let { " ($it)" } ?: "") +
            (docs?.let { "; documents: sent=${it.pushed + it.deleted} received=${it.pulled} conflicts=${it.conflicts}" + it.notes.joinToString("") { n -> "\n$n" } } ?: "")
        report
    }

    companion object {
        private val sessionLock = Any()
        private val scopeLock = Any()

        fun from(context: Context, database: RecoveredFitnessDatabase) = SyncCoordinator(database, SyncSettings(context.applicationContext), TokenVault(context.applicationContext), WorkManagerSyncScheduler(context.applicationContext))
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val database = RecoveredFitnessDatabase(applicationContext)
        return try {
            resultFor(SyncCoordinator.from(applicationContext, database).runOnce().outcome, runAttemptCount)
        } catch (e: Exception) { resultFor(SyncOutcome.OFFLINE_RETRY, runAttemptCount) } finally { database.close() }
    }

    companion object {
        const val UNIQUE_NAME = "activity-sync"; const val MAX_WORKER_ATTEMPTS = 5

        /**
         * WorkManager's own backoff has no limit, so the worker gives up after [MAX_WORKER_ATTEMPTS] runs. Queued changes keep their state and per-change retry
         * budgets; the next change, app start or Sync now resumes. AUTH_REQUIRED and terminal failures are not retried: they wait for the user.
         */
        fun resultFor(outcome: SyncOutcome, runAttemptCount: Int): Result =
            if (outcome != SyncOutcome.OFFLINE_RETRY) Result.success() else if (runAttemptCount + 1 >= MAX_WORKER_ATTEMPTS) Result.failure() else Result.retry()
    }
}
