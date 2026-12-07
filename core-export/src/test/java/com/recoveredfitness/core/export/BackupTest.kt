package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityTiming
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.CalculationProvenance
import com.recoveredfitness.core.domain.Discontinuity
import com.recoveredfitness.core.domain.DiscontinuityKind
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.PauseInterval
import com.recoveredfitness.core.domain.PauseType
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.domain.RecordingSegment
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.domain.Split
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val pass = "correct horse battery".toCharArray()

    private fun data(): FullExportData {
        val points = (0 until 200).map { i -> GeoPoint(1_700_000_000_000 + i * 1000L, 47.1234567 + i * 1e-5 / 3.0, 8.7654321 - i * 1e-5 / 7.0, if (i % 4 == 0) null else 400.1 + i / 3.0, if (i % 5 == 0) null else 3.5f + i * 0.1f, if (i % 3 == 0) null else 2.7f) }
        val metrics = ActivityMetrics(199_000, 190_000, 1234.5678901234, 12.3, 4.5, 6.2, 6.5, 8.1, 195_000)
        val summary = ActivitySummary("act-1", ActivityType.RUN, points.first().timestampMillis, points.last().timestampMillis, metrics,
            listOf(Split(1, 1000.0, 300_000, 3.33, true), Split(2, 234.5, 80_000, 2.93, false)), "Lunch \"run\" \u00e9\n", null, 1_700_000_500_000)
        val timing = ActivityTiming(listOf(RecordingSegment(0, summary.startedAtMillis, 0, summary.endedAtMillis, 195_000)),
            listOf(PauseInterval(0, PauseType.AUTO, summary.startedAtMillis + 5000, 0, summary.startedAtMillis + 9000, 4000)), listOf(Discontinuity(summary.startedAtMillis + 50_000, DiscontinuityKind.PROCESS_RESTART, 1500, "restart")))
        val prov = CalculationProvenance("activity-calc/2", mapOf("b" to "2", "a" to "1"), "hash")
        val sensors = (0 until 50).map { ExportedSensorSample(summary.startedAtMillis + it * 4000L, SensorTypes.HEART_RATE, 120.0 + it, "bpm", if (it % 10 == 0) "800,810" else null) }
        val bare = RecordedActivity(ActivitySummary("act-2", ActivityType.OTHER, 5, 6, ActivityMetrics(1, 1, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), emptyList()), emptyList())
        return FullExportData(1_700_001_000_000, listOf(ExportedActivity(RecordedActivity(summary, points, timing, prov), sensors), ExportedActivity(bare)),
            listOf(SavedRoute("route-1", "Loop", 99, listOf(GeoPoint(0, 1.0, 2.0, 3.0), GeoPoint(0, 1.5, 2.5)))))
    }

    @Test fun `full export read gives back equal data and rewriting gives identical bytes`() {
        val original = data()
        val json = FullExport.write(original)
        val read = FullExport.read(json)
        assertEquals(original, read)
        assertEquals(json, FullExport.write(read))
    }

    @Test fun `backup restore returns byte identical activities`() {
        val original = data()
        val container = BackupCrypto.backup(original, pass, iterations = 2_000)
        val restored = BackupCrypto.restore(container, pass)
        assertEquals(original, restored)
        assertArrayEquals(FullExport.write(original).toByteArray(), FullExport.write(restored).toByteArray())
    }

    @Test fun `container does not contain plaintext and differs per encryption`() {
        val original = data()
        val a = BackupCrypto.backup(original, pass, 2_000); val b = BackupCrypto.backup(original, pass, 2_000)
        assertFalse(String(a, Charsets.ISO_8859_1).contains("act-1")); assertFalse(a.contentEquals(b))
    }

    @Test fun `wrong passphrase tampering and header changes are rejected`() {
        val container = BackupCrypto.backup(data(), pass, 2_000)
        assertThrows(BackupException::class.java) { BackupCrypto.restore(container, "wrong passphrase!".toCharArray()) }
        val bodyFlip = container.copyOf().also { it[container.size - 20] = (it[container.size - 20].toInt() xor 1).toByte() }
        assertThrows(BackupException::class.java) { BackupCrypto.restore(bodyFlip, pass) }
        val saltFlip = container.copyOf().also { it[12] = (it[12].toInt() xor 1).toByte() }
        assertThrows(BackupException::class.java) { BackupCrypto.restore(saltFlip, pass) }
        val badMagic = container.copyOf().also { it[0] = 'X'.code.toByte() }
        assertThrows(BackupException::class.java) { BackupCrypto.restore(badMagic, pass) }
        assertThrows(BackupException::class.java) { BackupCrypto.restore(container.copyOf(20), pass) }
    }

    @Test fun `hostile iteration counts and short passphrases are refused`() {
        val container = BackupCrypto.backup(data(), pass, 2_000)
        val huge = container.copyOf().also { it[6] = 0x7f }
        assertThrows(BackupException::class.java) { BackupCrypto.restore(huge, pass) }
        assertThrows(BackupException::class.java) { BackupCrypto.backup(data(), "short".toCharArray(), 2_000) }
    }

    @Test fun `unknown format or version is rejected`() {
        assertThrows(FullExport.FormatException::class.java) { FullExport.read("{\"format\":\"other\"}") }
        assertThrows(FullExport.FormatException::class.java) { FullExport.read("{\"format\":\"recovered-fitness-export\",\"version\":99,\"exportedAtMillis\":1,\"activities\":[],\"routes\":[]}") }
        assertThrows(FullExport.FormatException::class.java) { FullExport.read("not json") }
        assertTrue(FullExport.read(FullExport.write(FullExportData(1, emptyList()))).activities.isEmpty())
    }
}
