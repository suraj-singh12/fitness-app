package com.recoveredfitness.core.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONException
import org.json.JSONObject

/** Where the transport keeps the session tokens. The app implements this with Keystore-encrypted storage. */
interface TokenStore {
    var accessToken: String?
    var refreshToken: String?
}

/** Tokens held only in memory. A sign in is first done against one of these, so a failed or interrupted attempt never touches the stored session. */
class InMemoryTokenStore(override var accessToken: String? = null, override var refreshToken: String? = null) : TokenStore

/** HTTP implementation of [SyncTransport] for the backend described in docs/api/openapi.yaml. No endpoint or credential is built in. */
class HttpSyncTransport(baseUrl: String, private val tokens: TokenStore, private val connectTimeoutMillis: Int = 10_000, private val readTimeoutMillis: Int = 30_000) : SyncTransport, DocumentTransport {
    private val base = baseUrl.trimEnd('/')

    private companion object { val REFRESH_LOCK = Any() }

    override fun push(request: PushRequest): TransportResult<PushResponse> =
        call("POST", "/api/v1/sync/push", SyncContractJson.toJson(request).toString(), true) { SyncContractJson.pushResponse(JSONObject(it)) }

    override fun changes(sinceRevision: Long, limit: Int): TransportResult<ChangesResponse> =
        call("GET", "/api/v1/sync/changes?since=$sinceRevision&limit=$limit", null, true) { SyncContractJson.changesResponse(JSONObject(it)) }

    /**
     * Rotates the session tokens. The server treats a replayed refresh token as theft, so refreshes are single-flight for the whole process: a run that
     * waited on the lock finds that the stored refresh token already changed and uses the new pair instead of presenting the old token again.
     * Every [TokenStore] reads and writes the same storage, so this holds across the foreground sync and the background worker.
     */
    override fun refreshSession(): Boolean {
        val seen = tokens.refreshToken ?: return false
        synchronized(REFRESH_LOCK) {
            val refresh = tokens.refreshToken ?: return false
            if (refresh != seen) return true
            val r = call("POST", "/api/v1/auth/refresh", JSONObject().put("refreshToken", refresh).toString(), false) { JSONObject(it) }
            if (r !is TransportResult.Ok) {
                if (r is TransportResult.Fatal || r is TransportResult.Unauthorized) { tokens.accessToken = null; tokens.refreshToken = null }
                return false
            }
            tokens.accessToken = r.value.getString("accessToken"); tokens.refreshToken = r.value.getString("refreshToken")
            return true
        }
    }

    /**
     * Ends this device's session on the server so the refresh token that is about to be discarded stops working. Best effort: an expired access token
     * is refreshed once first. Returns true when the server confirmed. The caller clears the local tokens whatever the result.
     */
    fun logout(): Boolean {
        var result = call("POST", "/api/v1/auth/logout", "{}", true) { JSONObject(it) }
        if (result is TransportResult.Unauthorized && refreshSession()) result = call("POST", "/api/v1/auth/logout", "{}", true) { JSONObject(it) }
        return result is TransportResult.Ok
    }

    /** Creates an account on the server the user configured, then signs in. Returns null on success or a message. */
    fun register(email: String, password: String, deviceLabel: String? = null): String? {
        val body = JSONObject().put("email", email).put("password", password)
        return when (val r = call("POST", "/api/v1/auth/register", body.toString(), false) { JSONObject(it) }) {
            is TransportResult.Ok -> login(email, password, deviceLabel)
            is TransportResult.Unauthorized -> "registration rejected"
            is TransportResult.Retry -> r.reason
            is TransportResult.Fatal -> r.reason
        }
    }

    /** Signs in and stores the tokens. Returns null on success or a message. */
    fun login(email: String, password: String, deviceLabel: String? = null): String? = authenticate("/api/v1/auth/login", email, password, deviceLabel)

