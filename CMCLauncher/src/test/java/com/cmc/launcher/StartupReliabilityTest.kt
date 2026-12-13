package com.cmc.launcher

import com.cmc.launcher.components.jre.JreRemote
import com.cmc.launcher.components.jre.RemoteJreFile
import com.cmc.launcher.components.jre.RemoteJrePack
import com.cmc.launcher.coroutine.RefreshQueue
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.game.download.engine.BatchDownloadException
import com.cmc.launcher.game.download.engine.BatchDownloader
import com.cmc.launcher.game.download.engine.DownloadRequest
import com.cmc.launcher.game.multirt.RuntimeInstall
import com.cmc.launcher.game.transfer.InstanceTransferReceiver
import com.cmc.launcher.game.version.installed.ManifestCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class StartupReliabilityTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun cancelledTaskCanResubmitFromCompletion() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val retried = CompletableDeferred<Unit>()
        val cancellations = AtomicInteger()
        val task = Task.runTask(id = "retry", task = {
            started.complete(Unit)
            awaitCancellation()
        }, onCancel = { cancellations.incrementAndGet() })
        TaskSystem.submitTask(task) {
            TaskSystem.submitTask(Task.runTask(id = task.id, task = {})) { retried.complete(Unit) }
        }
        withTimeout(5000) {
            started.await()
            TaskSystem.submitTask(task) { retried.completeExceptionally(AssertionError("Duplicate listener")) }
            TaskSystem.cancelTask(task)
            retried.await()
        }
        assertEquals(1, cancellations.get())
        assertFalse(TaskSystem.containsTask(task.id))
    }

    @Test fun shortcutWaitsForQueuedAndSupersedingScans() = runBlocking {
        val paths = RefreshQueue(this)
        val versions = RefreshQueue(this)
        val entered = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Unit>()
        paths.submit {
            versions.submit {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        val shortcut = async(start = CoroutineStart.UNDISPATCHED) {
            paths.awaitLatest()
            versions.awaitLatest()
            ready.isCompleted
        }
        withTimeout(5000) {
            entered.await()
            assertFalse(shortcut.isCompleted)
            versions.submit { ready.complete(Unit) }
            assertTrue(shortcut.await())
        }
    }

    @Test fun failedPreparationAndSwapPreserveRuntime() = runBlocking {
        val target = temp.newFolder("Internal-8")
        val marker = File(target, "version").apply { writeText("old") }
        val failure = runCatching {
            RuntimeInstall.replace(target) { throw IOException("prepare") }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals("old", marker.readText())
        val swap = runCatching { RuntimeInstall.replace(target) { assertTrue(it.delete()) } }
        assertTrue(swap.isFailure)
        assertEquals("old", marker.readText())
        RuntimeInstall.replace(target) { File(it, "version").writeText("new") }
        assertEquals("new", marker.readText())
    }

    @Test fun interruptedRuntimeCommitRecoversBackup() {
        val target = File(temp.root, "Internal-17")
        val backup = File(temp.root, "${RuntimeInstall.WORK}/Internal-17/old")
        assertTrue(backup.mkdirs())
        File(backup, "version").writeText("valid")
        RuntimeInstall.recover(target)
        assertEquals("valid", File(target, "version").readText())
    }

    @Test fun conflictingTransferRollsBackEarlierFiles() = runBlocking {
        val first = File(temp.root, "first")
        val existing = temp.newFile("existing").apply { writeText("original") }
        val result = runCatching {
            InstanceTransferReceiver.commitTransfer(
                linkedMapOf(first to temp.newFile(), existing to temp.newFile())
            )
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertFalse(first.exists())
        assertEquals("original", existing.readText())
    }

    @Test fun manifestCacheDetectsSameSizeReplacement() {
        val cache = ManifestCache<String>()
        val file = temp.newFile().apply { writeText("abc") }
        val timestamp = file.lastModified()
        assertEquals("abc", cache.read(file) { it })
        assertEquals("abc", cache.read(file) { error("Unexpected reparse") })
        file.writeText("def")
        file.setLastModified(timestamp)
        assertEquals("def", cache.read(file) { it })
    }

    @Test fun liteManifestResolvesInternalRuntimeNames() {
        val pack = RemoteJrePack("1", listOf(
            RemoteJreFile(name = "universal.tar.xz"), RemoteJreFile(name = "bin-arm64.tar.xz")
        ))
        val packs = mapOf("jre-8" to pack)
        assertEquals(pack, JreRemote.packFor(packs, "Internal-8", "arm64"))
        assertNull(JreRemote.packFor(packs, "Internal-8", "x86"))
    }

    @Test fun boundedWorkersProcessEachFileOnce() = runBlocking {
        val requests = List(5000) { DownloadRequest(listOf("unused"), File(temp.root, "$it")) }
        val batch = BatchDownloader(requests, maxConnections = 16, retryRounds = 0)
        val seen = ConcurrentHashMap.newKeySet<File>()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        batch.runWith {
            val count = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, count) }
            yield()
            assertTrue(seen.add(it.targetFile))
            active.decrementAndGet()
        }
        assertEquals(5000, batch.stats.downloadedFiles)
        assertTrue(peak.get() in 1..16)
    }

    @Test fun systemicFailureStopsDequeuing() = runBlocking {
        val requests = List(100) { DownloadRequest(listOf("unused"), File(temp.root, "$it")) }
        val batch = BatchDownloader(requests, maxConnections = 1, retryRounds = 0)
        val result = runCatching { batch.runWith { throw IOException("offline") } }
        assertTrue(result.exceptionOrNull() is BatchDownloadException)
        assertEquals(BatchDownloader.SYSTEMIC_FAILURE_LIMIT, batch.lastRunFailures.size)
    }
}
