package com.cmc.launcher.game.update

import com.cmc.launcher.game.download.engine.DownloadEngine
import com.cmc.launcher.game.download.engine.DownloadRequest
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "UpdateDownload"

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Running(val release: UpdateRelease, val downloaded: Long) : UpdateDownloadState
    data class Done(val release: UpdateRelease, val file: File) : UpdateDownloadState
    data class Failed(val release: UpdateRelease, val message: String) : UpdateDownloadState
    data class Cancelled(val release: UpdateRelease) : UpdateDownloadState
}

object UpdateDownloader {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    private var task: Job? = null

    val state: StateFlow<UpdateDownloadState> = mutableState.asStateFlow()

    val isActive: Boolean
        get() = task?.isActive == true

    fun start(release: UpdateRelease) {
        if (isActive) return
        val url = release.apkUrl
        if (url == null) {
            mutableState.value = UpdateDownloadState.Failed(release, "no apk")
            return
        }
        val fileName = url.substringAfterLast('/').substringBefore('?')
            .ifBlank { "CMCLauncher-${release.version}.apk" }
        val directory = File(PathManager.DIR_FILES_EXTERNAL, "update")
        val target = File(directory, fileName)
        mutableState.value = UpdateDownloadState.Running(release, 0L)
        task = scope.launch {
            try {
                directory.mkdirs()
                DownloadEngine.download(
                    request = DownloadRequest(listOf(url), target),
                    sizeCallback = { delta ->
                        val current = mutableState.value
                        if (current is UpdateDownloadState.Running && current.release.version == release.version) {
                            mutableState.value = current.copy(downloaded = current.downloaded + delta)
                        }
                    }
                )
                if (target.length() <= 0L) {
                    mutableState.value = UpdateDownloadState.Failed(release, "empty file")
                } else {
                    Logger.info(TAG, "Update downloaded to ${target.absolutePath} (${target.length()} bytes)")
                    mutableState.value = UpdateDownloadState.Done(release, target)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Logger.warning(TAG, "Update download failed", error)
                mutableState.value = UpdateDownloadState.Failed(
                    release,
                    error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    fun cancel() {
        val current = mutableState.value
        task?.cancel()
        task = null
        if (current is UpdateDownloadState.Running) {
            mutableState.value = UpdateDownloadState.Cancelled(current.release)
        }
    }

    fun clear() {
        task = null
        mutableState.value = UpdateDownloadState.Idle
    }
}
