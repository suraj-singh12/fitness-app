package com.recoveredfitness.app.recording

import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain JVM tests of the single persistence thread: order, bounded backlog, failure isolation, shutdown. */
class RecordingWorkerTest {
    @Test
    fun `tasks run on one thread that is not the caller, in submission order`() {
        val worker = RecordingWorker()
        val threads = CopyOnWriteArrayList<Thread>()
        val order = CopyOnWriteArrayList<Int>()
        for (i in 0 until 200) assertTrue(if (i % 3 == 0) worker.command { threads += Thread.currentThread(); order += i } else worker.sample { threads += Thread.currentThread(); order += i })
        assertTrue(worker.awaitIdle())
        assertEquals((0 until 200).toList(), order.toList())
        assertEquals(1, threads.distinct().size)
        assertNotSame(Thread.currentThread(), threads.first())
        assertEquals("recording-persistence", threads.first().name)
    }

    @Test
    fun `order is kept when many threads submit concurrently and each producer's tasks stay in sequence`() {
        val worker = RecordingWorker(maxPendingSamples = 100_000)
        val seen = CopyOnWriteArrayList<Pair<Int, Int>>()
        val producers = (0 until 8).map { p -> Thread { for (i in 0 until 500) worker.sample { seen += p to i } } }
        producers.forEach { it.start() }; producers.forEach { it.join() }
        assertTrue(worker.awaitIdle())
        assertEquals(4000, seen.size)
        for (p in 0 until 8) assertEquals((0 until 500).toList(), seen.filter { it.first == p }.map { it.second })
    }

    @Test
    fun `sample backlog is bounded and commands are never refused`() {
        val worker = RecordingWorker(maxPendingSamples = 3)
        val gate = CountDownLatch(1)
        val ran = CopyOnWriteArrayList<String>()
        assertTrue(worker.command { gate.await(5, TimeUnit.SECONDS) })
        assertTrue(worker.sample { ran += "s1" }); assertTrue(worker.sample { ran += "s2" }); assertTrue(worker.sample { ran += "s3" })
        assertFalse("fourth sample exceeds the bound", worker.sample { ran += "s4" })
        assertEquals(3, worker.pendingSampleCount)
        assertTrue("a stop must still be accepted when samples are full", worker.command { ran += "stop" })
        gate.countDown()
        assertTrue(worker.awaitIdle())
        assertEquals(listOf("s1", "s2", "s3", "stop"), ran.toList())
        assertEquals(0, worker.pendingSampleCount)
        assertTrue("capacity is released after draining", worker.sample { ran += "s5" })
    }

    @Test
    fun `a failing task is reported and does not stop later tasks`() {
        val failures = CopyOnWriteArrayList<Throwable>()
        val worker = RecordingWorker(onTaskFailure = { failures += it })
        val ran = CopyOnWriteArrayList<Int>()
        worker.command { error("disk full") }
        worker.sample { throw OutOfMemoryError("simulated") }
        worker.command { ran += 1 }
        assertTrue(worker.awaitIdle())
        assertEquals(listOf(1), ran.toList())
        assertEquals(2, failures.size)
        assertEquals(0, worker.pendingSampleCount)
    }

    @Test
    fun `shutdown finishes queued work then refuses new work`() {
        val worker = RecordingWorker()
        val ran = CopyOnWriteArrayList<Int>()
        worker.command { Thread.sleep(50); ran += 1 }
        worker.shutdown()
        assertFalse(worker.command { ran += 2 })
        assertFalse(worker.sample { ran += 3 })
        assertEquals(0, worker.pendingSampleCount)
        assertTrue(worker.awaitIdle())
        assertEquals(listOf(1), ran.toList())
    }

    @Test
    fun `call returns the result from the worker thread`() {
        val worker = RecordingWorker()
        val name = worker.call { Thread.currentThread().name }
        assertEquals("recording-persistence", name)
    }
}
