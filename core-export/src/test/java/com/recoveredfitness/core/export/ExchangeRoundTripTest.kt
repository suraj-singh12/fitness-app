package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExchangeRoundTripTest {
    private val start = 1_700_000_000_000L

    private fun activity(type: ActivityType = ActivityType.RIDE, withSensors: Boolean = true): ExchangeActivity {
        val samples = (0 until 60).map { i ->
            ExchangeSample(start + i * 1000L, 47.0 + i * 0.00005, 8.0 + i * 0.00007, 400.0 + i * 0.2,
                if (withSensors && i % 7 != 3) 120 + i else null, if (withSensors) 80 + i % 5 else null, if (withSensors && i % 11 != 0) 200 + i else null, i * 5.5)
        }
        val laps = listOf(ExchangeLap(start, 30_000, 165.0, 12), ExchangeLap(start + 30_000, 29_000, 159.5, null))
        return ExchangeActivity(type, start, samples, laps, "Evening <ride> & more")
    }

    private fun assertSamples(expected: ExchangeActivity, actual: ExchangeActivity, altTolerance: Double = 1e-9, posTolerance: Double = 1e-9, timeToleranceMillis: Long = 0, distance: Boolean = true, cadence: Boolean = true) {
        assertEquals(expected.samples.size, actual.samples.size)
        expected.samples.zip(actual.samples).forEach { (e, a) ->
            assertEquals(e.timestampMillis, a.timestampMillis)
            assertEquals(e.latitudeDegrees!!, a.latitudeDegrees!!, posTolerance); assertEquals(e.longitudeDegrees!!, a.longitudeDegrees!!, posTolerance)
            assertEquals(e.altitudeMeters!!, a.altitudeMeters!!, altTolerance)
            assertEquals(e.heartRateBpm, a.heartRateBpm); assertEquals(e.powerWatts, a.powerWatts)
            if (cadence) assertEquals(e.cadenceRpm, a.cadenceRpm)
            if (distance) assertEquals(e.distanceMeters!!, a.distanceMeters!!, 0.01)
        }
    }

    @Test fun `gpx round trip keeps position time altitude heart rate cadence power name and sport`() {
        val a = activity()
        val decoded = GpxExchange.import(ByteArrayInputStream(GpxExchange.export(a).toByteArray()))
        assertSamples(a, decoded.activity, distance = false)
        assertEquals("Evening <ride> & more", decoded.activity.name); assertEquals(ActivityType.RIDE, decoded.activity.type)
        assertTrue(decoded.warnings.isEmpty())
        assertNull(decoded.activity.samples[3].heartRateBpm) // missing reading stays null, not zero
    }

    @Test fun `gpx import reports points without time or with bad coordinates`() {
        val xml = """<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="1" lon="1"><time>2024-01-01T00:00:00Z</time></trkpt><trkpt lat="1.1" lon="1"/><trkpt lat="95" lon="1"><time>2024-01-01T00:00:05Z</time></trkpt>
            </trkseg></trk></gpx>"""
        val d = GpxExchange.import(ByteArrayInputStream(xml.toByteArray()))
        assertEquals(1, d.activity.samples.size); assertEquals(2, d.warnings.size)
    }

    @Test fun `tcx round trip keeps laps heart rate cadence power and distance for a ride`() {
        val a = activity()
        val decoded = TcxExchange.import(ByteArrayInputStream(TcxExchange.export(a).toByteArray()))
        assertSamples(a, decoded.activity)
        assertEquals(a.laps.map { Triple(it.startedAtMillis, it.elapsedMillis, it.distanceMeters) }, decoded.activity.laps.map { Triple(it.startedAtMillis, it.elapsedMillis, it.distanceMeters) })
        assertEquals(12, decoded.activity.laps[0].calories); assertNull(decoded.activity.laps[1].calories)
        assertEquals(ActivityType.RIDE, decoded.activity.type); assertEquals("Evening <ride> & more", decoded.activity.name)
    }

    @Test fun `tcx running cadence uses run cadence extension and round trips`() {
        val a = activity(ActivityType.RUN)
        val xml = TcxExchange.export(a)
        assertTrue(xml.contains("RunCadence")); assertTrue(xml.contains("Sport=\"Running\"")); assertTrue(xml.contains("Watts"))
        assertSamples(a, TcxExchange.import(ByteArrayInputStream(xml.toByteArray())).activity)
    }

    @Test fun `tcx lap summary contains average and maximum heart rate`() {
        val xml = TcxExchange.export(activity())
        assertTrue(xml.contains("<AverageHeartRateBpm>")); assertTrue(xml.contains("<MaximumHeartRateBpm>"))
    }

    @Test fun `fit crc matches the published check value`() {
        assertEquals(0xBB3D, FitExchange.crc16("123456789".toByteArray()))
    }

    @Test fun `fit round trip keeps samples laps and sport within format resolution`() {
        val a = activity()
        val bytes = FitExchange.export(a)
        assertEquals('.'.code, bytes[8].toInt()); assertEquals("FIT", String(bytes, 9, 3))
        val d = FitExchange.import(ByteArrayInputStream(bytes)).activity
        assertSamples(a, d, altTolerance = 0.2, posTolerance = 1e-7)
        assertEquals(ActivityType.RIDE, d.type); assertEquals(start, d.startedAtMillis)
        assertEquals(2, d.laps.size); assertEquals(a.laps[0].copy(), d.laps[0]); assertEquals(165.0, d.laps[0].distanceMeters!!, 0.01); assertEquals(12, d.laps[0].calories)
        assertEquals(29_000, d.laps[1].elapsedMillis)
    }

    @Test fun `fit export of samples without position or sensors reads back as missing`() {
        val a = ExchangeActivity(ActivityType.OTHER, start, listOf(ExchangeSample(start), ExchangeSample(start + 1000, 1.0, 2.0)))
        val d = FitExchange.import(ByteArrayInputStream(FitExchange.export(a))).activity
        assertNull(d.samples[0].latitudeDegrees); assertNull(d.samples[0].heartRateBpm); assertNull(d.samples[0].altitudeMeters); assertNull(d.samples[0].powerWatts)
        assertEquals(1.0, d.samples[1].latitudeDegrees!!, 1e-7)
    }

    @Test fun `fit rejects bad signature crc and truncation`() {
        val bytes = FitExchange.export(activity())
        val flipped = bytes.copyOf().also { it[40] = (it[40].toInt() xor 0x01).toByte() }
        assertThrows(FitFormatException::class.java) { FitExchange.import(ByteArrayInputStream(flipped)) }
        assertThrows(FitFormatException::class.java) { FitExchange.import(ByteArrayInputStream(bytes.copyOf(bytes.size - 5))) }
        val noSig = bytes.copyOf().also { it[8] = 'X'.code.toByte() }
        assertThrows(FitFormatException::class.java) { FitExchange.import(ByteArrayInputStream(noSig)) }
        assertThrows(FitFormatException::class.java) { FitExchange.import(ByteArrayInputStream(ByteArray(0))) }
    }

    @Test fun `fit reader handles big endian definitions compressed timestamps and skips unknown messages`() {
        val body = java.io.ByteArrayOutputStream()
        fun w(vararg v: Int) = v.forEach { body.write(it) }
        // definition local 0, big endian, global message 20 (record): timestamp u32, heart_rate u8, unknown field 99 u16
        w(0x40, 0, 1, 0, 20, 3, 253, 4, 0x86, 3, 1, 0x02, 99, 2, 0x84)
        val ts = 1_000_000_000L // FIT seconds
        w(0x00, (ts ushr 24).toInt() and 0xff, (ts ushr 16).toInt() and 0xff, (ts ushr 8).toInt() and 0xff, ts.toInt() and 0xff, 140, 0, 7)
        // definition local 1, little endian, unknown global message 9999 with one u32 field
        w(0x41, 0, 0, 0x0F, 0x27, 1, 5, 4, 0x86); w(0x01, 1, 2, 3, 4)
        // compressed timestamp header for local 0: 0b1_00_xxxxx, offset = (ts & 0x1f) + 3
        val offset = ((ts and 0x1f) + 3).toInt()
        w(0x42, 0, 1, 0, 20, 2, 3, 1, 0x02, 99, 2, 0x84) // local 2: record without a timestamp field
        w(0x80 or (2 shl 5) or offset, 150, 0, 7)
        val data = body.toByteArray()
        val header = ByteArray(14).also { h ->
            h[0] = 14; h[1] = 0x20; h[4] = (data.size and 0xff).toByte(); h[5] = (data.size ushr 8).toByte(); ".FIT".forEachIndexed { i, c -> h[8 + i] = c.code.toByte() }
            val c = FitExchange.crc16(h, 0, 12); h[12] = (c and 0xff).toByte(); h[13] = (c ushr 8).toByte()
        }
        val crc = FitExchange.crc16(data, seed = FitExchange.crc16(header))
        val file = header + data + byteArrayOf((crc and 0xff).toByte(), (crc ushr 8).toByte())
        val d = FitExchange.import(ByteArrayInputStream(file)).activity
        assertEquals(2, d.samples.size); assertEquals(140, d.samples[0].heartRateBpm); assertEquals(150, d.samples[1].heartRateBpm)
        assertEquals(3_000, d.samples[1].timestampMillis - d.samples[0].timestampMillis)
    }

    @Test fun `streaming import enforces byte limit and cancellation`() {
        val xml = GpxExchange.export(activity())
        assertThrows(ImportTooLargeException::class.java) { GpxExchange.import(ByteArrayInputStream(xml.toByteArray()), limitBytes = 500) }
        assertThrows(ImportTooLargeException::class.java) { FitExchange.import(ByteArrayInputStream(FitExchange.export(activity())), limitBytes = 100) }
        assertThrows(ImportCancelledException::class.java) { TcxExchange.import(ByteArrayInputStream(TcxExchange.export(activity()).toByteArray()), isCancelled = { true }) }
    }

    @Test fun `xml entity declarations are not expanded`() {
        val xml = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY x SYSTEM "file:///etc/passwd">]><gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><name>&x;</name><trkseg/></trk></gpx>"""
        val result = runCatching { GpxExchange.import(ByteArrayInputStream(xml.toByteArray())) }
        assertTrue(result.isFailure || result.getOrThrow().activity.name.isNullOrEmpty())
    }

    @Test fun `import service streams all three formats to the same activity`() {
        val a = activity(ActivityType.RUN)
        val service = ActivityImportService()
        val gpx = service.importStream(ActivityImportService.Format.GPX, ByteArrayInputStream(GpxExchange.export(a).toByteArray())) as ActivityImportService.ImportResult.Success
        val tcx = service.importStream(ActivityImportService.Format.TCX, ByteArrayInputStream(TcxExchange.export(a).toByteArray())) as ActivityImportService.ImportResult.Success
        val fit = service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(FitExchange.export(a))) as ActivityImportService.ImportResult.Success
        listOf(gpx, tcx, fit).forEach { r ->
            assertEquals(60, r.activity.points.size); assertEquals(ActivityType.RUN, r.activity.summary.type)
            assertTrue(r.sensorSamples.any { it.sensorType == SensorTypes.HEART_RATE } && r.sensorSamples.any { it.sensorType == SensorTypes.POWER })
        }
        assertEquals(2, tcx.laps.size); assertEquals(2, fit.laps.size)
        val again = service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(FitExchange.export(a))) as ActivityImportService.ImportResult.Success
        assertEquals(fit.activity.summary.id, again.activity.summary.id)
        assertTrue(service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(byteArrayOf(1, 2, 3))) is ActivityImportService.ImportResult.Failure)
        assertTrue(service.importStream(ActivityImportService.Format.GPX, ByteArrayInputStream("<gpx".toByteArray())) is ActivityImportService.ImportResult.Failure)
    }

    @Test fun `mapper attaches only recent sensor readings and builds laps from splits`() {
        val points = (0 until 5).map { com.recoveredfitness.core.domain.GeoPoint(start + it * 5000L, 10.0, 10.0 + it * 0.0001) }
        val m = com.recoveredfitness.core.domain.ActivityMetrics(20_000, 20_000, 40.0, 0.0, 0.0, 2.0, 2.0, 2.0)
        val rec = com.recoveredfitness.core.domain.RecordedActivity(com.recoveredfitness.core.domain.ActivitySummary("x", ActivityType.RUN, start, start + 20_000, m, emptyList(), "n"), points)
        val ex = ExchangeMapper.fromRecorded(rec, listOf(ExportedSensorSample(start + 1000, SensorTypes.HEART_RATE, 130.0, "bpm")))
        assertNull(ex.samples[0].heartRateBpm); assertEquals(130, ex.samples[1].heartRateBpm); assertEquals(130, ex.samples[2].heartRateBpm); assertNull(ex.samples[3].heartRateBpm)
        assertEquals(1, ex.laps.size); assertEquals(40.0, ex.laps[0].distanceMeters!!, 0.0)
    }

    @Test fun `marked laps put post-pause samples in the correct lap and retain the unmarked tail`() {
        val m = com.recoveredfitness.core.domain.ActivityMetrics(60_000, 40_000, 300.0, 0.0, 0.0, 0.0, 0.0, 0.0, 40_000)
        val points = listOf(0L, 5_000, 32_000, 37_000, 45_000, 59_000).map {
            com.recoveredfitness.core.domain.GeoPoint(start + it, 10.0, 10.0)
        }
        val timing = com.recoveredfitness.core.domain.ActivityTiming(pauses = listOf(
            com.recoveredfitness.core.domain.PauseInterval(1, com.recoveredfitness.core.domain.PauseType.MANUAL, start + 10_000, 0, start + 30_000, 20_000)
        ))
        val recorded = com.recoveredfitness.core.domain.RecordedActivity(
            com.recoveredfitness.core.domain.ActivitySummary("paused", ActivityType.RUN, start, start + 60_000, m, emptyList()),
            points, timing, laps = listOf(com.recoveredfitness.core.domain.ActivityLap(1, 15_000, 110.0))
        )
        val activity = ExchangeMapper.fromRecorded(recorded)
        assertEquals(listOf(35_000L, 25_000L), activity.laps.map { it.elapsedMillis })
        assertEquals(listOf(15_000L, 25_000L), activity.laps.map { it.timerMillis })
        assertEquals(listOf(0L, 5_000L, 32_000L), activity.lapSamples(activity.laps.first()).map { it.timestampMillis - start })
        val fit = FitExchange.import(ByteArrayInputStream(FitExchange.export(activity))).activity
        assertEquals(activity.laps.map { it.timerMillis }, fit.laps.map { it.timerMillis })
        val tcx = TcxExchange.import(ByteArrayInputStream(TcxExchange.export(activity).toByteArray())).activity
        assertEquals(points.size, tcx.samples.size)
        assertEquals(start + 35_000, tcx.laps[1].startedAtMillis)
    }

    @Test fun `fit file starts with a valid header`() {
        val bytes = FitExchange.export(activity())
        assertEquals(14, bytes[0].toInt())
        assertArrayEquals(".FIT".toByteArray(), bytes.copyOfRange(8, 12))
    }
}
