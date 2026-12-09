package com.recoveredfitness.backend

import java.sql.Connection
import java.time.Clock
import java.time.OffsetDateTime

/** Moves old deletions to minimal feed records and removes inactive credentials in bounded transactions. */
internal class BackendMaintenance(private val db: Db, private val clock: Clock) {
    data class Counts(val activities: Int, val documents: Int, val sessions: Int)

    fun runBatch(limit: Int = 1_000): Counts {
        require(limit in 1..10_000)
        val now = OffsetDateTime.now(clock)
        val before = now.minusDays(30)
        return db.tx { connection ->
            val locked = connection.createStatement().use { statement ->
                statement.executeQuery("SELECT pg_try_advisory_xact_lock(721882016)").use { it.next(); it.getBoolean(1) }
            }
            if (!locked) return@tx Counts(0, 0, 0)
            val activities = connection.before(
                """WITH work AS (
                       SELECT user_id,id FROM activities WHERE deleted AND updated_at < ?
                       ORDER BY updated_at LIMIT ? FOR UPDATE SKIP LOCKED
                   ), removed AS (
                       DELETE FROM activities a USING work w WHERE a.user_id=w.user_id AND a.id=w.id
                       RETURNING a.user_id,a.id,a.version,a.revision,a.deleted_at_millis
                   ) INSERT INTO activity_deletions SELECT * FROM removed""", before, limit)
            val documents = connection.before(
                """WITH work AS (
                       SELECT user_id,kind,id FROM user_documents WHERE deleted AND updated_at < ?
                       ORDER BY updated_at LIMIT ? FOR UPDATE SKIP LOCKED
                   ), removed AS (
                       DELETE FROM user_documents d USING work w WHERE d.user_id=w.user_id AND d.kind=w.kind AND d.id=w.id
                       RETURNING d.user_id,d.kind,d.id,d.version,d.revision,d.updated_at
                   ) INSERT INTO document_deletions SELECT * FROM removed""", before, limit)
            val sessions = connection.prepareStatement(
                """WITH work AS (
                       SELECT id FROM sessions WHERE revoked_at < ? OR (refresh_expires_at <= ? AND access_expires_at <= ?)
                       LIMIT ? FOR UPDATE SKIP LOCKED
                   ) DELETE FROM sessions s USING work w WHERE s.id=w.id"""
            ).use {
                it.setObject(1, now.minusDays(1))
                it.setObject(2, now)
                it.setObject(3, now)
                it.setInt(4, limit)
                it.executeUpdate()
            }
            Counts(activities, documents, sessions)
        }
    }

    private fun Connection.before(sql: String, before: OffsetDateTime, limit: Int) = prepareStatement(sql).use {
        it.setObject(1, before)
        it.setInt(2, limit)
        it.executeUpdate()
    }
}
