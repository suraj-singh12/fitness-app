package com.recoveredfitness.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sensors.BleHeartRateClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RecoveredFitnessApplication : Application() {
    val database: RecoveredFitnessDatabase by lazy { RecoveredFitnessDatabase(this) }
    val sensorClient: BleHeartRateClient by lazy { BleHeartRateClient(this) }
    val sensorStore: SensorSampleStore by lazy { SensorSampleStore(database) }
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(RecordingChannels.RECORDING, getString(R.string.notification_channel_recording), NotificationManager.IMPORTANCE_LOW))
        applicationScope.launch {
            sensorClient.measurement.collect { measurement ->
                if (measurement != null) {
                    sensorStore.saveHeartRate(
                        measurement.timestampMillis,
                        measurement.measurement.heartRateBpm,
                        RecordingStateCenter.snapshot.value.sessionId,
                        measurement.measurement.rrIntervalsMilliseconds
                    )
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
