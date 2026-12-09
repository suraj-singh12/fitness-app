package com.recoveredfitness.app.sync

import android.database.sqlite.SQLiteDatabase
import com.recoveredfitness.app.data.RecoveredFitnessDatabase

/** Transfers live documents between namespaces without taking versions or tombstones across namespaces. */
class DocumentOwnership(private val database: RecoveredFitnessDatabase) {
    fun moveLocalInto(account: String): Int {
        require(account.isNotEmpty() && account != LEGACY_OWNER)
        return transfer(LOCAL_OWNER, account, dirty = true)
    }

    fun detach(account: String) {
        if (account.isEmpty()) return
        transfer(account, LOCAL_OWNER, dirty = false)
        // A collision leaves the retained copy private to its original account.
        write { db ->
            db.delete("training_docs", "owner=? AND deleted=1", arrayOf(account))
            tables.forEach { db.execSQL("UPDATE $it SET version=0, dirty=0 WHERE owner=?", arrayOf(account)) }
        }
    }

    fun purge(account: String) {
        if (account.isEmpty()) return
        write { db -> tables.forEach { db.delete(it, "owner=?", arrayOf(account)) } }
    }

    fun legacyCount(): Int = database.readableDatabase.let { db ->
        tables.sumOf { table ->
            val live = if (table == "training_docs") " AND deleted=0" else ""
            db.rawQuery("SELECT COUNT(*) FROM $table WHERE owner=?$live", arrayOf(LEGACY_OWNER)).use {
                it.moveToFirst()
                it.getInt(0)
            }
        }
    }

    fun recoverLegacyLocally(): Int = transfer(LEGACY_OWNER, LOCAL_OWNER, dirty = false)

    private fun transfer(from: String, to: String, dirty: Boolean): Int = write { db ->
        // Transfer workouts and plans together. A colliding workout ID could otherwise
        // silently make a transferred plan refer to a different workout.
        val trainingCollision = db.rawQuery(
            "SELECT 1 FROM training_docs src JOIN training_docs dest ON dest.kind=src.kind AND dest.id=src.id " +
                "WHERE src.owner=? AND dest.owner=? AND src.deleted=0 LIMIT 1",
            arrayOf(from, to)
        ).use { it.moveToFirst() }
        val training = if (trainingCollision) 0 else updateOwner(db, "training_docs", from, to, dirty, " AND deleted=0")
        training + updateOwner(db, "goals", from, to, dirty) + updateOwner(db, "athlete_profile", from, to, dirty)
    }

    private fun updateOwner(db: SQLiteDatabase, table: String, from: String, to: String, dirty: Boolean, filter: String = ""): Int =
        db.compileStatement("UPDATE OR IGNORE $table SET owner=?, version=0, dirty=? WHERE owner=?$filter").use {
            it.bindString(1, to)
            it.bindLong(2, if (dirty) 1 else 0)
            it.bindString(3, from)
            it.executeUpdateDelete()
        }

    private fun <T> write(block: (SQLiteDatabase) -> T): T {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val result = block(db)
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private companion object {
        const val LOCAL_OWNER = ""
        const val LEGACY_OWNER = "legacy"
        val tables = listOf("training_docs", "goals", "athlete_profile")
    }
}
