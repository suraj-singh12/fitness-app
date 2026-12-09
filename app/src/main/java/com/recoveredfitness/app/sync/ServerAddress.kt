package com.recoveredfitness.app.sync

import java.net.URI

/**
 * Policy for the sync server address, in one place so it agrees with the platform. Release builds set `usesCleartextTraffic=false`, so they accept
 * https only. Debug builds (which re-enable cleartext in their own manifest) also accept http to a local or private-network address, where the
 * address must be an IP literal in a loopback or private range, `localhost`, or the emulator host alias `10.0.2.2`. A host name that merely begins
 * with digits, such as `10.evil.example`, is never treated as a private address.
 */
object ServerAddress {
    fun validate(url: String, allowCleartext: Boolean): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return "Server address is not a valid URL"
        val host = uri.host ?: return "Server address needs a host name"
        if (uri.rawQuery != null || uri.rawFragment != null) return "Server address must not contain a query or fragment"
        if (uri.userInfo != null) return "Server address must not contain a user name or password"
        return when {
            uri.scheme == "https" -> null
            uri.scheme == "http" && allowCleartext && isLocalHost(host) -> null
            uri.scheme == "http" && allowCleartext -> "Plain http is only accepted for local test servers. Use https."
            uri.scheme == "http" -> "This build only connects over https."
            else -> "Server address must start with https://"
        }
    }

    /** True for `localhost`, `[::1]`, and IPv4 literals in 127.0.0.0/8, 10.0.0.0/8, 172.16.0.0/12 and 192.168.0.0/16. */
    fun isLocalHost(host: String): Boolean {
        if (host.equals("localhost", ignoreCase = true) || host == "[::1]") return true
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) }) return false
        val n = parts.map { it.toInt() }
        if (n.any { it > 255 }) return false
        return n[0] == 127 || n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
    }
}
