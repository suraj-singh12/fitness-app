package com.recoveredfitness.app.imports

import java.io.ByteArrayInputStream
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** D-023: size limit and cancellation of file import reading. */
class BoundedTextReaderTest {
    @Test
    fun `reads content within the limit`() {
        assertEquals("<gpx/>", BoundedTextReader.read(ByteArrayInputStream("<gpx/>".toByteArray()), limitBytes = 100))
    }

    @Test
    fun `rejects content over the limit without reading all of it`() {
        val source = object : java.io.InputStream() {
            var served = 0L
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int { served += len; return len }
        }
        try { BoundedTextReader.read(source, limitBytes = 200_000); fail() } catch (e: ImportTooLargeException) { assertEquals(200_000L, e.limitBytes) }
        assert(source.served < 1_000_000)
    }

    @Test
    fun `cancellation is honored between chunks`() {
        var polls = 0
        try {
            BoundedTextReader.read(ByteArrayInputStream(ByteArray(1_000_000)), limitBytes = 10_000_000, isCancelled = { ++polls > 3 })
            fail()
        } catch (_: CancellationException) {}
    }
}
