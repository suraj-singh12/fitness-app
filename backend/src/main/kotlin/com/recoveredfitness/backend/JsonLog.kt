package com.recoveredfitness.backend

import java.time.Instant
import org.json.JSONObject

/** One JSON object per line on stdout. Callers pass only non-sensitive fields; there is no free-form request logging. */
object JsonLog {
    private val uuid = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    fun template(path: String): String = path.replace(uuid, ":id")
    fun info(event: String, vararg fields: Pair<String, Any?>) = log("INFO", event, fields)
    fun error(event: String, vararg fields: Pair<String, Any?>) = log("ERROR", event, fields)
    private fun log(level: String, event: String, fields: Array<out Pair<String, Any?>>) {
        val o = JSONObject().put("ts", Instant.now().toString()).put("level", level).put("event", event)
        fields.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        println(o)
    }
}
