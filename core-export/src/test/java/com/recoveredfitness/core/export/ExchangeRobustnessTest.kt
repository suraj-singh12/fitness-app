package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityType
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ExchangeRobustnessTest {
    private val start = 1_700_000_000_000L

    private fun activity(type: ActivityType, n: Int = 90) = ExchangeActivity(type, start, (0 until n).map { i ->
        ExchangeSample(start + i * 1000L, 47.0 + i * 0.00005, 8.0 + i * 0.00007, 400.0 + i * 0.2, 120 + i % 40, 70 + i % 20, 150 + i % 50, i * 5.0)
    }, listOf(ExchangeLap(start, 45_000, 220.0, 9), ExchangeLap(start + 45_000, (n - 46) * 1000L, 225.0)), "Variants")

    // ---- sport and sub sport

    @Test fun `fit keeps every sport and sub sport`() {
        for (t in ActivityType.entries) {
            val back = FitExchange.import(ByteArrayInputStream(FitExchange.export(activity(t)))).activity.type
            assertEquals("FIT $t", t, back)
        }
    }

    @Test fun `gpx keeps every sport and sub sport`() {
        for (t in ActivityType.entries) {
            val back = GpxExchange.import(ByteArrayInputStream(GpxExchange.export(activity(t)).toByteArray())).activity.type
            assertEquals("GPX $t", t, back)
        }
    }

    @Test fun `tcx keeps only running biking and other, and says which variants it cannot keep`() {
        for (t in ActivityType.entries) {
            val back = TcxExchange.import(ByteArrayInputStream(TcxExchange.export(activity(t)).toByteArray())).activity.type
            val expected = when (t.family) { ActivityType.RUN -> ActivityType.RUN; ActivityType.RIDE -> ActivityType.RIDE; else -> ActivityType.OTHER }
            assertEquals("TCX $t", expected, back)
            assertEquals(back != t, SportMapping.losesDetail(t, "TCX"))
        }
    }

    @Test fun `fit writes the documented sub sport numbers`() {
        // sport 1 running with sub sport 3 trail; sport 2 cycling with 46 gravel_cycling (values from the public FIT profile, cross-checked against fitparse)
        assertEquals(1 to 3, SportMapping.toFit(ActivityType.TRAIL_RUN)); assertEquals(2 to 46, SportMapping.toFit(ActivityType.GRAVEL_RIDE))
        assertEquals(2 to 8, SportMapping.toFit(ActivityType.MOUNTAIN_BIKE)); assertEquals(2 to 28, SportMapping.toFit(ActivityType.E_BIKE))
        assertEquals(1 to 1, SportMapping.toFit(ActivityType.INDOOR_RUN)); assertEquals(2 to 6, SportMapping.toFit(ActivityType.INDOOR_RIDE))
    }

    @Test fun `gpx type text from other software is understood`() {
        assertEquals(ActivityType.TRAIL_RUN, SportMapping.fromText("Trail Running")); assertEquals(ActivityType.MOUNTAIN_BIKE, SportMapping.fromText("mountain-biking"))
        assertEquals(ActivityType.OTHER, SportMapping.fromText("kitesurfing")); assertEquals(ActivityType.OTHER, SportMapping.fromText(null))
    }

    @Test fun `times without a zone or before 1970 and a bare power element are handled like other software writes them`() {
        val xml = """<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><type>Trail Running</type><trkseg>
            <trkpt lat="1" lon="1"><time>2013-01-01T12:00:00</time><extensions><power>250</power></extensions></trkpt>
            <trkpt lat="1.001" lon="1"><time>2013-01-01T14:00:05+02:00</time></trkpt>
            <trkpt lat="1.002" lon="1"><time>1901-12-13T20:45:52Z</time></trkpt></trkseg></trk></gpx>"""
        val d = GpxExchange.import(ByteArrayInputStream(xml.toByteArray()))
        assertEquals(2, d.activity.samples.size); assertEquals(1, d.warnings.size); assertEquals(250, d.activity.samples[0].powerWatts)
        assertEquals(d.activity.samples[0].timestampMillis + 5000, d.activity.samples[1].timestampMillis); assertEquals(ActivityType.TRAIL_RUN, d.activity.type)
    }

    // ---- redaction

    @Test fun `hiding the ends removes positions at both ends and keeps the other readings`() {
        val a = activity(ActivityType.RUN, 300) // about 8 m per step
        val r = ExchangeRedaction.hideStartAndEnd(a, 200.0)
        assertNull(r.samples.first().latitudeDegrees); assertNull(r.samples.last().longitudeDegrees); assertNull(r.samples.first().altitudeMeters)
        assertNotNull(r.samples[150].latitudeDegrees)
        assertEquals(a.samples.map { it.heartRateBpm }, r.samples.map { it.heartRateBpm })
        assertEquals(a.samples.map { it.timestampMillis }, r.samples.map { it.timestampMillis })
        val hiddenAtStart = r.samples.takeWhile { !it.hasPosition }.size
        assertTrue("start hidden $hiddenAtStart", hiddenAtStart in 20..30)
        val gpx = GpxExchange.export(r)
        assertTrue(!gpx.contains("lat=\"${a.samples.first().latitudeDegrees}\"") && !gpx.contains("lat=\"${a.samples.last().latitudeDegrees}\""))
    }

    @Test fun `a route shorter than twice the radius loses every position`() {
        val r = ExchangeRedaction.hideStartAndEnd(activity(ActivityType.RUN, 30), 200.0)
        assertTrue(r.samples.none { it.hasPosition })
    }

    @Test fun `a privacy zone removes positions inside it and leaves the input and other readings alone`() {
        val a = activity(ActivityType.RUN, 300)
        val centre = a.samples[0]
        val zone = PrivacyZone("home", centre.latitudeDegrees!!, centre.longitudeDegrees!!, 100.0)
        val r = ExchangeRedaction.applyZones(a, listOf(zone))
        assertTrue(a.samples.all { it.hasPosition })
        assertNull(r.samples[0].latitudeDegrees); assertNotNull(r.samples[200].latitudeDegrees)
        val hidden = r.samples.takeWhile { !it.hasPosition }.size
        assertTrue("hidden $hidden", hidden in 8..16)
        assertEquals(a.samples.map { it.heartRateBpm }, r.samples.map { it.heartRateBpm })
        assertTrue(r.samples.drop(hidden).all { it.hasPosition })
    }

    @Test fun `a zone in the middle of a route hides only that stretch and no zones changes nothing`() {
        val a = activity(ActivityType.RUN, 300)
        val mid = a.samples[150]
        val r = ExchangeRedaction.applyZones(a, listOf(PrivacyZone("work", mid.latitudeDegrees!!, mid.longitudeDegrees!!, 60.0)))
        assertNull(r.samples[150].latitudeDegrees); assertNotNull(r.samples[0].latitudeDegrees); assertNotNull(r.samples[299].latitudeDegrees)
        assertEquals(a, ExchangeRedaction.applyZones(a, emptyList()))
    }

    @Test fun `apply combines zones with the optional end trim and exported files carry no hidden coordinate`() {
        val a = activity(ActivityType.RUN, 300)
        val mid = a.samples[150]
        val zone = PrivacyZone("work", mid.latitudeDegrees!!, mid.longitudeDegrees!!, 60.0)
        val noTrim = ExchangeRedaction.apply(a, listOf(zone), hideEnds = false)
        assertNotNull(noTrim.samples[0].latitudeDegrees); assertNull(noTrim.samples[150].latitudeDegrees)
        val both = ExchangeRedaction.apply(a, listOf(zone), hideEnds = true, trimMeters = 100.0)
        assertNull(both.samples[0].latitudeDegrees); assertNull(both.samples[150].latitudeDegrees)
        val gpx = GpxExchange.export(both)
        assertTrue(!gpx.contains("lat=\"${mid.latitudeDegrees}\""))
    }

    @Test fun `zones reject invalid centres and radii`() {
        for (bad in listOf({ PrivacyZone("x", 91.0, 0.0, 100.0) }, { PrivacyZone("x", 0.0, 181.0, 100.0) }, { PrivacyZone("x", 0.0, 0.0, 10.0) },
                           { PrivacyZone("x", 0.0, 0.0, 6000.0) }, { PrivacyZone("x", 0.0, 0.0, Double.NaN) })) {
            assertTrue(runCatching { bad() }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    // ---- malformed, truncated, corrupt FIT

    @Test fun `every truncation of a fit file fails cleanly`() {
        val bytes = FitExchange.export(activity(ActivityType.RUN, 8))
        for (len in 0 until bytes.size) {
            val e = runCatching { FitExchange.import(ByteArrayInputStream(bytes.copyOf(len))) }.exceptionOrNull()
            assertTrue("length $len gave $e", e is FitFormatException)
        }
    }

    @Test fun `random single byte corruption never throws anything but a format error`() {
        val bytes = FitExchange.export(activity(ActivityType.RIDE, 20)); val rnd = Random(42)
        var rejected = 0
        repeat(2000) {
            val copy = bytes.copyOf(); copy[rnd.nextInt(copy.size)] = rnd.nextInt(256).toByte()
            val result = runCatching { FitExchange.import(ByteArrayInputStream(copy)) }
            if (result.isFailure) { rejected++; assertTrue("${result.exceptionOrNull()}", result.exceptionOrNull() is FitFormatException) }
        }
        assertTrue("CRC should reject nearly all corruption, rejected $rejected", rejected > 1900)
    }

    @Test fun `a fit file with a valid crc but a hostile definition fails cleanly or is skipped`() {
        // A definition that declares a 255 byte field and a data message that ends early: must be a format error, not a crash.
        val body = byteArrayOf(0x40, 0, 0, 20, 0, 1, 3, (255).toByte(), 0x07, 0x00)
        val header = ByteArray(14).also { it[0] = 14; it[1] = 0x20; it[2] = 0x34; it[3] = 0x08; it[4] = body.size.toByte(); ".FIT".toByteArray().copyInto(it, 8) }
        val hc = FitExchange.crc16(header, 0, 12); header[12] = hc.toByte(); header[13] = (hc ushr 8).toByte()
        val full = header + body; val fc = FitExchange.crc16(full)
        val file = full + byteArrayOf(fc.toByte(), (fc ushr 8).toByte())
        assertThrows(FitFormatException::class.java) { FitExchange.import(ByteArrayInputStream(file)) }
    }

    @Test fun `malformed xml is a parse error not a hang`() {
        for (text in listOf("", "<gpx><trk>", "not xml at all", "<gpx><trkpt lat='1' lon='1'></gpx>")) {
            assertTrue("'$text'", runCatching { GpxExchange.import(ByteArrayInputStream(text.toByteArray())) }.isFailure)
            assertTrue("'$text'", runCatching { TcxExchange.import(ByteArrayInputStream(text.toByteArray())) }.isFailure)
        }
    }

    @Test fun `billion laughs is refused for gpx and tcx`() {
        val laughs = "<?xml version=\"1.0\"?><!DOCTYPE lolz [<!ENTITY lol \"lol\"><!ENTITY lol2 \"&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;\"><!ENTITY lol3 \"&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;\">]><gpx><trk><name>&lol3;</name></trk></gpx>"
        assertTrue(runCatching { GpxExchange.import(ByteArrayInputStream(laughs.toByteArray())) }.isFailure)
        assertTrue(runCatching { TcxExchange.import(ByteArrayInputStream(laughs.toByteArray())) }.isFailure)
    }

    // ---- large files, cancellation, duplicates

    @Test fun `a large fit file is read record by record within the limit and refused above it`() {
        val big = FitExchange.export(activity(ActivityType.RUN, 60_000))
        assertTrue("size ${big.size}", big.size > 1_100_000)
        assertEquals(60_000, FitExchange.import(ByteArrayInputStream(big)).activity.samples.size)
        assertThrows(ImportTooLargeException::class.java) { FitExchange.import(ByteArrayInputStream(big), limitBytes = 1_000_000) }
    }

    @Test fun `a gpx file of many points is read and an endless stream is cut off by the limit`() {
        val big = GpxExchange.export(activity(ActivityType.RUN, 30_000)).toByteArray()
        assertEquals(30_000, GpxExchange.import(ByteArrayInputStream(big)).activity.samples.size)
        val endless = object : InputStream() { override fun read(): Int = 'a'.code }
        assertThrows(ImportTooLargeException::class.java) { GpxExchange.import(object : InputStream() {
            val head = "<gpx><trk><name>".toByteArray(); var i = 0
            override fun read(): Int = if (i < head.size) head[i++].toInt() else endless.read()
        }, limitBytes = 100_000) }
    }

    @Test fun `cancellation stops each importer part way through`() {
        val fit = FitExchange.export(activity(ActivityType.RUN, 5000)); val gpx = GpxExchange.export(activity(ActivityType.RUN, 5000)).toByteArray(); val tcx = TcxExchange.export(activity(ActivityType.RUN, 5000)).toByteArray()
        fun after(n: Int): () -> Boolean { var calls = 0; return { ++calls > n } }
        assertThrows(ImportCancelledException::class.java) { FitExchange.import(ByteArrayInputStream(fit), isCancelled = after(100)) }
        assertThrows(ImportCancelledException::class.java) { GpxExchange.import(ByteArrayInputStream(gpx), isCancelled = after(3)) }
        assertThrows(ImportCancelledException::class.java) { TcxExchange.import(ByteArrayInputStream(tcx), isCancelled = after(3)) }
    }

    @Test fun `the same file imported twice has the same id and laps are carried to the stored activity`() {
        val bytes = FitExchange.export(activity(ActivityType.GRAVEL_RIDE))
        val service = ActivityImportService()
        val a = service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(bytes)) as ActivityImportService.ImportResult.Success
        val b = service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(bytes)) as ActivityImportService.ImportResult.Success
        assertEquals(a.activity.summary.id, b.activity.summary.id)
        assertEquals(ActivityType.GRAVEL_RIDE, a.activity.summary.type)
        assertEquals(listOf(1, 2), a.activity.laps.map { it.index }); assertEquals(45_000L, a.activity.laps[0].activeMillis)
        val other = service.importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(FitExchange.export(activity(ActivityType.GRAVEL_RIDE, 91)))) as ActivityImportService.ImportResult.Success
        assertTrue(other.activity.summary.id != a.activity.summary.id)
    }

    @Test fun `a file whose last lap is the whole activity stores no laps`() {
        val single = activity(ActivityType.RUN).copy(laps = emptyList())
        val r = ActivityImportService().importStream(ActivityImportService.Format.FIT, ByteArrayInputStream(FitExchange.export(single))) as ActivityImportService.ImportResult.Success
        assertTrue(r.activity.laps.isEmpty())
    }

    // ---- outputs for the independent validators (tools/interop_validate.py) and optional third-party fixtures

    @Test fun `write generated files for independent validation`() {
        val dir = File(System.getProperty("user.dir"), "build/interop-out").apply { mkdirs() }
        for (t in listOf(ActivityType.RUN, ActivityType.TRAIL_RUN, ActivityType.GRAVEL_RIDE, ActivityType.HIKE, ActivityType.WORKOUT)) {
            val a = activity(t)
            File(dir, "${t.name.lowercase()}.fit").writeBytes(FitExchange.export(a))
            File(dir, "${t.name.lowercase()}.gpx").writeText(GpxExchange.export(a))
            File(dir, "${t.name.lowercase()}.tcx").writeText(TcxExchange.export(a))
        }
        assertTrue(dir.listFiles()!!.size >= 15)
    }

    /** Runs the importers over third-party files when INTEROP_FIXTURES_DIR points at them (see docs/interoperability/independent-validation.md). Skipped otherwise. */
    @Test fun `third party fit gpx and tcx files decode when provided`() {
        val dir = System.getenv("INTEROP_FIXTURES_DIR")?.let(::File)
        assumeTrue("INTEROP_FIXTURES_DIR not set", dir != null && dir.isDirectory)
        val report = StringBuilder(); var decoded = 0
        for (f in dir!!.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
            val ext = f.extension.lowercase()
            val result = runCatching {
                f.inputStream().use { when (ext) { "fit" -> FitExchange.import(it); "gpx" -> GpxExchange.import(it); "tcx" -> TcxExchange.import(it); else -> return@runCatching null } }
            }
            val r = result.getOrNull()
            if (ext !in setOf("fit", "gpx", "tcx")) continue
            if (r != null) {
                val sm = r.activity.samples
                report.append("${f.name}\tOK\t${sm.size}\t${sm.count { it.hasPosition }}\t${r.activity.laps.size}\t${r.activity.type}\t${sm.count { it.heartRateBpm != null }}\t${sm.sumOf { it.heartRateBpm ?: 0 }}" +
                    "\t${sm.count { it.cadenceRpm != null }}\t${sm.count { it.powerWatts != null }}\t${sm.sumOf { it.powerWatts ?: 0 }}\n")
            } else report.append("${f.name}\tFAIL\t${result.exceptionOrNull()?.javaClass?.simpleName}: ${result.exceptionOrNull()?.message}\n")
            if (r != null) decoded++
        }
        File(System.getProperty("user.dir"), "build/interop-fixtures-report.txt").writeText(report.toString())
        assertTrue("no third-party file decoded:\n$report", decoded > 0)
    }
}
