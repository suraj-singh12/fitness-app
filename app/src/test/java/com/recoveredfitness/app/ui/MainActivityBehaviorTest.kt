package com.recoveredfitness.app.ui

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.MainActivity
import com.recoveredfitness.app.recording.LiveRecording
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** View-level checks for D-005, D-018, D-024 and D-025. Frame timing and real device behavior are not covered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityBehaviorTest {
    @Before fun setUp() {
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase("recovered-fitness.db")
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
    }
    @After fun tearDown() { RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE)) }

    private fun launch(state: Bundle? = null) = Robolectric.buildActivity(MainActivity::class.java).create(state).start().resume().get()

    private fun find(root: View, predicate: (View) -> Boolean): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) { if (predicate(v)) out += v; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(root); return out
    }
    private fun button(a: MainActivity, label: String) = find(a.window.decorView) { it is Button && it.text.toString() == label }.single() as Button
    private fun openRecord(a: MainActivity) { button(a, "Record").performClick() }

    @Test
    fun `D-024 selected sport survives the permission round trip and activity recreation`() {
        val saved = Bundle()
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val first = controller.get(); openRecord(first)
        (find(first.window.decorView) { it is Spinner }.single() as Spinner).setSelection(ActivityType.entries.indexOf(ActivityType.RIDE))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        controller.saveInstanceState(saved)
        assertEquals("RIDE", saved.getString("selectedType"))
        val recreated = launch(saved); openRecord(recreated)
        val restoredSpinner = find(recreated.window.decorView) { it is Spinner }.single() as Spinner
        assertEquals(ActivityType.entries.indexOf(ActivityType.RIDE), restoredSpinner.selectedItemPosition)
    }

    @Test
    fun `D-005 sample updates refresh text in place without rebuilding the screen or the map`() {
        val a = launch(); openRecord(a)
        val active = RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "s1", points = emptyList())
        RecordingStateCenter.publish(active, LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val statusBefore = find(a.window.decorView) { it is TextView && it.text.startsWith("Samples:") }.single()
        val mapBefore = find(a.window.decorView) { it.javaClass.simpleName in setOf("MapLibreTrackMapView", "TrackCanvasView") }.single()
        for (i in 1..5) {
            val pts = (0 until i).map { GeoPoint(2_000L + it * 1000, 51.5 + it * 0.0001, 0.0) }
            RecordingStateCenter.publish(active.copy(points = pts), LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, i))
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        val statusAfter = find(a.window.decorView) { it is TextView && it.text.startsWith("Samples:") }.single()
        val mapAfter = find(a.window.decorView) { it.javaClass.simpleName in setOf("MapLibreTrackMapView", "TrackCanvasView") }.single()
        assertSame("status view must be reused", statusBefore, statusAfter)
        assertSame("map view must be reused", mapBefore, mapAfter)
        assertTrue((statusAfter as TextView).text.startsWith("Samples: 5"))
    }

    @Test
    fun `D-018 discard asks for confirmation and sends nothing until confirmed`() {
        val a = launch()
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, ActivityType.RUN, 1_000, sessionId = "s1"), LiveRecording(ActivityMetrics(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0), 0, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        openRecord(a)
        button(a, "Discard recording").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertNull("no service intent before confirmation", shadowOf(a.application).nextStartedService)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val intent = shadowOf(a.application).nextStartedService
        assertEquals("com.recoveredfitness.app.recording.DISCARD", intent.action)
        assertTrue(intent.getBooleanExtra("com.recoveredfitness.app.recording.EXTRA_CONFIRMED", false))
    }

    @Test
    fun `D-018 the notification discard intent opens a confirmation dialog`() {
        val intent = android.content.Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST_DISCARD, true)
        val a = Robolectric.buildActivity(MainActivity::class.java, intent).create().start().resume().get()
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog())
        assertNull(shadowOf(a.application).nextStartedService)
    }

    @Test
    fun `D-025 route deletion asks for confirmation first`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = com.recoveredfitness.app.data.RecoveredFitnessDatabase(context)
        val routes = com.recoveredfitness.app.data.RouteStore(db)
        routes.saveRoute(com.recoveredfitness.core.domain.SavedRoute("r1", "Loop", 1_000, listOf(GeoPoint(0, 51.5, 0.0), GeoPoint(0, 51.6, 0.0))))
        val a = launch()
        button(a, "Routes").performClick()
        button(a, "Loop").performClick()
        button(a, "Delete route").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertEquals(1, routes.listRoutes().size)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, routes.listRoutes().size)
        db.close()
    }
}
