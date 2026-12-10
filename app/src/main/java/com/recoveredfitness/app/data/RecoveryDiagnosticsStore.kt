package com.recoveredfitness.app.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

data class RecoveryDiagnostic(val id: Long, val atMillis: Long, val source: String, val sessionId: String?, val detail: String)

/** Durable record of recovery problems, so corrupt state is never indistinguishable from "nothing to recover". */
class RecoveryDiagnosticsStore(private val database: RecoveredFitnessDatabase) {
    fun record(source: String, sessionId: String?, detail: String, payload: String? = null, nowMillis: Long = System.currentTimeMillis()) =
        insert(database.writableDatabase, nowMillis, source, sessionId, detail, payload)

    fun list(): List<RecoveryDiagnostic> {
        val out = mutableListOf<RecoveryDiagnostic>()
        database.readableDatabase.rawQuery("SELECT id,at,source,session_id,detail FROM recovery_diagnostics ORDER BY id", null).use { c ->
            while (c.moveToNext()) out += RecoveryDiagnostic(c.getLong(0), c.getLong(1), c.getString(2), if (c.isNull(3)) null else c.getString(3), c.getString(4))
        }
        return out
    }

    companion object {
        fun insert(db: SQLiteDatabase, nowMillis: Long, source: String, sessionId: String?, detail: String, payload: String?) {
            db.insertOrThrow("recovery_diagnostics", null, ContentValues().apply {
                put("at", nowMillis); put("source", source); put("session_id", sessionId); put("detail", detail); put("payload", payload)
            })
        }
    }
}
