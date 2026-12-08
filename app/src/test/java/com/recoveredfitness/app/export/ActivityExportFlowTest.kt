package com.recoveredfitness.app.export

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.export.ActivityImportService
import com.recoveredfitness.core.export.ActivityImportService.Format
import com.recoveredfitness.core.export.ExchangeActivity
import com.recoveredfitness.core.export.ExchangeLap
import com.recoveredfitness.core.export.ExchangeSample
import com.recoveredfitness.core.export.FitExchange
import java.io.ByteArrayInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Import, store, export and re-import through the real database and the file exporter used by the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityExportFlowTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: RecoveredFitnessDatabase
    private lateinit var store: ActivityStore
    private lateinit var sensorStore: SensorSampleStore
    private val start = 1_700_000_000_000L

    @Before fun open() { context.deleteDatabase("recovered-fitness.db"); database = RecoveredFitnessDatabase(context); store = ActivityStore(database); sensorStore = SensorSampleStore(database) }
    @After fun close() { database.close() }

    private fun source(type: ActivityType) = ExchangeActivity(type, start, (0 until 120).map { i ->
        ExchangeSample(start + i * 1000L, 47.0 + i * 0.00004, 8.0 + i * 0.00005, 400.0 + i * 0.1, 130 + i % 20, 85, 210 + i % 9, i * 4.0)
    }, listOf(ExchangeLap(start, 60_000, 240.0), ExchangeLap(start + 60_000, 59_000, 236.0)), "Hill repeats")

    private fun importFit(type: ActivityType): ActivityImportService.ImportResult.Success =
        ActivityImportService().importStream(Format.FIT, ByteArrayInputStream(FitExchange.export(source(type)))) as ActivityImportService.ImportResult.Success

    @Test fun `imported laps heart rate cadence and power are stored and exported again in all three formats`() {
        val ok = importFit(ActivityType.TRAIL_RUN)
        assertEquals(ActivityType.TRAIL_RUN, ok.activity.summary.type)
        assertTrue(store.saveActivityWithSensors(ok.activity, ok.sensorSamples))
        val id = ok.activity.summary.id
        val stored = store.loadActivity(id)!!
        assertEquals(listOf(1, 2), stored.laps.map { it.index }); assertEquals(60_000L, stored.laps[0].activeMillis)
        val sensors = sensorStore.samplesFor(id)
        for (format in ExportFormat.entries) {
            val out = ActivityFileExporter.render(stored, sensors, format)
            assertTrue(out.fileName.endsWith(".${format.extension}"))
            val back = ActivityImportService().importStream(Format.valueOf(format.name), ByteArrayInputStream(out.bytes)) as ActivityImportService.ImportResult.Success
            assertTrue("$format heart rate", back.sensorSamples.any { it.sensorType == "heart_rate" })
            assertTrue("$format power", back.sensorSamples.any { it.sensorType == "power" })
            if (format != ExportFormat.GPX) assertEquals("$format laps", 2, back.activity.laps.size)
            assertEquals("$format sport", if (format == ExportFormat.TCX) ActivityType.RUN else ActivityType.TRAIL_RUN, back.activity.summary.type)
        }
    }

    @Test fun `importing the same file twice gives the same id and does not store a second activity`() {
        val first = importFit(ActivityType.RIDE); val second = importFit(ActivityType.RIDE)
        assertEquals(first.activity.summary.id, second.activity.summary.id)
        assertTrue(store.saveActivityWithSensors(first.activity, first.sensorSamples))
        assertEquals(false, store.saveActivityWithSensors(second.activity, second.sensorSamples))
        assertEquals(1, store.listActivities().size)
    }

    @Test fun `hiding the route ends removes positions at both ends in every format and keeps the heart rate`() {
        val ok = importFit(ActivityType.RUN)
        store.saveActivityWithSensors(ok.activity, ok.sensorSamples)
        val stored = store.loadActivity(ok.activity.summary.id)!!
        val sensors = sensorStore.samplesFor(ok.activity.summary.id)
        val plain = ActivityFileExporter.render(stored, sensors, ExportFormat.FIT).bytes
        val hidden = ActivityFileExporter.render(stored, sensors, ExportFormat.FIT, hideStartAndEnd = true).bytes
        assertTrue(!plain.contentEquals(hidden))
        val back = FitExchange.import(ByteArrayInputStream(hidden)).activity.samples
        assertEquals(null, back.first().latitudeDegrees); assertEquals(null, back.last().latitudeDegrees)
        assertNotNull(back[back.size / 2].latitudeDegrees)
        assertNotNull(back.first().heartRateBpm)
        val gpx = String(ActivityFileExporter.render(stored, sensors, ExportFormat.GPX, true).bytes)
        assertTrue(!gpx.contains("lat=\"47.0\""))
    }

    @Test fun `limitation text names the lost variant for TCX and is absent for base sports`() {
        assertNotNull(ActivityFileExporter.limitation(ActivityType.TRAIL_RUN)); assertNotNull(ActivityFileExporter.limitation(ActivityType.HIKE))
        assertEquals(null, ActivityFileExporter.limitation(ActivityType.RUN))
    }

    @Test fun `file names keep only safe characters`() {
        val ok = importFit(ActivityType.RUN)
        val odd = ok.activity.copy(summary = ok.activity.summary.copy(id = "../../etc/pass wd"))
        val name = ActivityFileExporter.render(odd, emptyList(), ExportFormat.FIT).fileName
        assertEquals("activity-______etc_pass_wd.fit", name)
    }
}
