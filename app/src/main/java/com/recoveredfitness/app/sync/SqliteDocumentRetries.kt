package com.recoveredfitness.app.sync

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.core.sync.DocumentRetries
import com.recoveredfitness.core.sync.DocumentRetry
import com.recoveredfitness.core.sync.LocalDoc
import java.security.MessageDigest
import org.json.JSONArray

/** Retry state belongs to the exact pending revision of a document under one account and server. */
class SqliteDocumentRetries(private val database: RecoveredFitnessDatabase, private val owner: String) : DocumentRetries {
    override fun get(document: LocalDoc): DocumentRetry? = database.readableDatabase.rawQuery(
        "SELECT attempts, due_at, reason, failed FROM document_retries WHERE owner=? AND kind=? AND id=? AND fingerprint=?",
        arrayOf(owner, document.kind, document.id, fingerprint(document))
    ).use { cursor ->
        if (cursor.moveToFirst()) DocumentRetry(cursor.getInt(0), cursor.getLong(1), cursor.getString(2), cursor.getInt(3) == 1)
        else null
    }

    override fun save(document: LocalDoc, state: DocumentRetry) {
        val values = ContentValues().apply {
            put("owner", owner)
            put("kind", document.kind)
            put("id", document.id)
            put("fingerprint", fingerprint(document))
            put("attempts", state.attempts)
            put("due_at", state.nextAttemptAtMillis)
            put("reason", state.reason)
            put("failed", if (state.failed) 1 else 0)
        }
        check(database.writableDatabase.insertWithOnConflict("document_retries", null, values, SQLiteDatabase.CONFLICT_REPLACE) >= 0)
    }

    override fun clear(document: LocalDoc) {
        database.writableDatabase.delete("document_retries", "owner=? AND kind=? AND id=?", arrayOf(owner, document.kind, document.id))
    }

    fun failures(pending: List<LocalDoc>): List<Pair<LocalDoc, DocumentRetry>> =
        pending.mapNotNull { doc -> get(doc)?.takeIf { it.failed }?.let { doc to it } }

    fun retryFailed(pending: List<LocalDoc>): Int {
        val failures = failures(pending)
        failures.forEach { (doc, _) -> clear(doc) }
        return failures.size
    }

    private fun fingerprint(doc: LocalDoc): String {
        val payload = JSONArray().put(doc.name).put(doc.data).put(doc.version).put(doc.deleted).toString()
        return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
