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
    /** Hash of the server address and email the sync bookkeeping belongs to. A different value means the bookkeeping must not be reused. */
    var accountKey: String? get() = prefs.getString("account_key", null); set(v) { prefs.edit().putString("account_key", v).apply() }
    var lastReport: String? get() = prefs.getString("last_report", null); set(v) { prefs.edit().putString("last_report", v).apply() }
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

/** Applies server changes to local storage. Own changes echoed by the feed are recognised by id and change nothing. */
class AppRemoteChangeApplier(private val store: ActivityStore) : RemoteChangeApplier {
    override fun apply(change: FeedEntry) {
        val existing = store.summary(change.id)
        if (change.deleted) { if (existing != null) store.deleteActivity(change.id); return }
        val dto = change.activity ?: return
        if (existing == null) {
            ActivityDtoMapper.fromDto(dto)?.let { (activity, sensors) -> store.saveActivityWithSensors(activity, sensors) }
        } else if (dto.editedAtMillis > (existing.editedAtMillis ?: 0) && (dto.name != existing.name || dto.notes != existing.notes)) {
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
    val outbox = SqliteSyncOutbox(database, nowMillis)
    private val clock = object : Clock { override fun nowMillis() = this@SyncCoordinator.nowMillis() }

    private fun engine(transport: SyncTransport) = SyncEngine(outbox, transport, clock, settings.deviceId, AppRemoteChangeApplier(store))
    private fun offlineEngine() = engine(object : SyncTransport { // used only to enqueue, never to send
        override fun push(request: com.recoveredfitness.core.sync.PushRequest) = com.recoveredfitness.core.sync.TransportResult.Retry("not used")
        override fun changes(sinceRevision: Long, limit: Int) = com.recoveredfitness.core.sync.TransportResult.Retry("not used")
        override fun refreshSession() = false
    })

    private fun dtoOf(id: String) = store.loadActivity(id)?.let { ActivityDtoMapper.toDto(it, sensors.samplesFor(id), settings.deviceId) }

    fun onActivitySaved(id: String) {
        if (!settings.enabled) return
        dtoOf(id)?.let { offlineEngine().enqueueCreate(it); scheduler.schedule() }
    }

    fun onMetadataEdited(id: String) {
        if (!settings.enabled || outbox.latestVersion(id) == null) return
        dtoOf(id)?.let { offlineEngine().enqueueEdit(it); scheduler.schedule() }
    }

    /** Local deletion is propagated as a tombstone for activities the server knows about or has been sent. */
    fun onDeleted(ids: List<String>) {
        if (!settings.enabled) return
        val known = ids.filter { outbox.latestVersion(it) != null }
        known.forEach { offlineEngine().enqueueDelete(it, nowMillis()) }
        if (known.isNotEmpty()) scheduler.schedule()
    }

    /**
     * Forgets everything the sync learned about the previous server or account: the outbox, the known server versions, both pull cursors, and the
     * server versions and dirty flags of workouts, plans, the goal and the profile. Local data stays; it is queued again for the new account.
     */
    fun resetSyncState() {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM sync_outbox"); db.execSQL("DELETE FROM sync_versions"); db.execSQL("DELETE FROM sync_state")
            db.execSQL("DELETE FROM training_docs WHERE deleted=1"); db.execSQL("UPDATE training_docs SET version=0, dirty=1")
            db.execSQL("UPDATE goals SET version=0, dirty=1"); db.execSQL("UPDATE athlete_profile SET version=0, dirty=1")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** The identity the bookkeeping belongs to: the server address and email, hashed so the email is not stored. */
    fun accountKeyFor(baseUrl: String, email: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("${baseUrl.trim().trimEnd('/').lowercase()}|${email.trim().lowercase()}".toByteArray()).joinToString("") { "%02x".format(it) }

    /** True when sync was last used for another server or account (or for none that is known), so signing in will start from clean bookkeeping. */
    fun isDifferentAccount(accountKey: String): Boolean = settings.accountKey != accountKey

    /**
     * Called when the user turns sync on: queues every local activity the server has not seen. When [accountKey] differs from the one the bookkeeping
     * was built for, that bookkeeping is reset first, so nothing from another account or server is pushed, skipped or inherited.
     */
    fun enable(baseUrl: String, accountKey: String? = null) {
        if (accountKey != null) { if (settings.accountKey != accountKey) resetSyncState(); settings.accountKey = accountKey }
        settings.baseUrl = baseUrl; settings.enabled = true
        store.listActivities().filter { outbox.latestVersion(it.id) == null }.forEach { s -> dtoOf(s.id)?.let { offlineEngine().enqueueCreate(it) } }
        scheduler.schedule()
    }

    fun disable() { settings.enabled = false }

    /** Workouts, plans, the goal and the profile are saved with a dirty flag; this only asks for a sync run when sync is on. */
    fun onDocumentsChanged() { if (settings.enabled) scheduler.schedule() }

    val documents by lazy { AppDocumentStore(database) }

    fun runOnce(transport: SyncTransport? = null): SyncReport {
        val url = settings.baseUrl
        if (!settings.enabled || (transport == null && url == null)) return SyncReport(SyncOutcome.OK, detail = "sync is off")
        val t = transport ?: transportFactory(url!!, tokens)
        val activities = engine(t).runOnce()
        // Documents follow activities. A run that already needs a sign in does not try again with the same token.
        val docs = if (activities.outcome != SyncOutcome.AUTH_REQUIRED && t is DocumentTransport) DocumentSyncEngine(documents, t).runOnce() else null
        val outcome = when { activities.outcome != SyncOutcome.OK -> activities.outcome; docs != null -> docs.outcome; else -> SyncOutcome.OK }
        val report = activities.copy(outcome = outcome, docs = docs)
        settings.lastReport = "${report.outcome}: accepted=${report.accepted} duplicates=${report.duplicates} conflicts=${report.conflictsResolved} rejected=${report.rejected} pulled=${report.pulled}" +
            (report.detail?.let { " ($it)" } ?: "") +
            (docs?.let { "; documents: sent=${it.pushed + it.deleted} received=${it.pulled} conflicts=${it.conflicts}" + it.notes.joinToString("") { n -> "\n$n" } } ?: "")
        return report
    }

    companion object {
        fun from(context: Context, database: RecoveredFitnessDatabase) = SyncCoordinator(database, SyncSettings(context.applicationContext), TokenVault(context.applicationContext), WorkManagerSyncScheduler(context.applicationContext))
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val database = RecoveredFitnessDatabase(applicationContext)
        return try {
            when (SyncCoordinator.from(applicationContext, database).runOnce().outcome) {
                SyncOutcome.OFFLINE_RETRY -> Result.retry()
                else -> Result.success() // AUTH_REQUIRED and permanent failures wait for the user; the state is kept in the outbox
            }
        } catch (e: Exception) { Result.retry() } finally { database.close() }
    }
    companion object { const val UNIQUE_NAME = "activity-sync" }
}
