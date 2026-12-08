package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.ActivityDto
import com.recoveredfitness.core.sync.ChangeDto
import com.recoveredfitness.core.sync.PauseDto
import com.recoveredfitness.core.sync.ProvenanceDto
import com.recoveredfitness.core.sync.PushRequest
import com.recoveredfitness.core.sync.SegmentDto
import com.recoveredfitness.core.sync.StreamDto
import com.recoveredfitness.core.sync.StreamKind
import com.recoveredfitness.core.sync.SummaryDto
import com.recoveredfitness.core.sync.SyncContractJson
import com.recoveredfitness.core.sync.TimingDto
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.util.UUID
import org.json.JSONObject

/** Requires a real PostgreSQL. See docs/operations/backend-development.md and scripts/test-postgres.sh. */
object Pg {
    val url: String = System.getenv("BACKEND_TEST_PG_URL").orEmpty()
    val user: String = System.getenv("BACKEND_TEST_PG_USER").orEmpty()
    val password: String = System.getenv("BACKEND_TEST_PG_PASSWORD").orEmpty()
    val bin: String = System.getenv("BACKEND_TEST_PG_BIN").orEmpty()

    private val clientTools = listOf("pg_dump", "pg_restore", "psql", "createdb")

    /**
     * Finds a directory holding the PostgreSQL client tools, in this order: BACKEND_TEST_PG_BIN, the directory of
     * PG_DUMP (a path to a pg_dump executable), then every PATH entry. Returns null with the reasons when none qualifies.
     * scripts/fetch-postgres-tools.sh downloads a pinned, checksum-verified bundle whose bin directory can be used for either variable.
     */
    fun clientToolDir(): Pair<File?, List<String>> {
        val tried = mutableListOf<String>()
        val candidates = buildList {
            if (bin.isNotEmpty()) add("BACKEND_TEST_PG_BIN" to File(bin))
            System.getenv("PG_DUMP")?.takeIf { it.isNotEmpty() }?.let { add("PG_DUMP" to File(it).absoluteFile.parentFile) }
            System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotEmpty() }.forEach { add("PATH" to File(it)) }
        }
        for ((source, dir) in candidates) {
            val missing = clientTools.filterNot { File(dir, it).canExecute() }
            if (missing.isEmpty()) return dir to tried
            tried += "$source $dir lacks ${missing.joinToString()}"
        }
        val pathCount = candidates.count { it.first == "PATH" }
        return null to tried.filterNot { it.startsWith("PATH ") } + "PATH ($pathCount entries) has none of ${clientTools.joinToString()}"
    }

    fun require() {
        check(url.isNotEmpty()) { "BACKEND_TEST_PG_URL is not set. Start PostgreSQL with scripts/test-postgres.sh or point the variables at any PostgreSQL 14+ instance; tests never fall back to another database engine." }
    }

    /** Creates an empty database and returns its JDBC URL. Databases are left for the instance to be thrown away. */
    fun freshDatabase(): String {
        require()
        val name = "t_" + UUID.randomUUID().toString().replace("-", "")
        DriverManager.getConnection(url, user, password).use { c -> c.createStatement().use { it.execute("CREATE DATABASE $name") } }
        return url.substringBeforeLast('/') + "/" + name
    }

    fun config(jdbcUrl: String, tweak: (AppConfig) -> AppConfig = { it }) = tweak(AppConfig(host = "127.0.0.1", port = 0, jdbcUrl = jdbcUrl, dbUser = user, dbPassword = password,
        bcryptCost = 4, authRateLimitPerMinute = 1000, apiRateLimitPerMinute = 100000, dbPoolSize = 4))
}

class Resp(val status: Int, val text: String, val headers: Map<String, List<String>>) {
    val json: JSONObject get() = JSONObject(text)
}

class Client(private val base: String) {
    private val http = HttpClient.newHttpClient()
    fun call(method: String, path: String, body: String? = null, token: String? = null): Resp {
        val b = HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/json")
        token?.let { b.header("Authorization", "Bearer $it") }
        b.method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
        val r = http.send(b.build(), HttpResponse.BodyHandlers.ofString())
        return Resp(r.statusCode(), r.body(), r.headers().map())
    }
    fun get(path: String, token: String? = null) = call("GET", path, null, token)
    fun post(path: String, body: JSONObject, token: String? = null) = call("POST", path, body.toString(), token)
    fun put(path: String, body: JSONObject, token: String? = null) = call("PUT", path, body.toString(), token)
    fun patch(path: String, body: JSONObject, token: String? = null) = call("PATCH", path, body.toString(), token)
    fun delete(path: String, token: String? = null, body: JSONObject? = null) = call("DELETE", path, body?.toString(), token)
}

class Account(val email: String, val password: String, val userId: String, var access: String, var refresh: String, val sessionId: String)

fun Client.register(email: String, password: String = "correct horse battery"): Account {
    val r = post("/api/v1/auth/register", JSONObject().put("email", email).put("password", password))
    check(r.status == 201) { "register failed ${r.status} ${r.text}" }
    return login(email, password)
}

fun Client.login(email: String, password: String = "correct horse battery", label: String? = null): Account {
    val r = post("/api/v1/auth/login", JSONObject().put("email", email).put("password", password).putOpt("deviceLabel", label))
    check(r.status == 200) { "login failed ${r.status} ${r.text}" }
    val j = r.json
    return Account(email, password, j.getString("userId"), j.getString("accessToken"), j.getString("refreshToken"), j.getString("sessionId"))
}

object Fixtures {
    fun activity(id: String = UUID.randomUUID().toString(), device: String = "phone-1", start: Long = 1_700_000_000_000, name: String? = "Morning run", withStreams: Boolean = true, editedAt: Long = start + 100_000): ActivityDto {
        val t = listOf(start, start + 1000, start + 2000)
        val streams = listOf(
            StreamDto(StreamKind.LATITUDE, t, listOf(47.0, 47.00003, 47.00006), "gps:fused"),
            StreamDto(StreamKind.HEART_RATE, t, listOf(121.0, null, 124.0), "ble:chest-strap"))
        val a = ActivityDto(id, device, "RUN", start, start + 2000, 3600, name, null, editedAt, "", SummaryDto(2000, 2000, 2000, 6.7, 0.0, 0.0),
            TimingDto(listOf(SegmentDto(0, start, start + 2000, 2000)), listOf(PauseDto(0, "MANUAL", start + 500, start + 700, 200))), ProvenanceDto("activity-calc/2", mapOf("activityType" to "RUN"), "hash-in"), streams)
        return a.copy(contentHash = SyncContractJson.contentHash(a))
    }
    fun create(a: ActivityDto) = ChangeDto(a.id, a.deviceId, 0, 1, activity = a)
    fun edit(a: ActivityDto, base: Int, device: String, name: String, editedAt: Long) =
        ChangeDto(a.id, device, base, base + 1, activity = a.copy(streams = null, deviceId = device, name = name, editedAtMillis = editedAt))
    fun delete(id: String, base: Int, device: String = "phone-1") = ChangeDto(id, device, base, base + 1, deleted = true, deletedAtMillis = 1_700_000_900_000)
    fun push(device: String, vararg c: ChangeDto) = SyncContractJson.toJson(PushRequest(deviceId = device, changes = c.toList()))
}
