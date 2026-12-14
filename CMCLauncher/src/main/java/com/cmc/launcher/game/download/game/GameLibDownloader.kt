package com.cmc.launcher.game.download.game

import com.cmc.launcher.R
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.game.version.download.BaseMinecraftDownloader
import com.cmc.launcher.game.version.download.DownloadTask
import com.cmc.launcher.game.version.download.parseTo
import com.cmc.launcher.game.version.download.runBatchDownloads
import com.cmc.launcher.game.versioninfo.models.GameManifest
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.utils.file.formatFileSize
import java.io.File

class GameLibDownloader(
    private val downloader: BaseMinecraftDownloader,
    private val gameJson: String,
    private val maxDownloadThreads: Int = AllSettings.downloadConnections.state
) {
    private val downloads = LibraryDownloadPlan()

    suspend fun schedule(
        task: Task,
        targetDir: File = downloader.librariesTarget,
        updateProgress: Boolean = true
    ) {
        val gameManifest = gameJson.parseTo(GameManifest::class.java)

        if (updateProgress) {
            task.updateProgress(-1f)
            task.updateMessage(androidText(R.string.minecraft_download_stat_download_task))
        }

        downloader.loadLibraryDownloads(gameManifest, targetDir) { urls, hash, targetFile, size, isDownloadable ->
            scheduleDownload(urls, hash, targetFile, size, isDownloadable)
        }
    }

    suspend fun download(task: Task) {
        val tasks = downloads.start()
        if (tasks.isNotEmpty()) {
            task.runBatchDownloads(
                tasks = tasks,
                maxConnections = maxDownloadThreads,
                retryRounds = 1,
                onSnapshot = { snapshot ->
                    task.updateSpeed(snapshot.speedBytesPerSec)
                    task.updateMessage(androidText(
                        R.string.minecraft_download_downloading_game_files,
                        snapshot.downloadedFiles, snapshot.totalFiles,
                        formatFileSize(snapshot.downloadedBytes), formatFileSize(snapshot.totalBytes)
                    ))
                }
            )
        }

        task.updateProgress(1f)
        task.updateMessage(null)
    }

    fun scheduleDownload(urls: List<String>, sha1: String?, targetFile: File, size: Long, isDownloadable: Boolean = true) {
        downloads.add(urls, sha1, targetFile, size, isDownloadable)
    }

    fun removeDownload(predicate: (DownloadTask) -> Boolean) {
        downloads.remove(predicate)
    }
}

internal class LibraryDownloadPlan {
    private val pending = LinkedHashMap<String, DownloadTask>()
    private var started: List<DownloadTask>? = null

    @Synchronized
    fun add(
        urls: List<String>,
        sha1: String?,
        targetFile: File,
        size: Long,
        isDownloadable: Boolean = true
    ) {
        check(started == null) { "The download has already started; adding more download tasks is no longer meaningful." }
        pending.getOrPut(targetFile.absolutePath) {
            DownloadTask(
                urls = urls,
                verifyIntegrity = true,
                targetFile = targetFile,
                sha1 = sha1,
                size = size,
                isDownloadable = isDownloadable
            )
        }
    }

    @Synchronized
    fun remove(predicate: (DownloadTask) -> Boolean) {
        check(started == null) { "The download has already started; removing download tasks is no longer meaningful." }
        pending.values.removeAll(predicate)
    }

    @Synchronized
    fun start(): List<DownloadTask> {
        started?.let { return it }
        val snapshot = pending.values.toList()
        started = snapshot
        pending.clear()
        return snapshot
    }
}