    private fun authenticate(path: String, email: String, password: String, deviceLabel: String?): String? {
        val body = JSONObject().put("email", email).put("password", password).putOpt("deviceLabel", deviceLabel)
        return when (val r = call("POST", path, body.toString(), false) { JSONObject(it) }) {
            is TransportResult.Ok -> { tokens.accessToken = r.value.getString("accessToken"); tokens.refreshToken = r.value.getString("refreshToken"); null }
            is TransportResult.Unauthorized -> "email or password rejected"
            is TransportResult.Retry -> r.reason
            is TransportResult.Fatal -> r.reason
        }
    }

    /**
     * Deletes the account on the server with all its data and sessions. Returns null on success or a message. The caller clears local tokens
     * and bookkeeping only when this returns null.
     */
    fun deleteAccount(password: String): String? = confirmed("/api/v1/account", password)

    /** Deletes everything this account has synchronized but keeps the account. Returns null on success or a message. */
    fun deleteSyncedData(password: String): String? = confirmed("/api/v1/sync/data", password)

    private fun confirmed(path: String, password: String): String? {
        var r = call("DELETE", path, JSONObject().put("password", password).toString(), true) { JSONObject(it) }
        if (r is TransportResult.Unauthorized && refreshSession()) r = call("DELETE", path, JSONObject().put("password", password).toString(), true) { JSONObject(it) }
        return when (r) {
            is TransportResult.Ok -> null
            is TransportResult.Unauthorized -> "sign in again before deleting"
            is TransportResult.Retry -> r.reason
            is TransportResult.Fatal -> if (r.kind == FailureKind.FORBIDDEN) "password rejected" else r.reason
        }
    }

    // ---- documents and profile ----

    private fun path(kind: String) = when (kind) { DocKinds.WORKOUT -> "workouts"; DocKinds.PLAN -> "plans"; DocKinds.GOAL -> "goals"; else -> throw IllegalArgumentException("unknown document kind $kind") }

    override fun documentChanges(since: Long, limit: Int): DocResult<DocChangesPage> =
        docCall("GET", "/api/v1/sync/documents?since=$since&limit=$limit", null) { j ->
            val arr = j.getJSONArray("changes")
            DocChangesPage((0 until arr.length()).map { i ->
                val e = arr.getJSONObject(i); val deleted = e.getBoolean("deleted")
                DocChange(e.getLong("revision"), e.getString("kind"), e.getString("id"), e.getInt("version"), deleted, if (deleted) null else e.getString("name"), if (deleted) null else e.getJSONObject("data").toString())
            }, j.getLong("nextRevision"), j.getBoolean("hasMore"))
        }

    override fun getDocument(kind: String, id: String): DocResult<RemoteDoc> =
        if (kind == DocKinds.PROFILE) docCall("GET", "/api/v1/profile", null) { j -> if (j.getInt("version") == 0) null else RemoteDoc(j.getInt("version"), "Profile", j.getJSONObject("profile").toString()) }.let { r ->
            if (r is DocResult.Ok && r.value == null) DocResult.NotFound else @Suppress("UNCHECKED_CAST") (r as DocResult<RemoteDoc>)
        } else docCall("GET", "/api/v1/${path(kind)}/$id", null) { j -> RemoteDoc(j.getInt("version"), j.getString("name"), j.getJSONObject("data").toString()) }

    override fun createDocument(kind: String, id: String, name: String, data: String): DocResult<Int> =
        if (kind == DocKinds.PROFILE) putProfile(data, 0)
        else docCall("POST", "/api/v1/${path(kind)}", JSONObject().put("id", id).put("name", name).put("data", JSONObject(data)).toString()) { it.getInt("version") }

    override fun updateDocument(kind: String, id: String, name: String, data: String, ifVersion: Int): DocResult<Int> =
        if (kind == DocKinds.PROFILE) putProfile(data, ifVersion)
        else docCall("PUT", "/api/v1/${path(kind)}/$id", JSONObject().put("name", name).put("data", JSONObject(data)).put("ifVersion", ifVersion).toString()) { it.getInt("version") }

