package com.recoveredfitness.app.recording

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.recoveredfitness.app.ui.AppActivity
import com.recoveredfitness.app.RecoveredFitnessApplication
import com.recoveredfitness.app.sync.SyncSettings
import com.recoveredfitness.app.data.TrainingStore
import com.recoveredfitness.core.domain.LiveValues
import com.recoveredfitness.app.R
import com.recoveredfitness.app.RecordingChannels
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.LocationQuality
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.recording.AutoPauseConfig
import com.recoveredfitness.core.recording.AutoPauseDecision
import com.recoveredfitness.core.recording.AutoPauseDetector
import com.recoveredfitness.core.recording.LocationQualityGate
import com.recoveredfitness.core.recording.RecordingState

/**
 * Android adapter for [RecordingController]. It owns location updates and the notification, nothing else.
 *
 * Threading (OI-148): the main thread only receives Android callbacks, touches the LocationManager and the notification. Every call into
 * [RecordingController], and so every database write, the finalization transaction and the track calculation, runs on [worker]. Results come
 * back to the main thread through [main]. The service stays in the foreground until finalization has finished.
 */
class RecordingService : Service(), LocationListener {
    private val databaseDelegate = lazy { RecoveredFitnessDatabase(this) }
    private val database by databaseDelegate
    private val controller by lazy {
        RecordingController(RecordingCheckpointStore(database), ActivityStore(database), RecoveryDiagnosticsStore(database), SystemRecordingClock(this),
            onActivitySaved = { id -> com.recoveredfitness.app.sync.SyncCoordinator.from(this, database).onActivitySaved(id) })
    }
    private val main = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null
    private var tracking = false
    private var saveSession: String? = null
    private var destroyed = false
    private var finished = false // main thread only: no notification refresh once the service is finishing
    private var droppedNotified = false // main thread only
    private var autoPause: AutoPauseDetector? = null // worker thread only
    private var motion: com.recoveredfitness.core.recording.MotionEvidence? = null
    private val prefs by lazy { RecordingPrefs(this) }

    private val cuePlayback = WorkoutCuePlayback(this)
    private val syncSettings by lazy { SyncSettings(this) }
    private var guidanceGeneration = 0
    private var lastFixNanos = 0L

    // Schedule the next tick only after the worker returns, so a storage stall cannot pile up timer commands.
    private val cueTick = object : Runnable {
        override fun run() {
            val generation = guidanceGeneration
            worker.command {
                val update = runCatching { controller.updateWorkout(workoutValues()) }.getOrElse {
                    reportFailure(it)
                    null
                }
                val scheduled = controller.isActive && controller.hasWorkout
                main.post { if (generation == guidanceGeneration) publishWorkout(update, scheduled) }
            }
        }
    }

    private fun workoutValues(): LiveValues {
        val clock = System.currentTimeMillis()
        val client = (application as? RecoveredFitnessApplication)?.sensorClient
        val hr = client?.measurement?.value?.takeIf { clock - it.timestampMillis in 0..10_000L }?.measurement?.heartRateBpm
        val power = client?.live?.value?.takeIf { clock - it.timestampMillis in 0..5_000L }?.powerWatts
        val pace = controller.snapshot.activityType?.let { type ->
            RecordingStateCenter.live.value.speedAt(clock, type, client?.live?.value)
        }?.takeIf { it >= 0.3 }?.let { 1000.0 / it }
        return LiveValues(hr, pace, power)
    }

    private fun publishWorkout(update: WorkoutUpdate?, scheduled: Boolean) {
        if (finished) return
        val visible = update?.takeIf { it.live.owner == syncSettings.documentOwner() }
        RecordingStateCenter.publishWorkout(visible?.live)
        val cue = visible?.cue
        if (cue != null && prefs.cues && RecordingStateCenter.snapshot.value.state == RecordingState.RECORDING) {
            cuePlayback.play(cue.message, prefs.spokenCues)
        }
        if (scheduled) main.postDelayed(cueTick, 1_000)
    }

    private fun startWorkoutTicks() {
        guidanceGeneration++
        if (prefs.cues && prefs.spokenCues) cuePlayback.prepareSpeech()
        main.removeCallbacks(cueTick)
        main.post(cueTick)
    }

    private fun endWorkout() {
        guidanceGeneration++
        main.removeCallbacks(cueTick)
        cuePlayback.close()
        RecordingStateCenter.publishWorkout(null)
    }

