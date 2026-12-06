package com.recoveredfitness.core.sync

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RecordedActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadQueueTest {
    private val activity = RecordedActivity(ActivitySummary("a", ActivityType.RUN, 0, 1, ActivityMetrics(1,1,1.0,0.0,0.0,1.0,1.0,1.0), emptyList()), emptyList())

    @Test
    fun `accepted upload leaves queue`() {
        val queue = UploadQueue(object : ActivitySyncService { override fun upload(activity: RecordedActivity) = SyncResult.Accepted("remote") }, object : Clock { override fun nowMillis() = 0L })
        queue.enqueue(activity)
        val result = queue.processNext()
        assertEquals(UploadStatus.UPLOADED, result?.status)
        assertEquals(0, queue.pendingCount)
    }

    @Test
    fun `offline upload uses exponential retry backoff`() {
        var now = 0L
        val queue = UploadQueue(object : ActivitySyncService { override fun upload(activity: RecordedActivity) = SyncResult.Offline }, object : Clock { override fun nowMillis() = now })
        queue.enqueue(activity)
        val first = queue.processNext()
        assertEquals(UploadStatus.RETRY_WAIT, first?.status)
        assertEquals(30_000L, first?.nextAttemptAtMillis)
        assertEquals(1, queue.pendingCount)
    }
}

class ReferenceServerIntegrationTest {
    private val activity = RecordedActivity(ActivitySummary("a", ActivityType.RUN, 0, 1, ActivityMetrics(1,1,1.0,0.0,0.0,1.0,1.0,1.0), emptyList()), emptyList())

    @Test
    fun `reference server authenticates accepts uploads and deduplicates client activity ids`() {
        val server = com.recoveredfitness.server.ReferenceFitnessServer().start()
        try {
            val base = "http://127.0.0.1:${server.port}"
            val token = HttpActivitySyncService.authenticate(base, "local-test", "correct horse battery staple", register = true)
            org.junit.Assert.assertNotNull(token)
            val service = HttpActivitySyncService(base, token!!)
            val first = service.upload(activity)
            org.junit.Assert.assertTrue(first is SyncResult.Accepted)
            val second = service.upload(activity)
            org.junit.Assert.assertTrue(second is SyncResult.Accepted)
            org.junit.Assert.assertEquals((first as SyncResult.Accepted).remoteId, (second as SyncResult.Accepted).remoteId)
        } finally { server.stop() }
    }
}

class ReferenceServerConflictTest {
    @Test
    fun `same client id with changed content is rejected as conflict rather than silently deduplicated`() {
        val server = com.recoveredfitness.server.ReferenceFitnessServer().start()
        try {
            val base = "http://127.0.0.1:${server.port}"
            val token = HttpActivitySyncService.authenticate(base, "conflict-test", "password", register = true)!!
            val service = HttpActivitySyncService(base, token)
            val metrics = ActivityMetrics(1,1,1.0,0.0,0.0,1.0,1.0,1.0)
            val first = RecordedActivity(ActivitySummary("same-client-id", ActivityType.RUN, 0, 1, metrics, emptyList()), emptyList())
            val changed = first.copy(summary = first.summary.copy(notes = "changed"))
            org.junit.Assert.assertTrue(service.upload(first) is SyncResult.Accepted)
            val second = service.upload(changed)
            org.junit.Assert.assertTrue(second is SyncResult.Rejected)
            org.junit.Assert.assertFalse((second as SyncResult.Rejected).retryable)
        } finally { server.stop() }
    }
}
