package com.recoveredfitness.app.ui

import androidx.test.core.app.ApplicationProvider
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.core.sync.HttpSyncTransport
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YouViewModelTest {
    private lateinit var server: MockWebServer
    private val seen = mutableListOf<String>()
    private lateinit var tokens: MemoryTokens
    private lateinit var container: AppContainer
    private lateinit var vm: YouViewModel
    private val url get() = server.url("/").toString().trimEnd('/').replace("localhost", "127.0.0.1")

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/v1/auth/register" -> { seen += "register"; MockResponse().setResponseCode(201).setBody("""{"userId":"u"}""") }
                "/api/v1/auth/logout" -> { seen += "logout:" + request.getHeader("Authorization"); MockResponse().setBody("""{"loggedOut":true}""") }
                "/api/v1/auth/login" -> { seen += "login"; if (request.body.readUtf8().contains("wrong")) MockResponse().setResponseCode(401).setBody("""{"error":"bad"}""") else MockResponse().setBody("""{"accessToken":"acc","refreshToken":"ref"}""") }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        tokens = MemoryTokens(); container = UiTestSupport.freshContainer(tokens)
        vm = YouViewModel(container, 2025) { url, t -> HttpSyncTransport(url, t) }
    }
    @After fun tearDown() { server.shutdown() }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    @Test fun `server address rules`() {
        assertNull(vm.validateServer("https://sync.example.org")); assertNull(vm.validateServer("http://127.0.0.1:8080")); assertNull(vm.validateServer("http://192.168.1.4"))
        assertNotNull(vm.validateServer("http://sync.example.org")); assertNotNull(vm.validateServer("http://10.evil.example")); assertNotNull(vm.validateServer("http://192.168.evil.example")); assertNotNull(vm.validateServer("ftp://x")); assertNotNull(vm.validateServer("not a url")); assertNotNull(vm.validateServer(""))
    }

    @Test fun `sign in stores tokens, turns sync on and keeps the password out of state`() {
        vm.signIn(url, "me@example.org", "correct-password", register = false); idle()
        val s = vm.state.value.sync
        assertTrue(s.signedIn); assertTrue(s.enabled); assertEquals(url, s.serverUrl); assertEquals("Signed in. Sync is on.", s.message)
        assertEquals("ref", tokens.refreshToken); assertFalse(s.toString().contains("correct-password"))
        assertEquals(listOf("login"), seen)
    }

    @Test fun `create account registers then signs in`() {
        vm.signIn(url, "new@example.org", "correct-password", register = true); idle()
        assertEquals(listOf("register", "login"), seen); assertTrue(vm.state.value.sync.signedIn)
    }

    @Test fun `a rejected password leaves sync off and says so`() {
        vm.signIn(url, "me@example.org", "wrong", register = false); idle()
        val s = vm.state.value.sync
        assertFalse(s.signedIn); assertFalse(s.enabled); assertEquals("Sign in failed: email or password rejected.", s.message); assertNull(tokens.refreshToken)
    }

    @Test fun `sign out clears tokens and turns sync off without touching local data`() {
        container.activities.saveActivity(UiTestSupport.run("keep"))
        vm.signIn(url, "me@example.org", "correct-password", false); idle()
        vm.signOut(); idle()
        assertFalse(vm.state.value.sync.signedIn); assertFalse(vm.state.value.sync.enabled); assertNull(tokens.refreshToken)
        assertNotNull(container.activities.loadActivity("keep"))
    }

    @Test fun `sign out ends the session on the server before the tokens are dropped`() {
        vm.signIn(url, "me@example.org", "correct-password", false); idle()
        vm.signOut(); idle()
        assertEquals(listOf("login", "logout:Bearer acc"), seen)
        assertNull(tokens.refreshToken); assertNull(tokens.accessToken)
        assertTrue(vm.state.value.sync.message!!.contains("server session was ended"))
    }

    @Test fun `sign out still clears the tokens when the server cannot be reached and says so`() {
        vm.signIn(url, "me@example.org", "correct-password", false); idle()
        server.shutdown()
        vm.signOut(); idle()
        assertNull(tokens.refreshToken); assertFalse(vm.state.value.sync.enabled)
        assertTrue(vm.state.value.sync.message!!.contains("could not be reached"))
    }

    @Test fun `signing in to another account keeps each account's bookkeeping apart and returning finds it intact`() {
        container.activities.saveActivity(UiTestSupport.run("local"))
        vm.signIn(url, "a@example.org", "correct-password", false); idle()
        val outbox = container.sync.outbox
        outbox.setLatestVersion("local", 3); outbox.pullCursor = 42
        vm.signOut(); idle()
        vm.signIn(url, "A@example.org", "correct-password", false); idle()
        assertEquals(3, outbox.latestVersion("local")); assertEquals(42L, outbox.pullCursor)
        vm.signIn(url, "b@example.org", "correct-password", false); idle()
        assertEquals(0L, outbox.pullCursor); assertNull(outbox.latestVersion("local"))
        assertEquals("nothing is queued for the new account", 0, outbox.counts().pending)
        assertTrue(vm.state.value.sync.message!!.contains("different account"))
        assertTrue(seen.contains("logout:Bearer acc")) // the first account's session was ended after the new one was established
    }

    @Test fun `a different server address is a different scope`() {
        vm.signIn(url, "a@example.org", "correct-password", false); idle()
        container.sync.outbox.pullCursor = 7
        val other = MockWebServer().apply { dispatcher = server.dispatcher; start() }
        try {
            val otherUrl = other.url("/").toString().trimEnd('/').replace("localhost", "127.0.0.1")
            vm.signIn(otherUrl, "a@example.org", "correct-password", false); idle()
            assertEquals(0L, container.sync.outbox.pullCursor)
        } finally { other.shutdown() }
    }

    @Test fun `a release configuration refuses cleartext addresses at sign in`() {
        val release = YouViewModel(container, 2025, allowCleartext = false) { url, t -> HttpSyncTransport(url, t) }
        release.signIn(url, "me@example.org", "correct-password", false); idle()
        assertEquals("This build only connects over https.", release.state.value.sync.message); assertTrue(seen.isEmpty())
    }

    @Test fun `profile validation blocks saving and zones follow saved values`() {
        vm.saveProfile(AthleteProfile(maxHeartRate = 40)); idle()
        assertEquals("Maximum heart rate must be 100 to 230 bpm", vm.state.value.profileMessage); assertNull(container.profile.load().maxHeartRate)
        vm.saveProfile(AthleteProfile(maxHeartRate = 200, ftpWatts = 250, thresholdPaceSecondsPerKm = 300)); idle()
        val s = vm.state.value
        assertEquals("Zone 1: under 100 bpm", s.hrZones.first()); assertEquals(6, s.hrZones.size)
        assertEquals("Zone 1: under 137 W", s.powerZones.first()); assertEquals(7, s.powerZones.size)
        assertEquals(5, s.paceZones.size); assertTrue(s.paceZones.first().startsWith("Zone 1: slower than"))
    }

    @Test fun `encrypted backup restores into an empty database and a wrong passphrase is refused`() {
        container.activities.saveActivity(UiTestSupport.run("b1"))
        val out = ByteArrayOutputStream()
        vm.backupTo("long enough pass".toCharArray()) { out }; idle()
        assertTrue(vm.state.value.dataMessage!!.startsWith("Encrypted backup written")); assertTrue(out.size() > 100)
        val other = UiTestSupport.freshContainer()
        val vm2 = YouViewModel(other, 2025)
        vm2.restoreFrom("not the passphrase".toCharArray()) { ByteArrayInputStream(out.toByteArray()) }; idle()
        assertTrue(vm2.state.value.dataMessage!!.startsWith("Restore failed")); assertNull(other.activities.loadActivity("b1"))
        vm2.restoreFrom("long enough pass".toCharArray()) { ByteArrayInputStream(out.toByteArray()) }; idle()
        assertTrue(vm2.state.value.dataMessage!!.startsWith("Restored 1 activities")); assertNotNull(other.activities.loadActivity("b1"))
        vm2.restoreFrom("long enough pass".toCharArray()) { ByteArrayInputStream(out.toByteArray()) }; idle()
        assertTrue(vm2.state.value.dataMessage!!.contains("1 were already here"))
        vm.backupTo("short".toCharArray()) { ByteArrayOutputStream() }; idle()
        assertEquals("Use a passphrase of at least 8 characters", vm.state.value.dataMessage)
    }
}
