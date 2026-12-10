package com.recoveredfitness.core.sync

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Session handling of [HttpSyncTransport] against a tiny in-process HTTP server (no sockets leave the machine). */
class HttpSessionTransportTest {
    private class Tokens(@Volatile override var accessToken: String? = null, @Volatile override var refreshToken: String? = null) : TokenStore

    private var server: HttpServer? = null
    @After fun stop() { server?.stop(0) }

    private fun serve(handler: (path: String, auth: String?, body: String) -> Triple<Int, String, Map<String, String>>): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.executor = Executors.newCachedThreadPool()
        s.createContext("/") { ex ->
            val (code, body, headers) = handler(ex.requestURI.path, ex.requestHeaders.getFirst("Authorization"), ex.requestBody.readBytes().toString(Charsets.UTF_8))
            headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
            val bytes = body.toByteArray(); ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong()); if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
            ex.close()
        }
        s.start(); server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @Test fun `concurrent refreshes present the refresh token once and share the new pair`() {
        val refreshCalls = AtomicInteger()
        val accepted = AtomicInteger()
        val base = serve { path, _, body ->
            if (path != "/api/v1/auth/refresh") return@serve Triple(404, "", emptyMap())
            refreshCalls.incrementAndGet(); Thread.sleep(300)
            // A replayed token is rejected, as the real server does outside the grace period.
            if (body.contains("r0") && accepted.getAndIncrement() == 0) Triple(200, """{"accessToken":"a1","refreshToken":"r1"}""", emptyMap()) else Triple(401, "{}", emptyMap())
        }
        val tokens = Tokens("a0", "r0")
        val start = CountDownLatch(1); val pool = Executors.newFixedThreadPool(2)
        val results = (1..2).map { pool.submit<Boolean> { start.await(); HttpSyncTransport(base, tokens).refreshSession() } }
        start.countDown()
        assertEquals(listOf(true, true), results.map { it.get() })
        pool.shutdown()
        assertEquals(1, refreshCalls.get()); assertEquals("a1", tokens.accessToken); assertEquals("r1", tokens.refreshToken)
    }

    @Test fun `logout calls the server with the access token`() {
        var seenAuth: String? = null
        val base = serve { path, auth, _ -> if (path == "/api/v1/auth/logout") { seenAuth = auth; Triple(200, """{"loggedOut":true}""", emptyMap()) } else Triple(404, "", emptyMap()) }
        assertTrue(HttpSyncTransport(base, Tokens("a0", "r0")).logout())
        assertEquals("Bearer a0", seenAuth)
    }

    @Test fun `logout refreshes an expired access token once and reports an unreachable server as not revoked`() {
        val logoutAuth = mutableListOf<String?>()
        val base = serve { path, auth, _ ->
            when (path) {
                "/api/v1/auth/logout" -> { logoutAuth += auth; if (auth == "Bearer a1") Triple(200, "{}", emptyMap()) else Triple(401, "{}", emptyMap()) }
                "/api/v1/auth/refresh" -> Triple(200, """{"accessToken":"a1","refreshToken":"r1"}""", emptyMap())
                else -> Triple(404, "", emptyMap())
            }
        }
        assertTrue(HttpSyncTransport(base, Tokens("old", "r0")).logout())
        assertEquals(listOf<String?>("Bearer old", "Bearer a1"), logoutAuth)
        assertFalse(HttpSyncTransport("http://127.0.0.1:1", Tokens("a", "r"), 300, 300).logout())
    }

    @Test fun `redirects are not followed so the bearer token never reaches another host`() {
        val leaked = AtomicInteger()
        val other = serve { _, auth, _ -> if (auth != null) leaked.incrementAndGet(); Triple(200, """{"schemaVersion":1,"changes":[],"nextRevision":0,"hasMore":false}""", emptyMap()) }
        val otherServer = server
        val base = serve { _, _, _ -> Triple(302, "", mapOf("Location" to "$other/api/v1/sync/changes")) }
        val r = HttpSyncTransport(base, Tokens("secret", "r")).changes(0, 10)
        otherServer?.stop(0)
        assertTrue(r.toString(), r is TransportResult.Fatal)
        assertEquals(0, leaked.get())
    }

    @Test fun `403 and 404 are terminal, 408 is a bounded timeout retry`() {
        for (code in listOf(403, 404)) {
            val base = serve { _, _, _ -> Triple(code, "{}", emptyMap()) }
            assertTrue("HTTP $code", HttpSyncTransport(base, Tokens("a", "r")).changes(0, 10) is TransportResult.Fatal)
            server?.stop(0)
        }
        val timeout = serve { _, _, _ -> Triple(408, "{}", emptyMap()) }
        assertTrue(HttpSyncTransport(timeout, Tokens("a", "r")).changes(0, 10) is TransportResult.Retry)
        server?.stop(0)
        val base = serve { _, _, _ -> Triple(400, "{}", emptyMap()) }
        assertTrue(HttpSyncTransport(base, Tokens("a", "r")).changes(0, 10) is TransportResult.Fatal)
    }

    @Test fun `a failed refresh clears the tokens and a waiting caller then gets false`() {
        val base = serve { _, _, _ -> Triple(401, "{}", emptyMap()) }
        val tokens = Tokens("a", "r"); assertFalse(HttpSyncTransport(base, tokens).refreshSession())
        assertNull(tokens.refreshToken); assertNull(tokens.accessToken)
    }
}
