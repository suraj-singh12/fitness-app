package com.recoveredfitness.app.recording

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The single thread that owns every recording write: checkpoints, pause and resume rows, finalization, discard and recovery (OI-148).
 *
 * Guarantees:
 * - **Order.** One thread, FIFO queue. A sample enqueued before `stop` is in the saved activity; one enqueued after it is dropped by the
 *   controller because the recording is no longer active. Because the thread is the only caller of [RecordingController], its lock is uncontended.
 * - **Bounded use.** Commands (start, pause, resume, stop, discard) come from user actions and are never dropped. Location samples are
 *   limited to [maxPendingSamples] waiting entries. When storage is so slow that the limit is reached, [sample] returns false and the caller
 *   tells the user. A rejected sample is never persisted, so the saved track has a gap and never a reordered or partial row.
 * - **Failure isolation.** A task that throws is reported to [onTaskFailure] and the thread keeps serving the queue.
 * - **Shutdown.** [shutdown] lets queued work finish. Anything not run before the process dies is covered by the durable checkpoint and recovery.
 */
class RecordingWorker(
    private val maxPendingSamples: Int = DEFAULT_MAX_PENDING_SAMPLES,
    private val threadName: String = "recording-persistence",
    private val onTaskFailure: (Throwable) -> Unit = {}
) {
    private val pendingSamples = AtomicInteger()
    private val outstanding = AtomicInteger()
    private val idleLock = Object()
    @Volatile private var thread: Thread? = null

    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(), ThreadFactory { r ->
        Thread(r, threadName).apply { isDaemon = true; thread = this }
    })

    /** True when the caller is the persistence thread. Tests use it to assert where work ran. */
    fun isWorkerThread(): Boolean = Thread.currentThread() === thread

    val pendingSampleCount: Int get() = pendingSamples.get()

    /** Queues a state-changing task. Returns false only after [shutdown]. */
    fun command(task: () -> Unit): Boolean = submit(task, countsAsSample = false)

    /** Queues a location sample task. Returns false when the backlog is full or after [shutdown]. */
    fun sample(task: () -> Unit): Boolean {
        if (pendingSamples.incrementAndGet() > maxPendingSamples) { pendingSamples.decrementAndGet(); return false }
        val accepted = submit(task, countsAsSample = true)
        if (!accepted) pendingSamples.decrementAndGet()
        return accepted
    }

    private fun submit(task: () -> Unit, countsAsSample: Boolean): Boolean {
        outstanding.incrementAndGet()
        return try {
            executor.execute {
                try {
                    task()
                } catch (t: Throwable) {
                    runCatching { onTaskFailure(t) }
                } finally {
                    if (countsAsSample) pendingSamples.decrementAndGet()
                    if (outstanding.decrementAndGet() == 0) synchronized(idleLock) { idleLock.notifyAll() }
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            if (outstanding.decrementAndGet() == 0) synchronized(idleLock) { idleLock.notifyAll() }
            false
        }
    }

    /** Blocks until every task queued so far has run. For tests and for callers that are not on the main thread. */
    fun awaitIdle(timeoutMillis: Long = 10_000): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        synchronized(idleLock) {
            while (outstanding.get() > 0) {
                val left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                if (left <= 0) return false
                idleLock.wait(left)
            }
        }
        return true
    }

    /** Runs [task] on the persistence thread and waits for its result. Never call from the persistence thread itself. */
    fun <T> call(task: () -> T): T {
        check(!isWorkerThread()) { "call from the persistence thread would deadlock" }
        val latch = CountDownLatch(1)
        var result: Result<T>? = null
        check(command { result = runCatching(task); latch.countDown() }) { "worker is shut down" }
        latch.await()
        return result!!.getOrThrow()
    }

    fun shutdown() { executor.shutdown() }

    companion object {
        /** About ten minutes of one-per-second fixes. Only reached when a write stalls for that long. */
        const val DEFAULT_MAX_PENDING_SAMPLES = 600
    }
}
