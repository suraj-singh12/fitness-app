package com.recoveredfitness.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.recoveredfitness.app.recording.RecordingStateCenter
import com.recoveredfitness.app.sensors.BleCandidate
import com.recoveredfitness.app.sensors.BleSensorStatus
import com.recoveredfitness.app.sensors.TimestampedHeartRate
import com.recoveredfitness.core.domain.SavedRoute
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.sensors.HeartRateMeasurement
import com.recoveredfitness.core.sensors.LiveSensorReading
import com.recoveredfitness.core.recording.RecordingSnapshot
import com.recoveredfitness.core.recording.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeSensors : SensorsAccess {
    override val status = MutableStateFlow(BleSensorStatus("IDLE"))
    override val candidates = MutableStateFlow<List<BleCandidate>>(emptyList())
    override val heartRate = MutableStateFlow<TimestampedHeartRate?>(null)
    override val live = MutableStateFlow<LiveSensorReading?>(null)
    val calls = mutableListOf<String>()
    override fun scan() { calls += "scan" }
    override fun connect(address: String) { calls += "connect:$address" }
    override fun disconnect() { calls += "disconnect" }
}

/** The screens that replaced the classic View screens: sensors, routes, import, Health Connect, discard from the notification, delete all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ToolsComposeTest {
    @get:Rule val rule = createComposeRule()
    private val host = FakeHost()

    @After fun tearDown() { RecordingStateCenter.publish(RecordingSnapshot(RecordingState.IDLE), UiTestSupport.idleLive) }

    private fun show(c: AppContainer = UiTestSupport.freshContainer(), tab: Tab = Tab.YOU, sensors: SensorsAccess? = null, discard: StateFlow<Boolean> = MutableStateFlow(false), handled: () -> Unit = {}): AppContainer {
        rule.setContent { AppShell(c, host, null, false, tab, ticking = false, sensorsAccess = sensors, discardRequests = discard, onDiscardHandled = handled) }
        return c
    }
    private fun open(tool: String) {
        rule.onNodeWithTag(if (tool == "import") "you-open-data" else "you-open-connections").performScrollTo().performClick()
        rule.onNodeWithTag("tool-$tool").performScrollTo().performClick()
        rule.waitForIdle()
    }

    // ---- sensors

    @Test fun `the sensors screen lists candidates, sends scan and connect and shows readings and staleness`() {
        val s = FakeSensors()
        s.candidates.value = listOf(BleCandidate("AA:BB", "Strap", -60))
        s.status.value = BleSensorStatus("CONNECTED", "Strap", null)
        s.heartRate.value = TimestampedHeartRate(System.currentTimeMillis(), HeartRateMeasurement(142, null, listOf(800, 810)))
        s.live.value = LiveSensorReading(System.currentTimeMillis(), 88.0, 240, null, "csc")
        show(sensors = s); open("sensors")
        rule.onNodeWithTag("sensors").assertIsDisplayed()
        rule.onNodeWithText("Connected · Strap").assertExists()
        rule.onNodeWithText("Heart rate: 142 bpm").assertExists(); rule.onNodeWithText("Power: 240 W").assertExists(); rule.onNodeWithText("Cadence: 88 rpm").assertExists()
        rule.onNodeWithTag("sensor-scan").performClick(); rule.onNodeWithTag("sensor-AA:BB").performScrollTo().performClick(); rule.onNodeWithTag("sensor-disconnect").performScrollTo().performClick()
        assertEquals(listOf("scan", "connect:AA:BB", "disconnect"), s.calls)
        s.heartRate.value = TimestampedHeartRate(System.currentTimeMillis() - 60_000, HeartRateMeasurement(142))
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("stale", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `without readings the screen says there is no reading instead of a zero, and back returns to You`() {
        show(sensors = FakeSensors()); open("sensors")
        rule.onNodeWithText("Heart rate: no reading").assertExists(); rule.onNodeWithText("Power: no reading").assertExists()
        rule.onNodeWithText("Nothing is listed yet. Wake the sensor and press Scan.").assertExists()
        rule.onNodeWithText("Back to You").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("you-connections").assertIsDisplayed()
    }

    @Test fun `the sensors screen explains when Bluetooth access is not available`() {
        show(sensors = null); open("sensors")
        rule.onNodeWithText("Bluetooth sensors are not available here.").assertIsDisplayed()
    }

    // ---- routes

    @Test fun `saved routes list, open and need a confirmation before delete`() {
        val c = UiTestSupport.freshContainer()
        val pts = (0..5).map { GeoPoint(0, 51.5 + it * 0.001, -0.1) }
        c.routes.saveRoute(SavedRoute("r1", "Park loop", 1_700_000_000_000, pts))
        show(c); open("routes")
        rule.onNodeWithTag("route-r1").assertIsDisplayed()
        rule.onNodeWithTag("route-r1").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Park loop").assertExists(); rule.onNodeWithText("6 points", substring = true).assertExists()
        rule.onNodeWithTag("route-delete").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals("nothing is deleted until confirmed", 1, c.routes.listRoutes().size)
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        assertEquals(1, c.routes.listRoutes().size)
        rule.onNodeWithTag("route-delete").performScrollTo().performClick(); rule.onNodeWithTag("route-delete-confirm").performClick(); rule.waitForIdle()
        assertEquals(0, c.routes.listRoutes().size)
        rule.onNodeWithText("No saved routes").assertExists()
    }

    @Test fun `an activity track can be saved as a route from its detail`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("rt", name = "Hill run"))
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-rt").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Edit, export and share").performScrollTo().performClick()
        rule.onNodeWithTag("save-route").performScrollTo().performClick(); rule.waitForIdle()
        val route = c.routes.listRoutes().single()
        assertEquals("Hill run route", route.second); assertEquals(41, c.routes.loadRoute(route.first)!!.points.size)
    }

    // ---- import

    @Test fun `the import screen asks the host for a file and shows the outcome`() {
        val c = show(); open("import")
        rule.onNodeWithTag("import").assertIsDisplayed()
        rule.onNodeWithTag("import-pick").performClick()
        assertEquals(listOf("pick"), host.calls)
        assertEquals(0, c.activities.listActivities().size)
    }

    // ---- Health Connect on the detail screen

    private fun detailWith(health: FakeHealth): AppContainer {
        val c = UiTestSupport.freshContainer(health = health)
        c.activities.saveActivity(UiTestSupport.run("hc"))
        show(c, Tab.ACTIVITIES)
        rule.onNodeWithTag("activity-hc").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Edit, export and share").performScrollTo().performClick()
        return c
    }

    @Test fun `Health Connect export is offered once and then marked as done`() {
        val health = FakeHealth(); val c = detailWith(health)
        rule.onNodeWithTag("health").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Provider: available. Permissions: granted. Not exported.", substring = true).assertExists()
        rule.onNodeWithTag("health-export").performScrollTo().assertIsEnabled().performClick(); rule.waitForIdle()
        assertEquals(listOf("hc"), health.exported); assertTrue(c.integrations.alreadyExported("hc", "health_connect"))
        rule.onNodeWithTag("health-export").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Already exported from this device.", substring = true).assertExists()
    }

    @Test fun `missing permissions offer the grant button and block export`() {
        val health = FakeHealth(granted = false); detailWith(health)
        rule.onNodeWithTag("health-export").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("health-permissions").performScrollTo().performClick()
        assertEquals(listOf("healthPermissions"), host.calls)
    }

    @Test fun `an unavailable provider blocks export and shows no grant button`() {
        detailWith(FakeHealth(availability = "unavailable", granted = false))
        rule.onNodeWithTag("health-export").performScrollTo().assertIsNotEnabled()
        assertEquals(0, rule.onAllNodes(hasTestTag("health-permissions")).fetchSemanticsNodes().size)
        rule.onNodeWithText("Provider: unavailable.", substring = true).assertExists()
    }

    @Test fun `a failed export is reported and nothing is marked`() {
        val health = FakeHealth(failWith = "provider refused"); val c = detailWith(health)
        rule.onNodeWithTag("health-export").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("provider refused").assertExists()
        assertEquals(false, c.integrations.alreadyExported("hc", "health_connect"))
    }

    @Test fun `share is handed to the host`() {
        detailWith(FakeHealth())
        rule.onNodeWithTag("share-gpx").performScrollTo().performClick()
        assertEquals(listOf("share:GPX:hc:hide=false"), host.calls)
    }

    @Test fun `FIT share and export are reachable and pass the hide start and end choice`() {
        detailWith(FakeHealth())
        rule.onNodeWithTag("share-fit").performScrollTo().performClick()
        rule.onNodeWithTag("hide-ends").performScrollTo().performClick()
        rule.onNodeWithTag("share-fit").performScrollTo().performClick()
        rule.onNodeWithTag("export-all").performScrollTo().performClick()
        assertEquals(listOf("share:FIT:hc:hide=false", "share:FIT:hc:hide=true", "export:hc:hide=true"), host.calls)
    }

    // ---- notification discard, delete all, totals

    @Test fun `the notification discard request opens Record and asks first, and nothing is sent until the user confirms`() {
        val request = MutableStateFlow(false); var handled = 0
        show(tab = Tab.TODAY, discard = request, handled = { handled++; request.value = false })
        RecordingStateCenter.publish(RecordingSnapshot(RecordingState.RECORDING, com.recoveredfitness.core.domain.ActivityType.RUN, 1_000, sessionId = "s1"), UiTestSupport.idleLive)
        request.value = true; rule.waitForIdle()
        rule.onNodeWithTag("record").assertIsDisplayed()
        rule.onNodeWithText("Discard recording?").assertIsDisplayed()
        assertEquals(1, handled); assertTrue(host.calls.isEmpty())
        rule.onNodeWithText("Keep recording").performClick(); rule.waitForIdle()
        assertTrue(host.calls.isEmpty())
        request.value = true; rule.waitForIdle()
        rule.onNodeWithText("Discard").performClick()
        assertEquals(listOf("discard"), host.calls)
    }

    @Test fun `delete all asks first and then removes every activity`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("d1")); c.activities.saveActivity(UiTestSupport.run("d2"))
        show(c)
        rule.onNodeWithTag("you-open-data").performScrollTo().performClick()
        rule.onNodeWithTag("delete-all").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        assertEquals(2, c.activities.listActivities().size)
        rule.onNodeWithTag("delete-all").performScrollTo().performClick(); rule.onNodeWithTag("delete-all-confirm").performClick(); rule.waitForIdle()
        assertEquals(0, c.activities.listActivities().size)
        rule.onNodeWithText("Deleted 2 activities from this device").assertExists()
    }

    @Test fun `insights show totals with weekly and monthly progress and records by sport`() {
        val c = UiTestSupport.freshContainer()
        c.activities.saveActivity(UiTestSupport.run("t1"))
        show(c, Tab.TRAINING)
        rule.onNodeWithTag("open-insights").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("totals").performScrollTo().assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("1 activities, 1.80 km", substring = true)).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Weekly and sport breakdown").performScrollTo().performClick()
        assertTrue(rule.onAllNodes(hasText("Run: 1 activities, longest 1.80 km")).fetchSemanticsNodes().isNotEmpty())
    }
}
