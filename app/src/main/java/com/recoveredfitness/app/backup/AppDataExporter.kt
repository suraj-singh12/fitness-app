package com.recoveredfitness.app.backup

import com.recoveredfitness.app.data.ActivityStore
import com.recoveredfitness.app.data.RecoveredFitnessDatabase
import com.recoveredfitness.app.data.RouteStore
import com.recoveredfitness.app.data.SensorSampleStore
import com.recoveredfitness.core.export.BackupCrypto
import com.recoveredfitness.core.export.ExportedActivity
import com.recoveredfitness.core.export.FullExport
import com.recoveredfitness.core.export.FullExportData
import java.io.InputStream
import java.io.OutputStream

data class RestoreReport(val activitiesRestored: Int, val activitiesAlreadyPresent: Int, val routesRestored: Int, val routesAlreadyPresent: Int,
                         val documentsRestored: Int = 0, val documentsSkipped: Int = 0)

/**
 * Reads everything the user owns from the app database into the portable export, and restores it again (docs/interoperability/full-export.md).
 * Restore never overwrites: an activity or route whose id already exists is left untouched, because original observations are immutable.
 */
class AppDataExporter(private val database: RecoveredFitnessDatabase, private val owner: () -> String = { "" }, private val nowMillis: () -> Long = System::currentTimeMillis) {
    private val activities = ActivityStore(database)
    private val sensors = SensorSampleStore(database)
    private val routes = RouteStore(database)

    fun collect(): FullExportData {
        val exported = activities.listActivities().sortedBy { it.startedAtMillis }.mapNotNull { s ->
            activities.loadActivity(s.id)?.let { ExportedActivity(it, sensors.samplesFor(s.id)) }
        }
        val allRoutes = routes.listRoutes().mapNotNull { routes.loadRoute(it.first) }.sortedBy { it.id }
        return FullExportData(nowMillis(), exported, allRoutes)
    }

    fun restore(data: FullExportData): RestoreReport = restore(data, owner())

    private fun restore(data: FullExportData, activeOwner: String): RestoreReport {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            val report = restoreContents(data, activeOwner)
            db.setTransactionSuccessful()
            return report
        } finally { db.endTransaction() }
    }

    private fun restoreContents(data: FullExportData, activeOwner: String): RestoreReport {
        var restored = 0; var present = 0; var routesRestored = 0; var routesPresent = 0
        data.activities.forEach { if (activities.saveActivityWithSensors(it.activity, it.sensorSamples)) restored++ else present++ }
        data.routes.forEach { if (routes.loadRoute(it.id) == null) { routes.saveRoute(it); routesRestored++ } else routesPresent++ }
        val documents = TrainingDocumentBackup(database).restore(data.trainingDocuments, activeOwner)
        return RestoreReport(restored, present, routesRestored, routesPresent, documents, data.trainingDocuments.size - documents)
    }

    /** Plain machine-readable export (unencrypted, written only on explicit user request). */
    fun writeExport(out: OutputStream) { out.write(FullExport.write(collect()).toByteArray(Charsets.UTF_8)) }

    fun writeBackup(out: OutputStream, passphrase: CharArray, iterations: Int = BackupCrypto.DEFAULT_ITERATIONS, activeOwner: String = owner()) {
        val db = database.writableDatabase
        db.beginTransactionNonExclusive()
        val training = try {
            TrainingDocumentBackup(database).collect(activeOwner).also { db.setTransactionSuccessful() }
        } finally { db.endTransaction() }
        out.write(BackupCrypto.backup(collect().copy(trainingDocuments = training), passphrase, iterations))
    }

    /** Reads at most [limitBytes] and restores. Throws [com.recoveredfitness.core.export.BackupException] for a wrong passphrase or damaged file. */
    fun restoreBackup(input: InputStream, passphrase: CharArray, limitBytes: Long = 300L * 1024 * 1024, activeOwner: String = owner()): RestoreReport {
        val bytes = com.recoveredfitness.core.export.BoundedInputStream(input, limitBytes).readBytes()
        return restore(BackupCrypto.restore(bytes, passphrase), activeOwner)
    }
}
