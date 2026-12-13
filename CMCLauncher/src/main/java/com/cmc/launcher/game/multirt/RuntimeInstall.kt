package com.cmc.launcher.game.multirt

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.commons.io.FileUtils
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

// 暂存与备份位于同一文件系统，进程中断后可按固定路径恢复。
// Keep staging and backup on the same filesystem for recovery after process death.
internal object RuntimeInstall {
    const val WORK = ".cmc-install"
    private val locks = ConcurrentHashMap<File, Mutex>()

    @Synchronized
    fun recover(target: File) {
        val backup = File(target.parentFile, "$WORK/${target.name}/old")
        if (!target.exists() && backup.exists()) Files.move(backup.toPath(), target.toPath())
    }

    suspend fun replace(target: File, prepare: suspend (File) -> Unit) {
        require(target.name != WORK)
        locks.computeIfAbsent(target) { Mutex() }.withLock {
            val work = File(target.parentFile, "$WORK/${target.name}")
            val staging = File(work, "new")
            val backup = File(work, "old")
            recover(target)
            FileUtils.deleteDirectory(work)
            Files.createDirectories(staging.toPath())
            try {
                prepare(staging)
                currentCoroutineContext().ensureActive()
                commit(target, staging, backup)
            } finally {
                FileUtils.deleteQuietly(staging)
                if (target.exists()) FileUtils.deleteQuietly(backup)
            }
        }
    }

    // 恢复检查与目录切换互斥，避免读者在两次移动间恢复旧版本。
    // Keep recovery out of the gap between the two directory moves.
    @Synchronized
    private fun commit(target: File, staging: File, backup: File) {
        if (target.exists()) Files.move(target.toPath(), backup.toPath())
        try {
            Files.move(staging.toPath(), target.toPath())
        } catch (failure: Exception) {
            runCatching { recover(target) }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }
}
