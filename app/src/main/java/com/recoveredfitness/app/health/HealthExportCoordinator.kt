package com.recoveredfitness.app.health

import com.recoveredfitness.app.data.IntegrationExportStore

sealed interface HealthExportOutcome {
    object AlreadyExported : HealthExportOutcome
    object InProgress : HealthExportOutcome
    object Exported : HealthExportOutcome
    data class Failed(val message: String) : HealthExportOutcome
}

/**
 * Prevents duplicate Health Connect exports. A second request is refused while one is running or after one succeeded.
 * The export is also idempotent at the provider because the activity id is the client record id; whether the provider
 * honors that needs a device.
 */
class HealthExportCoordinator(private val store: IntegrationExportStore, private val target: String = "health_connect") {
    private val inFlight = HashSet<String>()

    suspend fun exportOnce(activityId: String, exporter: suspend () -> Result<Unit>): HealthExportOutcome {
        synchronized(inFlight) {
            if (store.alreadyExported(activityId, target)) return HealthExportOutcome.AlreadyExported
            if (!inFlight.add(activityId)) return HealthExportOutcome.InProgress
        }
        try {
            val result = exporter()
            if (result.isFailure) return HealthExportOutcome.Failed(result.exceptionOrNull()?.message ?: "Health Connect export failed")
            return try {
                store.markExported(activityId, target)
                HealthExportOutcome.Exported
            } catch (e: Exception) {
                HealthExportOutcome.Failed("exported but the marker could not be saved; a repeat is safe because the record id is stable: ${e.message}")
            }
        } finally {
            synchronized(inFlight) { inFlight.remove(activityId) }
        }
    }
}
