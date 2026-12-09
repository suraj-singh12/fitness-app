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
import java.net.URI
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

    fun documentOwner(): String {
        val session = prefs.all
        return if (session["enabled"] == true) (session["account_key"] as? String).orEmpty() else ""
    }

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

fun interface SyncScheduler {
    fun schedule()
    fun scheduleAfter(delayMillis: Long) {}
}

/** Runs the sync as unique work that needs a network connection and backs off exponentially when WorkManager retries. */
class WorkManagerSyncScheduler(private val context: Context) : SyncScheduler {
    private fun request() = OneTimeWorkRequestBuilder<SyncWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)

    override fun schedule() {
        WorkManager.getInstance(context).enqueueUniqueWork(SyncWorker.UNIQUE_NAME, ExistingWorkPolicy.KEEP, request().build())
    }

    override fun scheduleAfter(delayMillis: Long) {
        val work = request().setInitialDelay(delayMillis.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(SyncWorker.DELAYED_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }
}

/**
 * Applies server changes to local storage. Own changes echoed by the feed are recognised by id and change nothing. An activity that already exists locally
 * and does not belong to this account (no membership) is never edited or deleted by the feed.
 */
class AppRemoteChangeApplier(
    private val store: ActivityStore,
    private val membership: SyncMembership? = null,
    private val hasPendingChange: (String) -> Boolean = { false }
) : RemoteChangeApplier {
    override fun apply(change: FeedEntry) {
        val existing = store.summary(change.id)
        val member = membership?.isMember(change.id) ?: true
        if (change.deleted) { if (existing != null && member) store.deleteActivity(change.id); return }
        val dto = change.activity ?: return
        if (existing == null) {
            ActivityDtoMapper.fromDto(dto)?.let { (activity, sensors) -> store.saveActivityWithSensors(activity, sensors); membership?.add(change.id, "PULLED") }
        } else if (member && !hasPendingChange(change.id)) {
            val newer = dto.editedAtMillis >= (existing.editedAtMillis ?: 0)
            dto.training?.let { store.applySynchronizedTraining(change.id, it, newer) }
            if (newer && (dto.name != existing.name || dto.notes != existing.notes || dto.training != null)) {
                store.editActivityMetadata(change.id, dto.name, dto.notes, dto.editedAtMillis)
            }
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

    private fun engine(transport: SyncTransport) = SyncEngine(outbox, transport, clock, settings.deviceId, AppRemoteChangeApplier(store, membership, outbox::hasPendingChange))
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

    fun setSessionRpe(id: String, rpe: Int?): Boolean = synchronized(scopeLock) {
        val db = database.writableDatabase
        db.beginTransaction()
        val saved = try {
            val changed = store.setSessionRpe(id, rpe, nowMillis())
            if (changed && settings.enabled && membership.isMember(id) && outbox.latestVersion(id) != null) {
                dtoOf(id)?.let { offlineEngine().enqueueEdit(it) }
            }
            db.setTransactionSuccessful()
            changed
        } finally { db.endTransaction() }
        if (saved && settings.enabled) scheduler.schedule()
        saved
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

    /** Removes the queue, versions, cursors and membership of one account scope. Activities and documents on the device are not touched. */
    fun clearScope(scopeKey: String) {
        val db = database.writableDatabase
        db.beginTransaction()
        try { for (t in listOf("sync_outbox", "sync_versions", "sync_state", "sync_membership")) db.execSQL("DELETE FROM $t WHERE scope=?", arrayOf(scopeKey)); db.delete("document_retries", "owner=?", arrayOf(scopeKey)); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    /** The identity the bookkeeping belongs to: the server address and email, hashed so the email is not stored. */
    fun accountKeyFor(baseUrl: String, email: String): String {
        val normalized = baseUrl.trim().trimEnd('/')
        val uri = URI(normalized)
        val server = "${uri.scheme.lowercase()}://${uri.rawAuthority.lowercase()}${uri.rawPath.orEmpty()}"
        return java.security.MessageDigest.getInstance("SHA-256").digest("$server|${email.trim().lowercase()}".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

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

    fun legacyActivityCount(): Int = database.readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM activities a WHERE a.id IN (SELECT activity_id FROM sync_membership WHERE scope='') " +
            "AND a.id NOT IN (SELECT activity_id FROM sync_membership WHERE scope<>'')", null
    ).use { it.moveToFirst(); it.getInt(0) }

    /** Keeps the live records on this device. Legacy queue entries, versions and deletes are never replayed. */
    fun recoverLegacyLocally(): Pair<Int, Int> = synchronized(scopeLock) {
        check(!settings.enabled) { "Sign out before recovering old data" }
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val activities = legacyActivityCount()
            val documents = documentOwnership.recoverLegacyLocally()
            clearScope("")
            db.setTransactionSuccessful()
            activities to documents
        } finally { db.endTransaction() }
    }

    /**
     * The user's informed consent to upload what is local-only to the signed in account. Queues the chosen activities ([ids] null means all local-only ones) and,
     * when [includeDocuments], marks workouts, plans, the goal and the profile for upload. The consent is recorded. Returns the number of activities queued.
     */
    fun migrateLocalData(ids: List<String>? = null, includeDocuments: Boolean = false, expectedAccountKey: String? = null, expectedPreview: MigrationPreview? = null): Int = synchronized(scopeLock) {
        check(settings.enabled) { "sign in first" }
        check(expectedAccountKey == null || settings.accountKey == expectedAccountKey) { "account changed; review the upload again" }
        val preview = membership.preview()
        check(expectedPreview == null || expectedPreview == preview) { "Local data changed. Review the upload again." }
        val candidates = membership.localOnlyIds().let { all -> if (ids == null) all else all.filter { it in ids.toSet() } }
        val db = database.writableDatabase
        db.beginTransaction()
        val queued = try {
            var queued = 0
            for (id in candidates) dtoOf(id)?.let { membership.add(id, "CONSENT"); offlineEngine().enqueueCreate(it); queued++ }
            val documentsMoved = if (includeDocuments) documentOwnership.moveLocalInto(checkNotNull(settings.accountKey)) else 0
            val categories = listOfNotNull("activities", if (preview.withLocation > 0) "location" else null, if (preview.withHeartRate > 0) "heart rate" else null,
                if (preview.withPowerOrCadence > 0) "power/cadence" else null, if (includeDocuments) "workouts, plans, goal, profile" else null).joinToString(",")
            membership.logConsent(queued, documentsMoved, categories)
            db.setTransactionSuccessful()
            queued
        } finally { db.endTransaction() }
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
        settings.suspendSession()
        var removed = 0
        if (removeAccountData && key != null) {
            removed = purgeScope(key)
            documentOwnership.purge(key)
        }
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
    fun accountDeleted(removeAccountData: Boolean): Int = withSession {
        synchronized(scopeLock) {
            if (removeAccountData) signedOut(true)
            else {
                settings.accountKey?.let {
                    documentOwnership.detach(it)
                    clearScope(it)
                }
                signedOut(false)
            }
        }
    }

    /** After the server confirmed deletion of the synchronized data: this device keeps its copies as local-only and starts the account from empty bookkeeping. */
    fun syncedDataDeleted() = synchronized(scopeLock) {
        val key = settings.accountKey ?: ""
        documentOwnership.detach(key)
        clearScope(key)
        settings.lastReport = null
    }

    /** The user pressed Retry on failed changes: they get a fresh retry budget and a sync run is requested. */
    fun retryFailed(): Int = synchronized(scopeLock) {
        val activities = outbox.retryFailed()
        val docs = if (settings.documentOwner().isNotEmpty()) retryStore().retryFailed(documents.dirty()) else 0
        (activities + docs).also { if (it > 0 && settings.enabled) scheduler.schedule() }
    }

    /** Discards failed changes. The activities stay on the device and remain members of the account; they are not sent again unless edited. */
    fun discardFailed() = synchronized(scopeLock) { outbox.clearFailed() }

    fun hasPendingWork(): Boolean = outbox.counts().let { it.pending + it.failed > 0 }

    /** Workouts, plans, the goal and the profile are saved with a dirty flag; this only asks for a sync run when sync is on. */
    fun onDocumentsChanged() { if (settings.enabled) scheduler.schedule() }

    private fun retryStore() = SqliteDocumentRetries(database, scope())
    fun documentFailures(): List<String> = synchronized(scopeLock) {
        if (settings.documentOwner().isEmpty()) return@synchronized emptyList()
        retryStore().failures(documents.dirty()).map { (doc, retry) -> "${doc.kind} ${doc.name}: ${retry.reason}" }
    }

    val documentOwnership = DocumentOwnership(database)
    val documents get() = scope().let { key -> AppDocumentStore(database, scope = { key }) }

    internal fun <T> withDocumentOwner(expectedOwner: String, action: () -> T): T? = synchronized(scopeLock) {
        if (expectedOwner == settings.documentOwner()) action() else null
    }

    fun runOnce(transport: SyncTransport? = null): SyncReport = withSession {
        val url = settings.baseUrl
        if (!settings.enabled || (transport == null && url == null)) return@withSession SyncReport(SyncOutcome.OK, detail = "sync is off")
        val t = transport ?: transportFactory(url!!, tokens)
        val activities = engine(t).runOnce()
        // Documents follow activities. A run that already needs a sign in does not try again with the same token.
        val docs = if (activities.outcome != SyncOutcome.AUTH_REQUIRED && t is DocumentTransport && !settings.accountKey.isNullOrEmpty()) synchronized(scopeLock) { DocumentSyncEngine(documents, t, retries = retryStore(), nowMillis = nowMillis).runOnce() } else null
        val outcomes = listOfNotNull(activities.outcome, docs?.outcome)
        val outcome = when {
            SyncOutcome.AUTH_REQUIRED in outcomes -> SyncOutcome.AUTH_REQUIRED
            SyncOutcome.OFFLINE_RETRY in outcomes -> SyncOutcome.OFFLINE_RETRY
            SyncOutcome.FAILED_PERMANENTLY_SOME in outcomes -> SyncOutcome.FAILED_PERMANENTLY_SOME
            else -> SyncOutcome.OK
        }
        val due = listOfNotNull(activities.nextAttemptAtMillis, docs?.nextAttemptAtMillis).minOrNull()
        val report = activities.copy(outcome = outcome, docs = docs, nextAttemptAtMillis = due)
        val documentDue = docs?.nextAttemptAtMillis
        if (outcome == SyncOutcome.OFFLINE_RETRY && documentDue != null) {
            scheduler.scheduleAfter(documentDue - nowMillis())
        }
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
            val report = SyncCoordinator.from(applicationContext, database).runOnce()
            if (report.outcome == SyncOutcome.OFFLINE_RETRY && report.docs?.nextAttemptAtMillis != null) Result.success()
            else resultFor(report.outcome, runAttemptCount)
        } catch (e: Exception) { resultFor(SyncOutcome.OFFLINE_RETRY, runAttemptCount) } finally { database.close() }
    }

    companion object {
        const val UNIQUE_NAME = "activity-sync"; const val DELAYED_NAME = "delayed-sync"; const val MAX_WORKER_ATTEMPTS = 5

        /**
         * WorkManager's own backoff has no limit, so the worker gives up after [MAX_WORKER_ATTEMPTS] runs. Queued changes keep their state and per-change retry
         * budgets; the next change, app start or Sync now resumes. AUTH_REQUIRED and terminal failures are not retried: they wait for the user.
         */
        fun resultFor(outcome: SyncOutcome, runAttemptCount: Int): Result =
            if (outcome != SyncOutcome.OFFLINE_RETRY) Result.success() else if (runAttemptCount + 1 >= MAX_WORKER_ATTEMPTS) Result.failure() else Result.retry()
    }
}
