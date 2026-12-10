package com.recoveredfitness.app.ui

import com.recoveredfitness.core.export.GpxCodec
import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportViewModelTest {
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun gpx(): ByteArray = GpxCodec().export(UiTestSupport.run("source", name = "Source run")).toByteArray()

    @Test fun `a valid GPX file becomes an activity and a repeat of the same file is recognised`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        val bytes = gpx() // the id of an imported activity is the hash of the file, so the same bytes must be sent twice
        vm.importFrom { ByteArrayInputStream(bytes) }; idle()
        val first = vm.state.value
        assertFalse(first.busy); assertNotNull(first.importedId); assertTrue(first.message!!.startsWith("Imported."))
        assertEquals(1, c.activities.listActivities().size)
        assertTrue(c.activities.loadActivity(first.importedId!!)!!.points.size > 10)
        vm.importFrom { ByteArrayInputStream(bytes) }; idle()
        assertEquals(first.importedId, vm.state.value.importedId); assertTrue(vm.state.value.message!!.contains("imported before"))
        assertEquals("a duplicate adds nothing", 1, c.activities.listActivities().size)
    }

    @Test fun `a file that is not an activity is refused with a reason and recorded in diagnostics`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        vm.importFrom { ByteArrayInputStream("this is not a track".toByteArray()) }; idle()
        assertNull(vm.state.value.importedId); assertTrue(vm.state.value.message!!.isNotBlank()); assertFalse(vm.state.value.busy)
        assertEquals(0, c.activities.listActivities().size)
        assertTrue(c.diagnostics.list().any { it.source == "import" })
    }

    @Test fun `an unreadable selection says so and saves nothing`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        vm.importFrom { null }; idle()
        assertEquals("Unable to read the selected file", vm.state.value.message); assertEquals(0, c.activities.listActivities().size)
    }

    @Test fun `a stream that fails while reading is reported without crashing`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        vm.importFrom { object : InputStream() { override fun read(): Int = throw java.io.IOException("disk gone") } }; idle()
        assertTrue(vm.state.value.message!!.startsWith("Import failed")); assertFalse(vm.state.value.busy); assertEquals(0, c.activities.listActivities().size)
        assertTrue(c.diagnostics.list().any { it.source == "import" && it.detail.contains("disk gone") })
    }

    @Test fun `cancelling while the file is read stops the import and saves nothing`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        val base = UiTestSupport.run("big")
        val start = base.summary.startedAtMillis
        val many = base.copy(points = (0 until 6000).map { com.recoveredfitness.core.domain.GeoPoint(start + it * 1000L, 51.5 + it * 0.00001, -0.1, 100.0, 5f, null) })
        val bytes = GpxCodec().export(many).toByteArray()
        vm.importFrom {
            object : InputStream() {
                private val inner = ByteArrayInputStream(bytes); private var reads = 0
                override fun read(): Int { if (reads++ == 5000) vm.cancel(); return inner.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int { vm.cancel(); return inner.read(b, off, len) }
            }
        }
        idle()
        assertEquals("Import cancelled", vm.state.value.message); assertEquals(0, c.activities.listActivities().size)
    }

    @Test fun `clear resets the screen state`() {
        val c = UiTestSupport.freshContainer(); val vm = ImportViewModel(c)
        vm.importFrom { null }; idle(); vm.clear()
        assertEquals(ImportUi(), vm.state.value)
    }
}
