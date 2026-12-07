package com.recoveredfitness.core.export

import java.io.ByteArrayInputStream
import javax.xml.parsers.SAXParserFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

class ImportHardeningTest {
    private val laughs = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;"><!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;">]><gpx><trk><name>&c;</name></trk></gpx>"""

    /** A parser with no hardening at all, like Android's when it ignores the feature flags. */
    private fun plainParse(stream: java.io.InputStream) = SAXParserFactory.newInstance().newSAXParser().parse(stream, DefaultHandler())

    @Test fun `an unhardened parser expands the entities, so the guard is what stops them`() {
        plainParse(ByteArrayInputStream(laughs.toByteArray())) // control: does not throw
        assertThrows(SAXException::class.java) { plainParse(DoctypeGuardInputStream(ByteArrayInputStream(laughs.toByteArray()))) }
    }

    @Test fun `entity and doctype markers are found across read boundaries`() {
        val slow = object : java.io.FilterInputStream(ByteArrayInputStream(laughs.toByteArray())) { override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, 1) }
        assertThrows(SAXException::class.java) { plainParse(DoctypeGuardInputStream(slow)) }
        assertThrows(SAXException::class.java) { plainParse(DoctypeGuardInputStream(ByteArrayInputStream("<a><!ENTITY x 'y'></a>".toByteArray()))) }
    }

    @Test fun `utf-16 documents are refused because their markers cannot be seen`() {
        val utf16 = ("<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + laughs.substringAfter("?>")).toByteArray(Charsets.UTF_16)
        assertThrows(SAXException::class.java) { plainParse(DoctypeGuardInputStream(ByteArrayInputStream(utf16))) }
        assertThrows(SAXException::class.java) { plainParse(DoctypeGuardInputStream(ByteArrayInputStream("<a/>".toByteArray(Charsets.UTF_16LE)))) }
    }

    @Test fun `ordinary gpx and tcx text passes the guard unchanged`() {
        val gpx = """<?xml version="1.0" encoding="UTF-8"?><gpx><trk><name>Run &amp; rest ünïcode</name><trkseg/></trk></gpx>"""
        val out = DoctypeGuardInputStream(ByteArrayInputStream(gpx.toByteArray())).readBytes()
        assertEquals(gpx, String(out))
        assertTrue(GpxCodec().importDetailed(gpx).points.isEmpty())
    }

    @Test fun `the importers refuse entity declarations even when the parser does not`() {
        val r = ActivityImportService().importGpx(laughs)
        assertTrue(r is ActivityImportService.ImportResult.Failure)
    }

    @Test fun `a backup that declares an excessive iteration count is refused before any key derivation`() {
        val container = BackupCrypto.backup(FullExportData(1_700_000_000_000, emptyList()), "long enough pass".toCharArray(), 2_000)
        val buf = container.copyOf(); java.nio.ByteBuffer.wrap(buf).putInt(6, BackupCrypto.MAX_ITERATIONS + 1)
        val started = System.nanoTime()
        val e = assertThrows(BackupException::class.java) { BackupCrypto.restore(buf, "long enough pass".toCharArray()) }
        assertTrue(e.message!!, e.message!!.contains("unreasonable"))
        assertTrue("refused quickly", (System.nanoTime() - started) < 1_000_000_000L)
        assertTrue(BackupCrypto.MAX_ITERATIONS <= 4 * BackupCrypto.DEFAULT_ITERATIONS)
    }
}
