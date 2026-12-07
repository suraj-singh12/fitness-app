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
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.recoveredfitness.app.MainActivity
import com.recoveredfitness.app.R
import com.recoveredfitness.app.RecordingChannels
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecordingCheckpointStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RecoveryDiagnosticsStore
import com.recoveredfitness.app.data.RecoveryResult
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.LocationQuality
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.recording.AutoPauseConfig
import com.recoveredfitness.core.recording.AutoPauseDecision
import com.recoveredfitness.core.recording.AutoPauseDetector
import com.recoveredfitness.core.recording.LocationQualityGate
import com.recoveredfitness.core.recording.RecordingState

/** Android adapter for [RecordingController]. It owns location updates and the notification, nothing else. */
class RecordingService : Service(), LocationListener {
    private val database by lazy { RecoveredFitnessDatabase(this) }
    private val controller by lazy {
        RecordingController(RecordingCheckpointStore(database), ActivityStore(database), RecoveryDiagnosticsStore(database), SystemRecordingClock(this),
            onActivitySaved = { id -> com.recoveredfitness.app.sync.SyncCoordinator.from(this, database).onActivitySaved(id) })
    }
    private var locationManager: LocationManager? = null
    private var recoveryResult: RecoveryResult = RecoveryResult.None
    private var tracking = false
    private var autoPause: AutoPauseDetector? = null
    private val prefs by lazy { RecordingPrefs(this) }

    override fun onCreate() {
        super.onCreate()
        recoveryResult = controller.recover()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent)
            ACTION_PAUSE -> if (controller.pause()) { autoPause?.onManualStateChange(); updateNotification() }
            ACTION_RESUME -> if (controller.resume()) { autoPause?.onManualStateChange(); updateNotification() }
            ACTION_STOP -> stopRecording()
            ACTION_DISCARD -> discardRecording(intent.getBooleanExtra(EXTRA_CONFIRMED, false))
            null -> resumeAfterRestart()
        }
        return START_STICKY
    }

    /** Sticky restart delivers a null intent: re-enter the foreground and resume location updates for the restored recording. */
    private fun resumeAfterRestart() {
        if (!controller.isActive) { stopSelf(); return }
        startForeground(1, notification(statusText()))
        if (controller.snapshot.state == RecordingState.RECORDING && !beginLocationUpdates()) {
            RecordingStateCenter.postNotice("Location updates could not be resumed after the restart. Open the app to stop or resume the recording.")
        }
    }

    private fun startRecording(intent: Intent) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            RecordingStateCenter.postNotice("Recording not started: location permission is missing")
            stopSelf(); return
        }
        if (!controller.isActive) {
            val type = runCatching { ActivityType.valueOf(intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "") }.getOrDefault(ActivityType.RUN)
            if (!controller.start(type)) { stopSelf(); return }
        }
        startForeground(1, notification(statusText()))
        if (controller.snapshot.state == RecordingState.RECORDING && !beginLocationUpdates()) {
            RecordingStateCenter.postNotice("Recording not started: no location provider is enabled")
            controller.discard(confirmed = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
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

    private fun stopRecording() {
        when (val outcome = controller.stop()) {
            is StopOutcome.Saved, is StopOutcome.NotSaved -> {
                endLocationUpdates()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            // The recording is intact; keep the service alive so the user can retry.
            is StopOutcome.Failed -> updateNotification()
        }
    }

    private fun discardRecording(confirmed: Boolean) {
        if (!controller.discard(confirmed)) return
        endLocationUpdates()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onLocationChanged(location: Location) {
        handleAutoPause(location)
        // Paused, idle and stopped recordings never persist samples; the controller enforces it as well.
        if (controller.snapshot.state != RecordingState.RECORDING) return
        val assessment = LocationQualityGate.assess(location.time, System.currentTimeMillis(), if (location.hasAccuracy()) location.accuracy else null)
        if (assessment.quality == LocationQuality.REJECTED) return
        controller.onSample(GeoPoint(
            timestampMillis = location.time,
            latitudeDegrees = location.latitude,
            longitudeDegrees = location.longitude,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            horizontalAccuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            sensorSpeedMetersPerSecond = if (location.hasSpeed()) location.speed else null
        ))
        updateNotification()
    }

    /** Runs for recording and for AUTO-paused samples, so movement can end a pause the detector started. Manual pauses are never ended here. */
    private fun handleAutoPause(location: Location) {
        if (!prefs.autoPause) { autoPause = null; return }
        val state = controller.snapshot.state
        if (state != RecordingState.RECORDING && state != RecordingState.PAUSED) return
        val detector = autoPause ?: AutoPauseDetector(AutoPauseConfig.forActivity(controller.snapshot.activityType ?: ActivityType.OTHER)).also { autoPause = it }
        val decision = detector.onSample(location.time, if (location.hasSpeed()) location.speed.toDouble() else null,
            if (location.hasAccuracy()) location.accuracy else null, state == RecordingState.RECORDING)
        when (decision) {
            AutoPauseDecision.PAUSE -> if (controller.pause(PauseType.AUTO)) updateNotification()
            AutoPauseDecision.RESUME -> if (controller.resume()) updateNotification()
            AutoPauseDecision.NONE -> Unit
        }
    }

    private fun statusText(): String =
        (if (controller.snapshot.state == RecordingState.PAUSED) (if (autoPause?.isAutoPaused == true) "Auto-paused" else "Recording paused") else "Recording active") + " • ${controller.snapshot.points.size} samples"

    private fun updateNotification() { startForeground(1, notification(statusText())) }

    private fun notification(text: String): Notification {
        val paused = controller.snapshot.state == RecordingState.PAUSED
        val openIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // Discarding is destructive, so the notification only opens the app on a confirmation dialog.
        val discardIntent = PendingIntent.getActivity(this, 5, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST_DISCARD, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, RecordingChannels.RECORDING)
            .setContentTitle(getString(R.string.notification_recording))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(openIntent)
            .addAction(0, if (paused) "Resume" else "Pause", serviceIntent(if (paused) ACTION_RESUME else ACTION_PAUSE, 2))
            .addAction(0, "Stop and save", serviceIntent(ACTION_STOP, 4))
            .addAction(0, "Discard...", discardIntent)
            .setOngoing(true)
            .build()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(this, requestCode, Intent(this, RecordingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onDestroy() {
        endLocationUpdates()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.recoveredfitness.app.recording.START"
        const val ACTION_PAUSE = "com.recoveredfitness.app.recording.PAUSE"
        const val ACTION_RESUME = "com.recoveredfitness.app.recording.RESUME"
        const val ACTION_STOP = "com.recoveredfitness.app.recording.STOP"
        const val EXTRA_ACTIVITY_TYPE = "com.recoveredfitness.app.recording.EXTRA_ACTIVITY_TYPE"
        const val ACTION_DISCARD = "com.recoveredfitness.app.recording.DISCARD"
        const val EXTRA_CONFIRMED = "com.recoveredfitness.app.recording.EXTRA_CONFIRMED"
    }
}
