package com.recoveredfitness.backend

import org.json.JSONObject

class ApiException(val status: Int, val code: String, message: String, val retryAfterSeconds: Long? = null) : RuntimeException(message)

fun badRequest(message: String) = ApiException(400, "bad_request", message)
fun notFound(message: String = "not found") = ApiException(404, "not_found", message)
fun unauthorized(message: String = "authentication required") = ApiException(401, "unauthorized", message)

fun errorJson(code: String, message: String): JSONObject = JSONObject().put("error", JSONObject().put("code", code).put("message", message))