    override fun onCreate() {
        super.onCreate()
        worker.command { controller.recover() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent)
            ACTION_PAUSE -> setPaused(true)
            ACTION_RESUME -> setPaused(false)
            ACTION_STOP -> stopRecording()
            ACTION_LAP -> worker.command { controller.markLap() }
            ACTION_DISCARD -> discardRecording(intent.getBooleanExtra(EXTRA_CONFIRMED, false))
            null, ACTION_REATTACH -> resumeAfterRestart()
        }
        return START_STICKY
    }

    private fun setPaused(paused: Boolean) {
        worker.command {
            val recoveredAuto = controller.snapshot.let { it.interruptionRecoverable && it.pausedByAuto() }
            val changed = if (paused) controller.pause() else !recoveredAuto && controller.resume()
            if (changed) {
                autoPause = null
                motion = null
            }
            val active = controller.isActive
            val guided = active && controller.hasWorkout
            main.post {
                if (destroyed || finished) return@post
                if (!active) { finish(); return@post }
                if (changed && paused) cuePlayback.pause()
                startForeground(1, notification(statusText()))
                if (guided && guidanceGeneration == 0) startWorkoutTicks()
                restoreLocationUpdates()
            }
        }
    }

    /** Sticky restart delivers a null intent: re-enter the foreground and resume location updates for the restored recording. */
    private fun resumeAfterRestart() {
        enterForegroundNow("Resuming recording")
        worker.command {
            // Recovery was queued first in onCreate, so the controller already holds the restored recording here.
            val active = runCatching { controller.isActive }.getOrElse { reportFailure(it); false }
            val guided = active && controller.hasWorkout
            if (!active) main.post { finish() }
            else main.post {
                if (destroyed) return@post
                finished = false
                startForeground(1, notification(statusText()))
                if (guided) startWorkoutTicks()
                restoreLocationUpdates()
            }
        }
    }

    private fun startRecording(intent: Intent) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            RecordingStateCenter.postNotice("Recording not started: location permission is missing")
            stopSelf(); return
        }
        val type = ActivityType.parse(intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "RUN").takeIf { it.recordable } ?: ActivityType.RUN
        enterForegroundNow("Starting recording")
        val owner = intent.getStringExtra(EXTRA_WORKOUT_OWNER).orEmpty()
        val workoutId = intent.getStringExtra(EXTRA_WORKOUT_ID)
        worker.command {
            val wasActive = controller.isActive
            val ok = wasActive || runCatching {
                val workout = if (workoutId != null && owner == syncSettings.documentOwner()) {
                    TrainingStore(database, owner = { owner }).workout(workoutId)?.takeIf { it.sport == type }
                } else null
                if (workoutId != null && workout == null) {
                    RecordingStateCenter.postNotice("The selected workout is unavailable. Recording started without guidance.")
                }
                controller.start(type, workout?.let { RecordingWorkout(it, owner) })
            }.getOrElse { reportFailure(it); false }
            val guided = ok && controller.hasWorkout
            main.post {
                if (destroyed) return@post
                if (!ok) { finish(); return@post }
                finished = false
                if (guided) startWorkoutTicks()
                startForeground(1, notification(statusText()))
                if (wasActive) restoreLocationUpdates()
                else if (!beginLocationUpdates()) {
                    RecordingStateCenter.postNotice("Recording not started: no location provider is enabled")
                    worker.command { controller.discard(confirmed = true); main.post { finish() } }
                }
            }
        }
    }

    /**
     * Main thread, synchronous. The platform requires startForeground shortly after startForegroundService, so it must not wait for the worker (a slow disk or a
     * large recovery would exceed the deadline). A placeholder notification is posted at once and replaced when the controller has answered.
     */
    private fun enterForegroundNow(text: String) {
        finished = false
        startForeground(1, notification(text))
    }

    private fun reportFailure(t: Throwable) = RecordingStateCenter.postNotice("Recording storage error: ${t.message}")

    private fun restoreLocationUpdates() {
        val restored = RecordingStateCenter.snapshot.value
        val needsLocation = restored.state == RecordingState.RECORDING || (prefs.autoPause && restored.pausedByAuto())
        if (needsLocation && !beginLocationUpdates()) {
            RecordingStateCenter.postNotice("Location updates could not be resumed. Open the app to stop or resume the recording.")
        }
    }

    private fun beginLocationUpdates(): Boolean {
        if (tracking) return true
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false
        val manager = getSystemService(LocationManager::class.java).also { locationManager = it }
        val provider = when {
            manager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true -> LocationManager.GPS_PROVIDER
            manager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true -> LocationManager.NETWORK_PROVIDER
            else -> return false
        }
        return try {
            manager.requestLocationUpdates(provider, 1_000L, 0f, this)
            tracking = true
            true
        } catch (_: SecurityException) { false }
    }

    private fun endLocationUpdates() {
        locationManager?.removeUpdates(this)
        tracking = false
    }

    /** Main thread. Ends location updates, removes the notification and stops the service. */
    private fun finish() {
        if (destroyed) return
        finished = true
        endWorkout()
        endLocationUpdates()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Finalization runs on the worker; the service remains a foreground service until it reports back. */
    private fun stopRecording() {
        val snapshot = RecordingStateCenter.snapshot.value
        val id = snapshot.sessionId ?: return
        if (snapshot.state != RecordingState.RECORDING && snapshot.state != RecordingState.PAUSED) return
        if (!RecordingStateCenter.beginSave(id)) return
        saveSession = id
        worker.command {
            // The continuation below must always run, otherwise a throwing stop would leave the notification and the service stranded.
            val outcome = runCatching { controller.stop(keepWithoutEnoughLocations = true) }.getOrElse { reportFailure(it); StopOutcome.Failed(it) }
            main.post {
                saveSession = null
                when (outcome) {
                    is StopOutcome.Saved, is StopOutcome.NotSaved -> {
                        RecordingStateCenter.finishSave(id, null)
                        if (!destroyed) finish()
                    }
                    StopOutcome.NeedsLocations -> {
                        RecordingStateCenter.finishSave(id, SaveState.NeedsLocations(id))
                        if (!destroyed) updateNotification()
                    }
                    is StopOutcome.Failed -> {
                        RecordingStateCenter.finishSave(id, SaveState.Failed(id))
                        if (!destroyed) updateNotification()
                    }
                }
            }
        }
    }

    private fun discardRecording(confirmed: Boolean) {
        worker.command { if (controller.discard(confirmed)) main.post { finish() } }
    }

    override fun onLocationChanged(location: Location) {
        // Main thread: copy what is needed out of the Location, then hand everything else to the worker in arrival order.
        val now = System.currentTimeMillis()
        val time = location.time
        val fixNanos = location.elapsedRealtimeNanos
        if (fixNanos > 0) {
            val age = android.os.SystemClock.elapsedRealtimeNanos() - fixNanos
            if (age !in -2_000_000_000L..10_000_000_000L || fixNanos <= lastFixNanos) return
            lastFixNanos = fixNanos
        }
        if (time < 0 || location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0) return
        val accuracy = if (location.hasAccuracy()) location.accuracy.takeIf { it.isFinite() && it >= 0 } ?: return else null
        val speed = location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0 &&
            (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond in 0f..maxOf(0.6f, it * 0.25f)) }
        val point = GeoPoint(
            timestampMillis = time,
            latitudeDegrees = location.latitude,
            longitudeDegrees = location.longitude,
            altitudeMeters = location.altitude.takeIf { location.hasAltitude() && it.isFinite() &&
                (!location.hasVerticalAccuracy() || location.verticalAccuracyMeters in 0f..10f) },
            horizontalAccuracyMeters = accuracy,
            sensorSpeedMetersPerSecond = speed
        )
        val accepted = worker.sample { processLocation(point, now) }
        if (!accepted && !droppedNotified) {
            droppedNotified = true
            RecordingStateCenter.postNotice("Storage is too slow to keep up. Some location samples were skipped.")
        } else if (accepted && worker.pendingSampleCount == 0) droppedNotified = false
    }

    /** Worker thread. */
    private fun processLocation(point: GeoPoint, receivedAtMillis: Long) {
        val assessment = LocationQualityGate.assess(point.timestampMillis, receivedAtMillis, point.horizontalAccuracyMeters)
        if (assessment.quality == LocationQuality.REJECTED) {
            autoPause = null
            motion = null
            return
        }
        if (controller.snapshot.state == RecordingState.RECORDING && !controller.accepts(point)) return
        handleAutoPause(point)
        if (controller.snapshot.state != RecordingState.RECORDING) return
        controller.onSample(point)
        updateNotification()
    }

    /** Runs for recording and for AUTO-paused samples, so movement can end a pause the detector started. Manual pauses are never ended here. */
    private fun handleAutoPause(point: GeoPoint) {
        val state = controller.snapshot.state
        if (state != RecordingState.RECORDING && state != RecordingState.PAUSED) return
        val snapshot = controller.snapshot
        if (state == RecordingState.RECORDING && !prefs.autoPause || state == RecordingState.PAUSED && !snapshot.pausedByAuto()) {
            autoPause = null
            motion = null
            return
        }
        val detector = autoPause ?: AutoPauseDetector(
            AutoPauseConfig.forActivity(snapshot.activityType ?: ActivityType.OTHER), snapshot.pausedByAuto()
        ).also { autoPause = it }
        val type = snapshot.activityType ?: return
        val evidence = motion ?: com.recoveredfitness.core.recording.MotionEvidence(type).also { motion = it }
        val decision = detector.onSample(point.timestampMillis, evidence.observe(point), point.horizontalAccuracyMeters, state == RecordingState.RECORDING)
        try {
            when (decision) {
                AutoPauseDecision.PAUSE -> if (controller.pause(PauseType.AUTO)) {
                    main.post { cuePlayback.pause() }
                    updateNotification()
                }
                AutoPauseDecision.RESUME -> if (controller.resume()) updateNotification()
                AutoPauseDecision.NONE -> Unit
            }
        } catch (error: Exception) {
            autoPause = null
            motion = null
            throw error
        }
    }

    private fun com.recoveredfitness.core.recording.RecordingSnapshot.pausedByAuto(): Boolean =
        state == RecordingState.PAUSED && pauses.lastOrNull()?.let { it.type == PauseType.AUTO && it.durationMillis == null } == true

    /** Main thread only: reads the published state, never the controller. */
    private fun statusText(): String {
        val snapshot = RecordingStateCenter.snapshot.value
        when (RecordingStateCenter.saveState.value) {
            is SaveState.NeedsLocations -> return "Open the recording to review location availability"
            is SaveState.Failed -> return "Open the recording to retry saving"
            else -> Unit
        }
        return (if (snapshot.state == RecordingState.PAUSED) (if (snapshot.pausedByAuto()) "Auto-paused" else "Recording paused") else "Recording active")
    }

    /** Callable from any thread; the notification is built and posted on the main thread. */
    private fun updateNotification() { main.post { if (!finished) startForeground(1, notification(statusText())) } }

    private fun notification(text: String): Notification {
        val snapshot = RecordingStateCenter.snapshot.value
        val paused = snapshot.state == RecordingState.PAUSED
        val recoveredAuto = snapshot.interruptionRecoverable && snapshot.pausedByAuto()
        val openIntent = PendingIntent.getActivity(this, 0, Intent(this, AppActivity::class.java).putExtra(AppActivity.EXTRA_OPEN_RECORDING, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Discarding is destructive, so the notification only opens the app on a confirmation dialog.
        val discardIntent = PendingIntent.getActivity(this, 5, Intent(this, AppActivity::class.java).putExtra(AppActivity.EXTRA_REQUEST_DISCARD, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, RecordingChannels.RECORDING)
            .setContentTitle(getString(R.string.notification_recording))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(openIntent)
            .apply {
                if (!recoveredAuto) addAction(0, if (paused) "Resume" else "Pause", serviceIntent(if (paused) ACTION_RESUME else ACTION_PAUSE, 2))
            }
            .addAction(0, "Stop and save", serviceIntent(ACTION_STOP, 4))
            .addAction(0, "Discard...", discardIntent)
            .setOngoing(true)
            .build()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(this, requestCode, Intent(this, RecordingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Test hook: waits until the worker is idle and every main-thread callback it posted has run. */
    internal fun awaitIdleForTest(drainMain: () -> Unit) {
        repeat(3) {
            check(worker.awaitIdle()) { "recording worker did not become idle" }
            drainMain()
        }
    }

    override fun onDestroy() {
        destroyed = true
        saveSession?.let { RecordingStateCenter.finishSave(it, SaveState.Failed(it)) }
        finished = true
        endWorkout()
        endLocationUpdates()
        worker.command { if (databaseDelegate.isInitialized()) database.close() }
        super.onDestroy()
    }

    companion object {
        // Drain an instance's pending writes before the replacement instance reads the same database.
        private val worker = RecordingWorker(onTaskFailure = { RecordingStateCenter.postNotice("Recording storage error: ${it.message}") })
        const val ACTION_START = "com.recoveredfitness.app.recording.START"
        const val ACTION_PAUSE = "com.recoveredfitness.app.recording.PAUSE"
        const val ACTION_REATTACH = "com.recoveredfitness.app.recording.REATTACH"
        const val ACTION_RESUME = "com.recoveredfitness.app.recording.RESUME"
        const val ACTION_LAP = "com.recoveredfitness.record.LAP"
        const val ACTION_STOP = "com.recoveredfitness.app.recording.STOP"
        const val EXTRA_WORKOUT_ID = "workout_id"
        const val EXTRA_WORKOUT_OWNER = "workout_owner"
        const val EXTRA_ACTIVITY_TYPE = "com.recoveredfitness.app.recording.EXTRA_ACTIVITY_TYPE"
        const val ACTION_DISCARD = "com.recoveredfitness.app.recording.DISCARD"
        const val EXTRA_CONFIRMED = "com.recoveredfitness.app.recording.EXTRA_CONFIRMED"
    }
}
