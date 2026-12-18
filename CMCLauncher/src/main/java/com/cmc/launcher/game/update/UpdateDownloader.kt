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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
private const val TAG = "UpdateDownload"

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Running(
        val release: UpdateRelease,
        val downloaded: Long,
        val sourceKey: String? = null,
        val selectingSource: Boolean = false
    ) : UpdateDownloadState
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
        mutableState.value = UpdateDownloadState.Running(release, 0L, selectingSource = true)
        task = scope.launch {
            try {
                directory.mkdirs()
                val sources = GithubMirrorSelector.sourcesFor(url)
                if (sources.isEmpty()) {
                    mutableState.value = UpdateDownloadState.Failed(release, "no download source")
                    return@launch
                }
                val failures = mutableListOf<String>()
                for (source in sources) {
                    ensureActive()
                    if (target.exists()) target.delete()
                    mutableState.value = UpdateDownloadState.Running(
                        release = release,
                        downloaded = 0L,
                        sourceKey = source.displayName
                    )
                    try {
                        DownloadEngine.download(
                            request = DownloadRequest(
                                urls = listOf(source.rewrite(url)),
                                targetFile = target,
                                expectedSize = release.apkSize,
                                retry = 1
                            ),
                            sizeCallback = { delta ->
                                val current = mutableState.value
                                if (current is UpdateDownloadState.Running &&
                                    current.release.version == release.version
                                ) {
                                    mutableState.value = current.copy(
                                        downloaded = (current.downloaded + delta).coerceAtLeast(0L)
                                    )
                                }
                            }
                        )
                        verifyUpdateArtifact(target, release)
                        Logger.info(
                            TAG,
                            "Update downloaded from ${source.displayName} to ${target.absolutePath} (${target.length()} bytes)"
                        )
                        mutableState.value = UpdateDownloadState.Done(release, target)
                        return@launch
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        if (target.exists()) target.delete()
                        val reason = error.message?.takeIf { it.isNotBlank() }
                            ?: error.javaClass.simpleName
                        failures += "${source.displayName}: $reason"
                        Logger.warning(
                            TAG,
                            "Update download failed from ${source.displayName}",
                            error
                        )
                    }
                }
                mutableState.value = UpdateDownloadState.Failed(
                    release,
                    failures.joinToString("\n")
                )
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

internal fun verifyUpdateArtifact(file: File, release: UpdateRelease) {
    if (!file.isFile || file.length() <= 0L) {
        throw IllegalStateException("empty file")
    }
    val header = file.inputStream().use { input ->
        val first = input.read()
        val second = input.read()
        first to second
    }
    if (header.first != 0x50 || header.second != 0x4B) {
        throw IllegalStateException("downloaded file is not an APK")
    }
    if (release.apkSize > 0L && file.length() != release.apkSize) {
        throw IllegalStateException("size mismatch")
    }
    release.apkSha256?.let { expected ->
        val actual = sha256Of(file)
        if (!expected.equals(actual, ignoreCase = true)) {
            throw IllegalStateException("SHA-256 mismatch")
        }
    }
}

private fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}