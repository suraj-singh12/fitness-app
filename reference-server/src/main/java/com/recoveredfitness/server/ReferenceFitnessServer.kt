package com.recoveredfitness.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.json.JSONObject

/**
 * Locally runnable owner-controlled reference synchronization service.
 * It is deliberately small, non-production infrastructure for contract/integration testing.
 */
class ReferenceFitnessServer(port: Int = 0) {
    private class HttpError(val status: Int, message: String) : Exception(message)
    private data class User(val salt: ByteArray, val hash: ByteArray)
    private val users = ConcurrentHashMap<String, User>()
    private val tokens = ConcurrentHashMap<String, String>()
    private val activities = ConcurrentHashMap<String, Pair<String, JSONObject>>()
    private val random = SecureRandom()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
    val port: Int get() = server.address.port

    init {
        server.createContext("/api/v1/register") { ex -> handle(ex) { body ->
            val user = body.getString("userId"); val password = body.getString("password")
            val salt = ByteArray(16).also(random::nextBytes)
            users[user] = User(salt, hash(password, salt))
            JSONObject().put("registered", true)
        } }
        server.createContext("/api/v1/auth/token") { ex -> handle(ex) { body ->
            val user = body.getString("userId"); val password = body.getString("password")
            val record = users[user] ?: return@handle error(401, "invalid credentials")
            if (!MessageDigest.isEqual(record.hash, hash(password, record.salt))) return@handle error(401, "invalid credentials")
            val token = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            tokens[token] = user
            JSONObject().put("token", token).put("tokenType", "Bearer")
        } }
        server.createContext("/api/v1/activities") { ex -> authenticated(ex) { user, body ->
            when (ex.requestMethod) {
                "POST" -> {
                    val clientId = body.getString("clientActivityId")
                    val key = "$user:$clientId"
                    val existing = activities[key]
                    if (existing != null) {
                        if (existing.second.toString() == body.toString()) JSONObject().put("remoteId", key).put("idempotentReplay", true).put("activity", existing.second)
                        else error(409, "client activity id already exists with different content")
                    } else {
                        activities[key] = user to body
                        JSONObject().put("remoteId", key).put("idempotentReplay", false)
                    }
                }
                "GET" -> {
                    val result = JSONObject()
                    activities.filterKeys { it.startsWith("$user:") }.toSortedMap().forEach { (key, value) -> result.put(key, value.second) }
                    JSONObject().put("activities", result)
                }
                "DELETE" -> {
                    val suffix = ex.requestURI.path.removePrefix("/api/v1/activities/").takeIf { it != ex.requestURI.path }
                        ?: error(400, "activity remote id required")
                    val key = java.net.URLDecoder.decode(suffix, Charsets.UTF_8)
                    if (!key.startsWith("$user:") || activities.remove(key) == null) error(404, "activity not found")
                    else JSONObject().put("deleted", true)
                }
                else -> error(405, "method not allowed")
            }
        } }
    }

    fun start(): ReferenceFitnessServer { server.start(); return this }
    fun stop() = server.stop(0)

    private fun handle(ex: HttpExchange, block: (JSONObject) -> JSONObject) {
        try {
            val bodyText = ex.requestBody.readBytes().decodeToString()
            val body = if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
            respond(ex, 200, block(body).toString())
        } catch (e: HttpError) {
            respond(ex, e.status, JSONObject().put("error", e.message ?: "request failed").toString())
        } catch (e: Exception) {
            respond(ex, 400, JSONObject().put("error", e.message ?: "bad request").toString())
        }
    }

    private fun authenticated(ex: HttpExchange, block: (String, JSONObject) -> JSONObject) = handle(ex) { body ->
        val token = ex.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ") ?: return@handle error(401, "missing bearer token")
        val user = tokens[token] ?: return@handle error(401, "invalid bearer token")
        block(user, body)
    }

    private fun error(status: Int, message: String): Nothing = throw HttpError(status, message)
    private fun respond(ex: HttpExchange, status: Int, body: String) {
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
    }
    private fun hash(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded
}

fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toIntOrNull() ?: 8080
    ReferenceFitnessServer(port).start()
    println("Reference fitness server listening on http://127.0.0.1:$port")
}
