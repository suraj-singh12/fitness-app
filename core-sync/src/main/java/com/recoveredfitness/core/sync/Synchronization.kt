package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.RecordedActivity

interface Clock { fun nowMillis(): Long }

interface ActivitySyncService {
    fun upload(activity: RecordedActivity): SyncResult
}

sealed interface SyncResult {
    data class Accepted(val remoteId: String) : SyncResult
    data class Rejected(val reason: String, val retryable: Boolean) : SyncResult
    object Offline : SyncResult
}

enum class UploadStatus { PENDING, UPLOADING, RETRY_WAIT, UPLOADED, FAILED }

data class UploadTask(
    val activity: RecordedActivity,
    val status: UploadStatus = UploadStatus.PENDING,
    val attemptCount: Int = 0,
    val nextAttemptAtMillis: Long = 0,
    val remoteId: String? = null,
    val lastError: String? = null
)

class UploadQueue(private val service: ActivitySyncService, private val clock: Clock, private val maxAttempts: Int = 5) {
    private val tasks = ArrayDeque<UploadTask>()
    val pendingCount: Int get() = tasks.count { it.status != UploadStatus.UPLOADED && it.status != UploadStatus.FAILED }

    fun enqueue(activity: RecordedActivity) { tasks.addLast(UploadTask(activity)) }

    fun processNext(): UploadTask? {
        if (tasks.isEmpty()) return null
        val original = tasks.removeFirst()
        if (original.nextAttemptAtMillis > clock.nowMillis()) {
            tasks.addLast(original.copy(status = UploadStatus.RETRY_WAIT)); return original.copy(status = UploadStatus.RETRY_WAIT)
        }
        return when (val result = service.upload(original.activity)) {
            is SyncResult.Accepted -> original.copy(status = UploadStatus.UPLOADED, remoteId = result.remoteId, lastError = null)
            SyncResult.Offline -> retry(original, "offline")
            is SyncResult.Rejected -> if (result.retryable) retry(original, result.reason) else original.copy(status = UploadStatus.FAILED, lastError = result.reason)
        }.also { updated ->
            if (updated.status != UploadStatus.UPLOADED && updated.status != UploadStatus.FAILED) tasks.addLast(updated)
        }
    }

    private fun retry(task: UploadTask, error: String): UploadTask {
        val attempts = task.attemptCount + 1
        return if (attempts >= maxAttempts) task.copy(status = UploadStatus.FAILED, attemptCount = attempts, lastError = error)
        else task.copy(status = UploadStatus.RETRY_WAIT, attemptCount = attempts, nextAttemptAtMillis = clock.nowMillis() + backoffMillis(attempts), lastError = error)
    }

    fun backoffMillis(attempt: Int): Long = (1L shl (attempt - 1).coerceAtMost(5)) * 30_000L
}