    override fun deleteDocument(kind: String, id: String): DocResult<Unit> =
        if (kind == DocKinds.PROFILE) DocResult.Fatal("the profile cannot be deleted") else docCall("DELETE", "/api/v1/${path(kind)}/$id", null) { }

    private fun putProfile(data: String, ifVersion: Int): DocResult<Int> =
        docCall("PUT", "/api/v1/profile", JSONObject(data).put("ifVersion", ifVersion).toString()) { it.getInt("version") }

    /** Like [call] but keeps the 404 and 409 answers and the server's error code, which the document sync acts on. */
    private fun <T> docCall(method: String, path: String, body: String?, parse: (JSONObject) -> T): DocResult<T> {
        val connection = try { URI("$base$path").toURL().openConnection() as HttpURLConnection } catch (e: Exception) { return DocResult.Fatal("invalid server address") }
        return try {
            connection.instanceFollowRedirects = false; connection.requestMethod = method; connection.connectTimeout = connectTimeoutMillis; connection.readTimeout = readTimeoutMillis
            val token = tokens.accessToken ?: return DocResult.Unauthorized
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json"); connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
            val error = runCatching { JSONObject(text).optJSONObject("error") }.getOrNull()
            val kind = FailureClassifier.fromHttp(code)
            val retryAfter = FailureClassifier.retryAfterMillis(connection.getHeaderField("Retry-After"), System.currentTimeMillis())
            when {
                code in 200..299 -> try { DocResult.Ok(parse(JSONObject(text))) } catch (e: JSONException) { DocResult.Fatal("unreadable server response") }
                code == 401 -> DocResult.Unauthorized
                code == 404 && error?.optString("code") == "not_found" &&
                    error.optString("message") in setOf("workout not found", "plan not found", "goal not found", "route not found", "profile not found") -> DocResult.NotFound
                code == 409 -> DocResult.Conflict(error?.optString("code") ?: runCatching { JSONObject(text).optString("code", "conflict") }.getOrDefault("conflict"))
                kind.retryable || code == 403 || code == 404 -> DocResult.Retry("server answered HTTP $code", retryAfter, kind)
                else -> DocResult.Fatal("server rejected request with HTTP $code")
            }
        } catch (e: IOException) {
            DocResult.Retry("network unavailable: ${e.javaClass.simpleName}", kind = FailureClassifier.fromException(e))
        } finally { connection.disconnect() }
    }

    private fun <T> call(method: String, path: String, body: String?, authorized: Boolean, parse: (String) -> T): TransportResult<T> {
        val connection = try { URI("$base$path").toURL().openConnection() as HttpURLConnection } catch (e: Exception) { return TransportResult.Fatal("invalid server address") }
        return try {
            connection.instanceFollowRedirects = false; connection.requestMethod = method; connection.connectTimeout = connectTimeoutMillis; connection.readTimeout = readTimeoutMillis
            if (authorized) { val token = tokens.accessToken ?: return TransportResult.Unauthorized; connection.setRequestProperty("Authorization", "Bearer $token") }
            if (body != null) { connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json"); connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = connection.responseCode
            when {
                code in 200..299 -> try { TransportResult.Ok(parse(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))) } catch (e: JSONException) { TransportResult.Fatal("unreadable server response", FailureKind.SERVER) }
                code == 401 -> TransportResult.Unauthorized
                else -> {
                    val kind = FailureClassifier.fromHttp(code)
                    if (kind.retryable) TransportResult.Retry(if (kind == FailureKind.RATE_LIMITED) "rate limited" else "server answered HTTP $code", FailureClassifier.retryAfterMillis(connection.getHeaderField("Retry-After"), System.currentTimeMillis()), kind)
                    else TransportResult.Fatal("server rejected request with HTTP $code", kind)
                }
            }
        } catch (e: IOException) { TransportResult.Retry("network unavailable: ${e.javaClass.simpleName}", null, FailureClassifier.fromException(e)) } finally { connection.disconnect() }
    }
}
