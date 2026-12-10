package com.recoveredfitness.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.core.sensors.LiveSensorReading
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveSensorStoreTest {
    @Test fun `cadence power and speed are stored as separate session rows`() {
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase("recovered-fitness.db")
        val db = RecoveredFitnessDatabase(ApplicationProvider.getApplicationContext<Context>())
        val store = SensorSampleStore(db)
        assertEquals(3, store.saveLiveReading(LiveSensorReading(1_000, cadence = 90.0, powerWatts = 210, speedMetersPerSecond = 8.0, source = "csc"), "s1"))
        assertEquals(1, store.saveLiveReading(LiveSensorReading(2_000, powerWatts = 220, source = "power"), "s1"))
        assertEquals(0, store.saveLiveReading(LiveSensorReading(3_000, source = "csc"), "s1"))
        val rows = store.samplesFor("s1")
        assertEquals(listOf("cadence", "power", "sensor_speed", "power"), rows.map { it.sensorType })
        assertEquals("rpm", rows[0].unit)
        db.close()
    }
}
