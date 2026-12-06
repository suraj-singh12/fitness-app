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
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.recording.ActivityCalculator
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingEvent
import com.recoveredfitness.core.recording.RecordingState
import com.recoveredfitness.core.recording.RecordingStateMachine
import com.recoveredfitness.core.recording.LocationQualityGate
import com.recoveredfitness.core.domain.LocationQuality

class RecordingService : Service(), LocationListener {
    private var machine = RecordingStateMachine()
    private var locationManager: LocationManager? = null
    private val database by lazy { RecoveredFitnessDatabase(this) }
    private val checkpointStore by lazy { RecordingCheckpointStore(database) }
    private val activityStore by lazy { ActivityStore(database) }

    override fun onCreate() {
        super.onCreate()
        checkpointStore.load()?.let { machine = RecordingStateMachine(it.copy(interruptionRecoverable = true)) }
        publish()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent)
            ACTION_PAUSE -> safely { machine.transition(RecordingEvent.Pause(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())); checkpointStore.save(machine.snapshot); publish(); updateNotification() }
            ACTION_RESUME -> safely { machine.transition(RecordingEvent.Resume(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())); checkpointStore.save(machine.snapshot); publish(); updateNotification() }
            ACTION_STOP -> stopRecording()
            ACTION_DISCARD -> discardRecording()
        }
        return START_STICKY
    }

    private fun startRecording(intent: Intent?) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return
        }
        locationManager = getSystemService(LocationManager::class.java)
        val provider = when {
            locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true -> LocationManager.GPS_PROVIDER
            locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            stopSelf()
            return
        }
        if (machine.snapshot.state == RecordingState.IDLE || machine.snapshot.state == RecordingState.STOPPED) {
            machine.transition(RecordingEvent.Start(ActivityType.valueOf(intent?.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: ActivityType.RUN.name), System.currentTimeMillis()))
        }
        checkpointStore.save(machine.snapshot)
        publish()
        startForeground(1, notification(if (machine.snapshot.state == RecordingState.PAUSED) "Recording paused" else "Recording active"))
        try {
            locationManager?.requestLocationUpdates(provider, 1_000L, 0f, this)
        } catch (_: SecurityException) {
            stopSelf()
        }
    }

    private fun stopRecording() {
        safely {
            machine.transition(RecordingEvent.Stop(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime()))
            persistFinishedActivity()
            checkpointStore.clear(machine.snapshot.sessionId)
            publish()
        }
        locationManager?.removeUpdates(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }


    private fun discardRecording() {
        safely {
            machine.transition(RecordingEvent.Stop(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime()))
            checkpointStore.clear(machine.snapshot.sessionId)
            publish()
        }
        locationManager?.removeUpdates(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onLocationChanged(location: Location) {
        val assessment = LocationQualityGate.assess(location.time, System.currentTimeMillis(), if (location.hasAccuracy()) location.accuracy else null)
        if (assessment.quality == LocationQuality.REJECTED) return
        machine.transition(RecordingEvent.Sample(GeoPoint(
            timestampMillis = location.time,
            latitudeDegrees = location.latitude,
            longitudeDegrees = location.longitude,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            horizontalAccuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            sensorSpeedMetersPerSecond = if (location.hasSpeed()) location.speed else null
        )))
        checkpointStore.appendSample(machine.snapshot, machine.snapshot.points.last())
        publish()
        updateNotification()
    }

    private fun persistFinishedActivity() {
        val snapshot = machine.snapshot
        val type = snapshot.activityType ?: return
        val started = snapshot.startedAtMillis ?: return
        val ended = snapshot.endedAtMillis ?: System.currentTimeMillis()
        if (snapshot.points.size < 2) return
        val calculation = ActivityCalculator(com.recoveredfitness.core.recording.CalculationPolicy.forActivity(type)).calculate(snapshot.points, snapshot.breakBeforeSourceIndices)
        val summary = ActivitySummary(id = snapshot.sessionId ?: java.util.UUID.randomUUID().toString(), type = type, startedAtMillis = started, endedAtMillis = ended, metrics = calculation.metrics, splits = calculation.splits)
        activityStore.saveActivity(RecordedActivity(summary, snapshot.points))
    }

    private fun updateNotification() {
        val state = (if (machine.snapshot.state == RecordingState.PAUSED) "Recording paused" else "Recording active") + " • ${machine.snapshot.points.size} samples"
        startForeground(1, notification(state))
    }

    private fun notification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, RecordingChannels.RECORDING)
            .setContentTitle(getString(R.string.notification_recording))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(openIntent)
            .addAction(0, if (machine.snapshot.state == RecordingState.PAUSED) "Resume" else "Pause", serviceIntent(if (machine.snapshot.state == RecordingState.PAUSED) ACTION_RESUME else ACTION_PAUSE, 2))
            .addAction(0, "Stop", serviceIntent(ACTION_STOP, 4))
            .addAction(0, "Discard", serviceIntent(ACTION_DISCARD, 5))
            .setOngoing(true)
            .build()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(this, requestCode, Intent(this, RecordingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun publish() = RecordingStateCenter.publish(machine.snapshot)

    private fun safely(block: () -> Unit) {
        try { block() } catch (_: IllegalArgumentException) { stopSelf() }
    }

    override fun onDestroy() {
        locationManager?.removeUpdates(this)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.recoveredfitness.app.recording.START"
        const val ACTION_PAUSE = "com.recoveredfitness.app.recording.PAUSE"
        const val ACTION_RESUME = "com.recoveredfitness.app.recording.RESUME"
        const val ACTION_STOP = "com.recoveredfitness.app.recording.STOP"
        const val EXTRA_ACTIVITY_TYPE = "com.recoveredfitness.app.recording.EXTRA_ACTIVITY_TYPE"
        const val ACTION_DISCARD = "com.recoveredfitness.app.recording.DISCARD"
    }
}
