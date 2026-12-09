package com.recoveredfitness.app.backup

import com.recoveredfitness.app.data.AthleteProfileStore
import com.recoveredfitness.app.data.GoalStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.TrainingJson
import com.recoveredfitness.app.sync.AppDocumentStore
import com.recoveredfitness.core.export.BackupTrainingDocument
import com.recoveredfitness.core.sync.DocKinds
import org.json.JSONObject

internal class TrainingDocumentBackup(private val database: RecoveredFitnessDatabase) {
    fun collect(activeOwner: String): List<BackupTrainingDocument> =
        owners(activeOwner).flatMap { owner -> snapshot(owner) }

    private fun snapshot(owner: String): List<BackupTrainingDocument> = buildList {
        database.readableDatabase.rawQuery(
            "SELECT kind,id,name,data FROM training_docs WHERE owner=? AND deleted=0 ORDER BY kind,id", arrayOf(owner)
        ).use { cursor ->
            while (cursor.moveToNext()) add(BackupTrainingDocument(owner, cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
        }
        GoalStore(database) { owner }.weeklyDistanceGoal()?.let {
            add(BackupTrainingDocument(owner, DocKinds.GOAL, AppDocumentStore.GOAL_ID, AppDocumentStore.GOAL_NAME, AppDocumentStore.goalJson(it.targetValue)))
        }
        val profiles = AthleteProfileStore(database, owner = { owner })
        if (profiles.syncState() != null) {
            add(BackupTrainingDocument(owner, DocKinds.PROFILE, AppDocumentStore.PROFILE_ID, "Profile", AppDocumentStore.profileJson(profiles.load())))
        }
    }

    fun restore(documents: List<BackupTrainingDocument>, activeOwner: String): Int {
        return owners(activeOwner).sumOf { owner ->
            restoreOwner(documents.filter { it.owner == owner }, owner)
        }
    }

    private fun restoreOwner(documents: List<BackupTrainingDocument>, owner: String): Int {
        val store = AppDocumentStore(database) { owner }
        val existing = snapshot(owner).associateBy { it.kind to it.id }
        val unresolved = mutableSetOf<String>()
        var restored = 0
        for (doc in documents.sortedBy { it.kind == DocKinds.PLAN }) {
            val prior = existing[doc.kind to doc.id]
            if (store.version(doc.kind, doc.id) != null) {
                if (doc.kind == DocKinds.WORKOUT && (prior == null || prior.data != doc.data || prior.name != doc.name)) unresolved += doc.id
                continue
            }
            if (doc.kind == DocKinds.PLAN) {
                val plan = runCatching { TrainingJson.plan(doc.id, doc.name, JSONObject(doc.data)) }.getOrNull() ?: continue
                if (plan.entries.any { it.workoutId in unresolved }) continue
            }
            if (store.applyRemote(doc.kind, doc.id, doc.name, doc.data, version = 0)) restored++
            else if (doc.kind == DocKinds.WORKOUT) unresolved += doc.id
        }
        return restored
    }

    private fun owners(activeOwner: String): List<String> =
        if (activeOwner.isEmpty()) listOf("") else listOf("", activeOwner)
}
