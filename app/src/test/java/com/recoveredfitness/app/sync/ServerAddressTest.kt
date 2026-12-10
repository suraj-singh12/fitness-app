package com.recoveredfitness.app.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test fun `host names that only start like a private address are not private`() {
        for (h in listOf("10.evil.example", "192.168.evil.example", "127.0.0.1.evil.example", "10.0.0.1.example.org", "172.16.evil.example", "10.0.0", "10.0.0.256", "1.2.3.4"))
            assertFalse(h, ServerAddress.isLocalHost(h))
        for (h in listOf("localhost", "127.0.0.1", "10.0.2.2", "10.1.2.3", "192.168.1.4", "172.16.0.1", "172.31.255.255", "[::1]"))
            assertTrue(h, ServerAddress.isLocalHost(h))
        assertFalse(ServerAddress.isLocalHost("172.32.0.1")); assertFalse(ServerAddress.isLocalHost("172.15.0.1"))
    }

    @Test fun `a debug build accepts http only to local addresses`() {
        assertNull(ServerAddress.validate("http://192.168.1.4:8080", true)); assertNull(ServerAddress.validate("http://10.0.2.2:8080", true))
        assertNotNull(ServerAddress.validate("http://10.evil.example", true)); assertNotNull(ServerAddress.validate("http://192.168.attacker.example", true))
        assertNotNull(ServerAddress.validate("http://sync.example.org", true)); assertNull(ServerAddress.validate("https://sync.example.org", true))
    }

    @Test fun `a release build refuses all cleartext, matching the manifest`() {
        for (u in listOf("http://127.0.0.1:8080", "http://192.168.1.4", "http://localhost", "http://10.evil.example")) assertNotNull(u, ServerAddress.validate(u, false))
        assertNull(ServerAddress.validate("https://sync.example.org", false))
    }

    @Test fun `credentials in the address, other schemes and junk are refused`() {
        for (u in listOf("https://user:pw@sync.example.org", "ftp://x", "not a url", "", "https://")) assertNotNull(u, ServerAddress.validate(u, true))
    }
}
