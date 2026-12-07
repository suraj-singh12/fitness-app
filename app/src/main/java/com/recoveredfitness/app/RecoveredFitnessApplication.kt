package com.recoveredfitness.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.recording.HeartRateSessionBinding
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sensors.BleHeartRateClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RecoveredFitnessApplication : Application() {
    val database: RecoveredFitnessDatabase by lazy { RecoveredFitnessDatabase(this) }
    val container: com.recoveredfitness.app.ui.AppContainer by lazy { com.recoveredfitness.app.ui.AppContainer(this, database) }
    val sensorClient: BleHeartRateClient by lazy { BleHeartRateClient(this) }
    val sensorStore: SensorSampleStore by lazy { SensorSampleStore(database) }
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(RecordingChannels.RECORDING, getString(R.string.notification_channel_recording), NotificationManager.IMPORTANCE_LOW))
        applicationScope.launch {
            sensorClient.measurement.collect { measurement ->
                val sessionId = HeartRateSessionBinding.sessionIdFor(RecordingStateCenter.snapshot.value)
                if (measurement != null && sessionId != null) {
                    runCatching {
                        sensorStore.saveHeartRate(measurement.timestampMillis, measurement.measurement.heartRateBpm, sessionId, measurement.measurement.rrIntervalsMilliseconds)
                    }.onFailure { RecordingStateCenter.postNotice("Heart-rate sample could not be saved: ${it.message}") }
                }
            }
        }
        applicationScope.launch {
            sensorClient.live.collect { reading ->
                val sessionId = HeartRateSessionBinding.sessionIdFor(RecordingStateCenter.snapshot.value)
                if (reading != null && sessionId != null) {
                    runCatching { sensorStore.saveLiveReading(reading, sessionId) }
                        .onFailure { RecordingStateCenter.postNotice("Sensor sample could not be saved: ${it.message}") }
                }
            }
        }
    }

    override fun onTerminate() {
        sensorClient.disconnect()
        super.onTerminate()
    }
}

object RecordingChannels { const val RECORDING = "activity-recording" }
