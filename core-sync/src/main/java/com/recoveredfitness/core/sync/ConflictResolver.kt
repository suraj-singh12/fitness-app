package com.recoveredfitness.core.sync

/** What the server currently stores for an entity, as seen by the resolver. */
data class ServerEntityState(val version: Int, val deleted: Boolean, val contentHash: String, val metadata: MetadataDto, val training: ActivityTrainingDto? = null)

sealed interface Resolution {
    /** First upload (or tombstone for an id the server never saw). New version is 1. */
    object Create : Resolution
    /** The same change was already applied; respond with current state and do not bump the version. */
    object Duplicate : Resolution
    /** Apply the client's metadata. [conflict] is non-null when it overwrote a concurrent server edit. */
    data class ApplyMetadata(val newVersion: Int, val conflict: ConflictDto?, val training: ActivityTrainingDto? = null) : Resolution
    /** Keep the server's metadata, the client lost a last-writer-wins comparison. The conflict is returned to the client. */
    data class KeepServer(val conflict: ConflictDto) : Resolution
    data class ApplyDelete(val newVersion: Int, val concurrentEdit: Boolean) : Resolution
    data class Reject(val reason: String) : Resolution
}

/**
 * Pure server-side decision logic, shared with tests and clients (ADR 0008).
 * Metadata (name, notes) is last-writer-wins on (editedAtMillis, deviceId) and the loser is always reported.
 * Immutable content is guarded by contentHash. Deletion is a tombstone and is terminal for the id.
 */
object ConflictResolver {
    fun resolve(server: ServerEntityState?, change: ChangeDto): Resolution {
        if (change.deleted) {
            return when {
                server == null -> Resolution.Create
                server.deleted -> Resolution.Duplicate
                change.baseVersion > server.version -> Resolution.Reject("baseVersion ${change.baseVersion} is newer than server version ${server.version}")
                else -> Resolution.ApplyDelete(server.version + 1, concurrentEdit = change.baseVersion < server.version)
            }
        }
        val activity = change.activity ?: return Resolution.Reject("change without activity payload")
        if (activity.id != change.id) return Resolution.Reject("payload id differs from change id")
        if (server == null) {
            return when {
                change.baseVersion != 0 || change.version != 1 -> Resolution.Reject("creation must use baseVersion 0 and version 1")
                activity.streams == null -> Resolution.Reject("creation must include streams")
                activity.contentHash != SyncContractJson.contentHash(activity) -> Resolution.Reject("contentHash does not match payload")
                else -> Resolution.Create
            }
        }
        if (server.deleted) return Resolution.Reject("activity was deleted; tombstones are terminal")
        if (activity.contentHash != server.contentHash) return Resolution.Reject("immutable content differs from stored activity")
        if (change.baseVersion == 0) return Resolution.Duplicate
        if (change.baseVersion > server.version) return Resolution.Reject("baseVersion ${change.baseVersion} is newer than server version ${server.version}")
        val client = MetadataDto(activity.name, activity.notes, activity.editedAtMillis, change.deviceId)
        val training = activity.training?.copy(laps = server.training?.laps ?: activity.training.laps) ?: server.training
        if (client.name == server.metadata.name && client.notes == server.metadata.notes && training == server.training) return Resolution.Duplicate
        if (change.baseVersion == server.version) return Resolution.ApplyMetadata(server.version + 1, null, training)
        val byTime = client.editedAtMillis.compareTo(server.metadata.editedAtMillis)
        val clientWins = if (byTime != 0) byTime > 0 else client.deviceId > server.metadata.deviceId
        val winner = if (clientWins) ConflictWinner.CLIENT else ConflictWinner.SERVER
        val conflict = ConflictDto(winner, server.metadata, client)
        return if (clientWins) Resolution.ApplyMetadata(server.version + 1, conflict, training) else Resolution.KeepServer(conflict)
    }
}
