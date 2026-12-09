package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.SyncContractJson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentLength
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Owns the database, services and HTTP engine. Tests start and stop it repeatedly against the same database to check restart persistence. */
class BackendServer(private val config: AppConfig, private val clock: Clock = Clock.systemUTC()) : AutoCloseable {
    val db = Db(config)
    private val auth = AuthService(db, config, PasswordHasher(config.bcryptCost), clock)
    private val sync = SyncService(db, clock, config)
    private val docs = DocumentService(db, config, clock)
    private val authLimiter = RateLimiter(clock = { clock.millis() })
    private val apiLimiter = RateLimiter(clock = { clock.millis() })
    private val invalidTokenLimiter = RateLimiter(clock = { clock.millis() })
    private var maintenance: ScheduledExecutorService? = null
    private var engine: NettyApplicationEngine? = null
    val port: Int get() = runBlocking { engine!!.resolvedConnectors().first().port }

    fun start(): BackendServer {
        val applied = db.migrate()
        JsonLog.info("migrations", "applied" to applied)
        engine = embeddedServer(Netty, port = config.port, host = config.host) { module() }.also { it.start(wait = false) }
        maintenance = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "fitness-maintenance").apply { isDaemon = true } }.also { executor ->
            executor.scheduleWithFixedDelay({
                try {
                    val counts = BackendMaintenance(db, clock).runBatch()
                    if (counts.activities + counts.documents + counts.sessions > 0) {
                        JsonLog.info("maintenance", "activities" to counts.activities, "documents" to counts.documents, "sessions" to counts.sessions)
                    }
                } catch (e: Exception) {
                    JsonLog.error("maintenance_failed", "type" to e.javaClass.simpleName)
                }
            }, 60, 3_600, TimeUnit.SECONDS)
        }
        JsonLog.info("started", "port" to port)
        return this
    }

    fun stop() {
        maintenance?.shutdownNow()
        maintenance?.awaitTermination(2, TimeUnit.SECONDS)
        maintenance = null
        engine?.stop(100, 2000)
        engine = null
    }
    override fun close() { stop(); db.close() }

    private suspend fun <T> blocking(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun clientIp(call: ApplicationCall): String =
        (if (config.trustProxyHeader) call.request.header("X-Forwarded-For")?.substringAfterLast(',')?.trim() else null) ?: call.request.local.remoteAddress

    private suspend fun ApplicationCall.body(max: Long = config.maxBodyBytes): String {
        val len = request.contentLength()
        if (len != null && len > max) throw ApiException(413, "payload_too_large", "request body exceeds $max bytes")
        val ch: ByteReadChannel = receiveChannel()
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (true) {
            val n = ch.readAvailable(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw ApiException(413, "payload_too_large", "request body exceeds $max bytes")
        }
        return out.toString(Charsets.UTF_8)
    }

    private suspend fun ApplicationCall.jsonBody(max: Long = config.maxBodyBytes): JSONObject = try { JSONObject(body(max)) } catch (e: JSONException) { throw badRequest("body must be a JSON object") }

    private suspend fun ApplicationCall.reply(status: Int, json: Any) = respondText(json.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))

    private suspend fun ApplicationCall.principal(): Principal {
        // Failed attempts are counted per client address and, once over the limit, refused before the database is touched.
        val key = "ip:${clientIp(this)}"
        val blocked = invalidTokenLimiter.peek(key, config.invalidTokenLimitPerMinute)
        if (blocked > 0) throw ApiException(429, "rate_limited", "too many invalid credentials, retry later", blocked)
        fun invalid(): Nothing { invalidTokenLimiter.check(key, config.invalidTokenLimitPerMinute); throw unauthorized() }
        val h = request.header(HttpHeaders.Authorization) ?: invalid()
        if (!h.startsWith("Bearer ")) invalid()
        val p = try { blocking { auth.authenticate(h.removePrefix("Bearer ").trim()) } } catch (e: ApiException) { if (e.status == 401) invalid() else throw e }
        val retry = apiLimiter.check("u:${p.userId}", config.apiRateLimitPerMinute)
        if (retry > 0) throw ApiException(429, "rate_limited", "too many requests", retry)
        attributes.put(UserKey, p.userId.toString())
        return p
    }

    private fun ApplicationCall.limitAuth() {
        val retry = authLimiter.check("ip:${clientIp(this)}", config.authRateLimitPerMinute)
        if (retry > 0) throw ApiException(429, "rate_limited", "too many attempts, retry later", retry)
    }

    private fun uuid(s: String?): UUID = try { UUID.fromString(s) } catch (e: Exception) { throw notFound() }
    private fun ApplicationCall.q(name: String) = request.queryParameters[name]
    private fun ApplicationCall.longQ(name: String): Long? = q(name)?.let { it.toLongOrNull() ?: throw badRequest("$name must be an integer") }
    private fun ApplicationCall.intQ(name: String, d: Int): Int = q(name)?.let { it.toIntOrNull() ?: throw badRequest("$name must be an integer") } ?: d

    private val requestLogging = createApplicationPlugin("RequestLogging") {
        val started = io.ktor.util.AttributeKey<Long>("startNanos")
        onCall { it.attributes.put(started, System.nanoTime()) }
        onCallRespond { call, _ ->
            call.response.header("X-Content-Type-Options", "nosniff"); call.response.header("Cache-Control", "no-store")
        }
        on(io.ktor.server.application.hooks.ResponseSent) { call ->
            // Only method, templated path, status, duration and user id are logged. Never headers, query strings or bodies.
            JsonLog.info("request", "method" to call.request.httpMethod.value, "path" to JsonLog.template(call.request.path()), "status" to (call.response.status()?.value ?: 0),
                "ms" to (System.nanoTime() - (call.attributes.getOrNull(started) ?: System.nanoTime())) / 1_000_000, "user" to call.attributes.getOrNull(UserKey))
        }
    }

    private fun Application.module() {
        install(requestLogging)
        install(StatusPages) {
            exception<ApiException> { call, e ->
                e.retryAfterSeconds?.let { call.response.header(HttpHeaders.RetryAfter, it.toString()) }
                call.reply(e.status, errorJson(e.code, e.message ?: "error"))
            }
            exception<JSONException> { call, _ -> call.reply(400, errorJson("bad_request", "malformed JSON")) }
            exception<IllegalArgumentException> { call, e -> call.reply(400, errorJson("bad_request", e.message ?: "invalid request")) }
            exception<Throwable> { call, e ->
                JsonLog.error("unhandled", "type" to e.javaClass.simpleName)
                call.reply(500, errorJson("internal", "internal error"))
            }
            status(HttpStatusCode.NotFound) { call, _ -> call.reply(404, errorJson("not_found", "no such route")) }
            status(HttpStatusCode.MethodNotAllowed) { call, _ -> call.reply(405, errorJson("method_not_allowed", "method not allowed")) }
        }
        routing {
            get("/health/live") { call.reply(200, JSONObject().put("status", "UP")) }
            get("/health/ready") {
                if (blocking { db.ping() }) call.reply(200, JSONObject().put("status", "UP")) else call.reply(503, JSONObject().put("status", "DOWN"))
            }

            // ---- auth ----
            post("/api/v1/auth/register") {
                call.limitAuth(); val b = call.jsonBody()
                val id = blocking { auth.register(b.optString("email"), b.optString("password")) }
                call.reply(201, JSONObject().put("userId", id.toString()))
            }
            post("/api/v1/auth/login") {
                call.limitAuth(); val b = call.jsonBody()
                call.reply(200, blocking { auth.login(b.optString("email"), b.optString("password"), b.optString("deviceLabel", "").ifEmpty { null }) })
            }
            post("/api/v1/auth/refresh") {
                call.limitAuth(); val b = call.jsonBody()
                call.reply(200, blocking { auth.refresh(b.optString("refreshToken")) })
            }
            post("/api/v1/auth/logout") { val p = call.principal(); blocking { auth.logout(p) }; call.reply(200, JSONObject().put("loggedOut", true)) }
            post("/api/v1/auth/revoke") {
                val p = call.principal(); val b = call.jsonBody()
                val sid = if (b.has("sessionId")) uuid(b.optString("sessionId")) else null
                if (sid == null && b.optBoolean("allOthers", false).not()) throw badRequest("provide sessionId or allOthers=true")
                call.reply(200, JSONObject().put("revoked", blocking { auth.revoke(p, sid) }))
            }
            get("/api/v1/auth/sessions") { val p = call.principal(); call.reply(200, JSONObject().put("sessions", blocking { auth.sessions(p) })) }
            get("/api/v1/account") { val p = call.principal(); call.reply(200, blocking { auth.account(p) }) }
            delete("/api/v1/account") {
                val p = call.principal(); val b = call.jsonBody()
                blocking { auth.deleteAccount(p, b.optString("password")) }
                call.reply(200, JSONObject().put("deleted", true))
            }

            delete("/api/v1/sync/data") {
                val p = call.principal(); val b = call.jsonBody()
                call.reply(200, blocking { auth.deleteSyncedData(p, b.optString("password")) })
            }

            // ---- sync ----
            post("/api/v1/sync/push") {
                val p = call.principal()
                val req = try { SyncContractJson.pushRequest(call.jsonBody(config.maxSyncBodyBytes)) } catch (e: JSONException) { throw badRequest("invalid push request: ${e.message}") }
                call.reply(200, SyncContractJson.toJson(blocking { sync.push(p.userId, req) }))
            }
            get("/api/v1/sync/changes") {
                val p = call.principal()
                call.reply(200, blocking { sync.changes(p.userId, call.longQ("since") ?: 0, call.intQ("limit", 50)) })
            }

            get("/api/v1/sync/documents") {
                val p = call.principal()
                call.reply(200, blocking { docs.changes(p.userId, call.longQ("since") ?: 0, call.intQ("limit", 50)) })
            }

            // ---- activities ----
            get("/api/v1/activities") {
                val p = call.principal()
                call.reply(200, blocking { sync.list(p.userId, call.intQ("limit", 25), call.q("cursor"), call.q("type"), call.longQ("from"), call.longQ("to"), call.q("q")) })
            }
            post("/api/v1/activities") {
                val p = call.principal(); val act = call.jsonBody(config.maxSyncBodyBytes)
                val device = act.optString("deviceId")
                val req = try {
                    SyncContractJson.pushRequest(JSONObject().put("schemaVersion", 1).put("deviceId", device).put("changes", org.json.JSONArray().put(
                        JSONObject().put("id", act.optString("id")).put("deviceId", device).put("baseVersion", 0).put("version", 1).put("activity", act))))
                } catch (e: JSONException) { throw badRequest("invalid activity: ${e.message}") }
                val r = blocking { sync.push(p.userId, req) }.results.single()
                val status = when (r.status.name) { "ACCEPTED" -> 201; "DUPLICATE" -> 200; else -> 422 }
                call.reply(status, SyncContractJson.toJson(com.recoveredfitness.core.sync.PushResponse(results = listOf(r))).getJSONArray("results").getJSONObject(0))
            }
            get("/api/v1/activities/{id}") {
                val p = call.principal()
                call.reply(200, blocking { sync.get(p.userId, call.parameters["id"].orEmpty(), call.q("includeStreams") != "false") })
            }
            patch("/api/v1/activities/{id}") {
                val p = call.principal(); val b = call.jsonBody(); val id = call.parameters["id"].orEmpty()
                val base = b.optInt("baseVersion", -1); if (base < 1) throw badRequest("baseVersion is required")
                val device = b.optString("deviceId").ifEmpty { throw badRequest("deviceId is required") }
                val (_, doc) = blocking { sync.currentVersion(p.userId, id) }
                if (b.has("name")) doc.put("name", if (b.isNull("name")) JSONObject.NULL else b.getString("name"))
                if (b.has("notes")) doc.put("notes", if (b.isNull("notes")) JSONObject.NULL else b.getString("notes"))
                doc.put("editedAtMillis", if (b.has("editedAtMillis")) b.getLong("editedAtMillis") else clockMillis()).put("deviceId", device)
                doc.remove("streams")
                val req = SyncContractJson.pushRequest(JSONObject().put("schemaVersion", 1).put("deviceId", device).put("changes", org.json.JSONArray().put(
                    JSONObject().put("id", id).put("deviceId", device).put("baseVersion", base).put("version", base + 1).put("activity", doc))))
                val r = blocking { sync.push(p.userId, req) }.results.single()
                call.reply(if (r.status.name == "REJECTED") 422 else 200, SyncContractJson.toJson(com.recoveredfitness.core.sync.PushResponse(results = listOf(r))).getJSONArray("results").getJSONObject(0))
            }
            delete("/api/v1/activities/{id}") {
                val p = call.principal(); val id = call.parameters["id"].orEmpty()
                val device = call.q("deviceId") ?: "rest-api"
                val (version, _) = blocking { sync.currentVersion(p.userId, id) }
                val req = SyncContractJson.pushRequest(JSONObject().put("schemaVersion", 1).put("deviceId", device).put("changes", org.json.JSONArray().put(
                    JSONObject().put("id", id).put("deviceId", device).put("baseVersion", version).put("version", version + 1).put("deleted", true).put("deletedAtMillis", clockMillis()))))
                val r = blocking { sync.push(p.userId, req) }.results.single()
                call.reply(200, SyncContractJson.toJson(com.recoveredfitness.core.sync.PushResponse(results = listOf(r))).getJSONArray("results").getJSONObject(0))
            }

            // ---- profile ----
            get("/api/v1/profile") { val p = call.principal(); call.reply(200, blocking { docs.getProfile(p.userId) }) }
            put("/api/v1/profile") { val p = call.principal(); val b = call.jsonBody(); call.reply(200, blocking { docs.putProfile(p.userId, b) }) }

            // ---- goals, workouts, plans ----
            for ((path, kind) in DocumentService.KINDS) {
                get("/api/v1/$path") {
                    val p = call.principal()
                    call.reply(200, blocking { docs.list(p.userId, kind, call.intQ("limit", 25), call.q("cursor"), call.q("q"), call.longQ("updatedSince")) })
                }
                post("/api/v1/$path") { val p = call.principal(); val b = call.jsonBody(); call.reply(201, blocking { docs.create(p.userId, kind, b) }) }
                get("/api/v1/$path/{id}") { val p = call.principal(); val id = uuid(call.parameters["id"]); call.reply(200, blocking { docs.get(p.userId, kind, id) }) }
                put("/api/v1/$path/{id}") { val p = call.principal(); val id = uuid(call.parameters["id"]); val b = call.jsonBody(); call.reply(200, blocking { docs.update(p.userId, kind, id, b) }) }
                delete("/api/v1/$path/{id}") { val p = call.principal(); val id = uuid(call.parameters["id"]); blocking { docs.delete(p.userId, kind, id) }; call.reply(200, JSONObject().put("deleted", true)) }
            }
        }
    }

    private fun clockMillis() = clock.millis()
}

private val UserKey = io.ktor.util.AttributeKey<String>("userId")
