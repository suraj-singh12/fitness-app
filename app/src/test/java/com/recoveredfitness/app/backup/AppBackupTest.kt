package com.recoveredfitness.app.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RouteStore
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.domain.Split
import com.recoveredfitness.core.export.BackupException
import com.recoveredfitness.core.export.ExportedSensorSample
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppBackupTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val pass = "a long backup passphrase".toCharArray()

    private fun activity(id: String, start: Long): RecordedActivity {
        val pts = (0 until 30).map { GeoPoint(start + it * 1000L, 51.5 + it * 3e-5, -0.12 + it * 2e-5, if (it % 3 == 0) null else 30.0 + it * 0.1, 4.25f, if (it % 2 == 0) null else 2.5f) }
        val m = ActivityMetrics(29_000, 27_000, 140.123456789, 3.5, 1.25, 4.8, 5.1, 6.3, 28_000)
        val s = ActivitySummary(id, ActivityType.RUN, start, start + 29_000, m, listOf(Split(1, 100.0, 20_000, 5.0, true), Split(2, 40.123, 9_000, 4.4, false)), "Park run", "windy", start + 40_000)
        val timing = ActivityTiming(listOf(RecordingSegment(0, start, 0, start + 29_000, 28_000)), listOf(PauseInterval(0, PauseType.MANUAL, start + 5000, 0, start + 6000, 1000)))
        return RecordedActivity(s, pts, timing, CalculationProvenance("activity-calc/2", mapOf("type" to "RUN", "gate" to "default"), "abc123"))
    }

    private fun fresh(): RecoveredFitnessDatabase { context.deleteDatabase("recovered-fitness.db"); return RecoveredFitnessDatabase(context) }

    @Test fun `backup and restore into an empty database reproduces byte identical activities`() {
        val source = fresh()
        val store = ActivityStore(source)
        store.saveActivityWithSensors(activity("a1", 1_700_000_000_000), (0 until 10).map { ExportedSensorSample(1_700_000_000_000 + it * 3000L, "heart_rate", 130.0 + it, "bpm", if (it == 2) "812,805" else null) })
        store.saveActivityWithSensors(activity("a2", 1_700_100_000_000), emptyList())
        RouteStore(source).saveRoute(SavedRoute("r1", "Loop", 5, listOf(GeoPoint(0, 1.0, 2.0, 3.0), GeoPoint(0, 1.5, 2.5))))
        val originalExport = ByteArrayOutputStream().also { AppDataExporter(source) { 777 }.writeExport(it) }.toByteArray()
        val backup = ByteArrayOutputStream().also { AppDataExporter(source) { 777 }.writeBackup(it, pass, 2_000) }.toByteArray()
        source.close()

        val target = fresh()
        val report = AppDataExporter(target) { 777 }.restoreBackup(ByteArrayInputStream(backup), pass)
        assertEquals(RestoreReport(2, 0, 1, 0), report)
        val restoredExport = ByteArrayOutputStream().also { AppDataExporter(target) { 777 }.writeExport(it) }.toByteArray()
        assertArrayEquals(originalExport, restoredExport)
        assertEquals(activity("a1", 1_700_000_000_000).copy(summary = activity("a1", 1_700_000_000_000).summary), ActivityStore(target).loadActivity("a1"))
        assertEquals(10, SensorSampleStore(target).samplesFor("a1").size)

        val again = AppDataExporter(target).restoreBackup(ByteArrayInputStream(backup), pass)
        assertEquals(RestoreReport(0, 2, 0, 1), again) // restore is idempotent and never overwrites
        target.close()
    }

    @Test fun `encrypted training documents keep ownership and restore without upload or overwrite`() {
        val ownerA = "a".repeat(64)
        val ownerB = "b".repeat(64)
        val source = fresh()
        com.recoveredfitness.app.data.GoalStore(source).saveWeeklyDistanceGoal(5_000.0)
        com.recoveredfitness.app.data.GoalStore(source) { ownerA }.saveWeeklyDistanceGoal(12_000.0)
        com.recoveredfitness.app.data.AthleteProfileStore(source, owner = { ownerB })
            .save(com.recoveredfitness.app.data.AthleteProfile(maxHeartRate = 180))
        val exporter = AppDataExporter(source, owner = { ownerA })
        val backup = ByteArrayOutputStream().also { exporter.writeBackup(it, pass, 2_000) }.toByteArray()
        assertTrue(exporter.collect().trainingDocuments.isEmpty())
        val target = fresh()
        val other = AppDataExporter(target, owner = { ownerB }).restoreBackup(ByteArrayInputStream(backup), pass)
        assertEquals(1, other.documentsRestored)
        assertEquals(1, other.documentsSkipped)
        assertEquals(null, com.recoveredfitness.app.data.GoalStore(target) { ownerA }.weeklyDistanceGoal())
        val matching = AppDataExporter(target, owner = { ownerA }).restoreBackup(ByteArrayInputStream(backup), pass)
        assertEquals(1, matching.documentsRestored)
        assertEquals(1, matching.documentsSkipped)
        assertEquals(12_000.0, com.recoveredfitness.app.data.GoalStore(target) { ownerA }.weeklyDistanceGoal()?.targetValue)
        assertEquals(null, com.recoveredfitness.app.data.AthleteProfileStore(target, owner = { ownerB }).load().maxHeartRate)
        assertTrue(com.recoveredfitness.app.sync.AppDocumentStore(target) { ownerA }.dirty().isEmpty())
        target.close()
        source.close()
    }

    @Test fun `wrong passphrase and damaged files change nothing`() {
        val db = fresh()
        ActivityStore(db).saveActivity(activity("a1", 1_000))
        val backup = ByteArrayOutputStream().also { AppDataExporter(db).writeBackup(it, pass, 2_000) }.toByteArray()
        val target = fresh()
        assertThrows(BackupException::class.java) { AppDataExporter(target).restoreBackup(ByteArrayInputStream(backup), "wrong passphrase!!".toCharArray()) }
        assertThrows(BackupException::class.java) { AppDataExporter(target).restoreBackup(ByteArrayInputStream(backup.copyOf(backup.size - 3)), pass) }
        assertEquals(0, ActivityStore(target).listActivities().size)
        target.close(); db.close()
    }
}
