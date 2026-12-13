package com.cmc.launcher.game.download.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray

class FileVerificationTest {
    @Test
    fun eachEntryIsCheckedOnceAndOrderIsPreserved() = runBlocking {
        val files = (0 until 10000).toList()
        val visits = AtomicIntegerArray(files.size)
        val active = AtomicInteger()
        val (reusable, pending) = partitionFiles(files, 4) { index ->
            assertTrue(active.incrementAndGet() <= 4)
            visits.incrementAndGet(index)
            active.decrementAndGet()
            index % 3 == 0
        }
        assertEquals(files.filter { it % 3 == 0 }, reusable)
        assertEquals(files.filterNot { it % 3 == 0 }, pending)
        assertTrue(files.all { visits.get(it) == 1 })
    }

    @Test
    fun emptyBatchDoesNotCheckAnyFiles() = runBlocking {
        val (reusable, pending) = partitionFiles(emptyList<String>(), 4) { error("unexpected check") }
        assertTrue(reusable.isEmpty())
        assertTrue(pending.isEmpty())
    }

    @Test
    fun failedWorkerCancelsSuspendedPeers() = runBlocking {
        val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
        val stopped = kotlinx.coroutines.CompletableDeferred<Unit>()
        val failure = runCatching {
            kotlinx.coroutines.withTimeout(10000) {
                forEachFileIndex(2, 2) { index ->
                    if (index == 0) {
                        ready.await()
                        throw BatchDownloadException("permanent failure")
                    }
                    try {
                        ready.complete(Unit)
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                }
            }
        }.exceptionOrNull()
        assertTrue(failure is BatchDownloadException)
        assertTrue(stopped.isCompleted)
    }

    @Test(expected = CancellationException::class)
    fun cancellationCannotBeReportedAsMissingFiles() {
        runBlocking {
            partitionFiles(listOf(1, 2), 1) { throw CancellationException() }
        }
    }
}
