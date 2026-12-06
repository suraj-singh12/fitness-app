package com.recoveredfitness.core.export

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityExchangeTest {
    private fun activity(): RecordedActivity {
        val points = listOf(
            GeoPoint(1_000, 51.5, 0.0, 100.0),
            GeoPoint(11_000, 51.5001, 0.0, 101.0)
        )
        val metrics = ActivityMetrics(10_000, 10_000, 11.1, 1.0, 0.0, 1.11, 1.11, 1.11)
        return RecordedActivity(ActivitySummary("test", ActivityType.RUN, 1_000, 11_000, metrics, emptyList()), points)
    }

    @Test
    fun `gpx export and import round trip coordinates altitude and timestamps`() {
        val codec = GpxCodec()
        val xml = codec.export(activity())
        val imported = codec.import(xml)
        assertEquals(2, imported.size)
        assertEquals(51.5, imported[0].latitudeDegrees, 0.000001)
        assertEquals(100.0, imported[0].altitudeMeters!!, 0.000001)
        assertEquals(1_000, imported[0].timestampMillis)
    }

    @Test
    fun `tcx export contains sport distance elapsed and trackpoints`() {
        val xml = TcxCodec().export(activity())
        assertTrue(xml.contains("Sport=\"Running\""))
        assertTrue(xml.contains("<DistanceMeters>11.1</DistanceMeters>"))
        assertTrue(xml.contains("<Trackpoint>"))
    }
    @Test
    fun `tcx export and import round trip coordinates altitude and timestamps`() {
        val codec = TcxCodec()
        val imported = codec.import(codec.export(activity()))
        assertEquals(2, imported.size)
        assertEquals(51.5, imported[0].latitudeDegrees, 0.000001)
        assertEquals(100.0, imported[0].altitudeMeters!!, 0.000001)
        assertEquals(1_000, imported[0].timestampMillis)
    }

    @Test
    fun `import ids are deterministic so duplicate files do not create duplicate activities`() {
        val xml = GpxCodec().export(activity())
        val first = ActivityImportService().importGpx(xml, ActivityType.RUN) as ActivityImportService.ImportResult.Success
        val second = ActivityImportService().importGpx(xml, ActivityType.RUN) as ActivityImportService.ImportResult.Success
        assertEquals(first.activity.summary.id, second.activity.summary.id)
    }

    @Test
    fun `gpx import accepts gpx 1_0 namespace`() {
        val xml = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/0"><trk><trkseg><trkpt lat="51.5" lon="0.0"><time>1970-01-01T00:00:01Z</time></trkpt><trkpt lat="51.5001" lon="0.0"><time>1970-01-01T00:00:11Z</time></trkpt></trkseg></trk></gpx>"""
        assertEquals(2, GpxCodec().import(xml).size)
    }

    @Test
    fun `gpx importer reports omitted missing-time points rather than silently dropping them`() {
        val xml = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg><trkpt lat="51.5" lon="0.0"/><trkpt lat="51.5001" lon="0.0"><time>1970-01-01T00:00:01Z</time></trkpt><trkpt lat="51.5002" lon="0.0"><time>1970-01-01T00:00:11Z</time></trkpt></trkseg></trk></gpx>"""
        val result = ActivityImportService().importGpx(xml, ActivityType.RUN)
        assertTrue(result is ActivityImportService.ImportResult.Success)
        assertTrue((result as ActivityImportService.ImportResult.Success).warnings.first().contains("timestamps"))
    }

    @Test
    fun `xml entity declarations are rejected`() {
        val xml = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><gpx xmlns="http://www.topografix.com/GPX/1/1"/>"""
        val result = ActivityImportService().importGpx(xml)
        assertTrue(result is ActivityImportService.ImportResult.Failure)
    }

    @Test
    fun `gpx import service creates calculated activity`() {
        val imported = ActivityImportService().importGpx(GpxCodec().export(activity()), ActivityType.RUN)
        assertTrue(imported is ActivityImportService.ImportResult.Success)
        val success = imported as ActivityImportService.ImportResult.Success
        assertEquals(2, success.activity.points.size)
        assertEquals(ActivityType.RUN, success.activity.summary.type)
        assertTrue(success.activity.summary.metrics.distanceMeters > 5.0)
    }

    @Test
    fun `gpx import service rejects empty tracks`() {
        val result = ActivityImportService().importGpx("""<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg /></trk></gpx>""")
        assertTrue(result is ActivityImportService.ImportResult.Failure)
    }

}
