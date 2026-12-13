package com.cmc.launcher.components.jre

import android.content.Context
import android.content.res.AssetManager
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.ZLApplication
import com.cmc.launcher.components.AbstractUnpackTask
import com.cmc.launcher.components.InstallableItem
import com.cmc.launcher.game.multirt.RuntimesManager
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.device.Architecture
import com.cmc.launcher.utils.file.readString
import com.cmc.launcher.utils.logging.Logger
import java.io.File

private const val TAG = "UnpackJreTask"

class UnpackJreTask(
    private val context: Context,
    private val jre: Jre,
    remotePacks: Lazy<Map<String, RemoteJrePack>> = lazy { JreRemote.load(context.assets) }
) : AbstractUnpackTask() {

    private lateinit var assetManager: AssetManager
    private lateinit var launcherRuntimeVersion: String
    private var isCheckFailed: Boolean = false
    private var remotePack: RemoteJrePack? = null

    init {
        runCatching {
            assetManager = context.assets
            when {
                isJreArchSupported() -> {
                    launcherRuntimeVersion = assetManager.open(jre.jrePath + "/version").readString()
                }
                BuildConfig.BUNDLE_JRE -> {
                    isCheckFailed = true
                }
                else -> {
                    val packs = remotePacks.value
                    val pack = JreRemote.packFor(packs, jre.jreName, getArchName())
                    if (pack == null) {
                        Logger.warning(TAG, "No remote pack for ${jre.jreName} on ${getArchName()}")
                        isCheckFailed = true
                    } else {
                        remotePack = pack
                        launcherRuntimeVersion = pack.version
                        Logger.info(TAG, "Remote runtime available: ${jre.jreName} v${pack.version}")
                    }
                }
            }
        }.onFailure { e ->
            Logger.warning(TAG, "Failed to init jre version. assetsPath=${jre.jrePath}/version", e)
            isCheckFailed = true
        }
    }

    fun isCheckFailed() = isCheckFailed

    override suspend fun checkState(): InstallableItem.State {
        if (isCheckFailed) return InstallableItem.State.NOT_EXISTS
        return runCatching {
            val installedRuntimeVersion = RuntimesManager.loadInternalRuntimeVersion(jre.jreName)
            when {
                installedRuntimeVersion == null -> InstallableItem.State.NOT_STARTED
                launcherRuntimeVersion != installedRuntimeVersion -> InstallableItem.State.PENDING
                else -> InstallableItem.State.FINISHED
            }
        }.onFailure { e ->
            Logger.error("CheckJre", "An exception occurred while detecting the Java Runtime.", e)
        }.getOrElse {
            InstallableItem.State.NOT_STARTED
        }
    }

    private fun isJreArchSupported(): Boolean {
        return runCatching {
            val allPacks = assetManager.list(jre.jrePath) ?: return@runCatching false
            val runtime = getRuntimeByArch()
            allPacks.contains(runtime).also {
                Logger.info(TAG, "Device requires environment: ${jre.jrePath}/$runtime, contains = $it")
            }
        }.getOrElse { e ->
            Logger.warning(TAG, "Failed to list assets directory", e)
            false
        }
    }

    private fun getArchName(): String =
        Architecture.archAsString(ZLApplication.DEVICE_ARCHITECTURE)

    private fun getRuntimeByArch() = "bin-" + getArchName() + ".tar.xz"

    override suspend fun run() {
        val pack = remotePack
        if (pack == null) {
            runLocal()
        } else {
            runRemote(pack)
        }
    }

    private suspend fun runLocal() {
        runCatching {
            RuntimesManager.installRuntimeBinPack(
                universalFileInputStream = assetManager.open(jre.jrePath + "/universal.tar.xz"),
                platformBinsInputStream = assetManager.open(jre.jrePath + "/" + getRuntimeByArch()),
                name = jre.jreName,
                binPackVersion = launcherRuntimeVersion,
                updateProgress = { textRes, textArgs ->
                    updateMessage(context.getString(textRes, *textArgs))
                }
            )
            RuntimesManager.postPrepare(jre.jreName)
            RuntimesManager.markRuntimeInstalled(jre.jreName, launcherRuntimeVersion)
        }.onFailure {
            Logger.error("UnpackJre", "Internal JRE unpack failed", it)
        }.getOrThrow()
    }

    private suspend fun runRemote(pack: RemoteJrePack) {
        val cacheDir = File(PathManager.DIR_CACHE, "runtime-download")
        cacheDir.mkdirs()
        val universalFile = File(cacheDir, "${jre.jreName}-universal.tar.xz")
        val binsFile = File(cacheDir, "${jre.jreName}-bin-${getArchName()}.tar.xz")
        runCatching {
            val files = pack.files
            files.forEachIndexed { index, remote ->
                val target = if (remote.name == "universal.tar.xz") universalFile else binsFile
                updateMessage(
                    context.getString(
                        com.cmc.launcher.R.string.unpack_screen_jre_downloading,
                        index + 1,
                        files.size
                    )
                )
                JreRemote.download(remote, target) { downloaded, total ->
                    val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
                    updateMessage(
                        context.getString(
                            com.cmc.launcher.R.string.unpack_screen_jre_downloading_progress,
                            percent
                        )
                    )
                }
            }
            RuntimesManager.installRuntimeBinPack(
                universalFileInputStream = universalFile.inputStream(),
                platformBinsInputStream = binsFile.inputStream(),
                name = jre.jreName,
                binPackVersion = launcherRuntimeVersion,
                updateProgress = { textRes, textArgs ->
                    updateMessage(context.getString(textRes, *textArgs))
                }
            )
            RuntimesManager.postPrepare(jre.jreName)
            RuntimesManager.markRuntimeInstalled(jre.jreName, launcherRuntimeVersion)
            universalFile.delete()
            binsFile.delete()
        }.onFailure {
            Logger.error("UnpackJre", "Remote JRE install failed", it)
        }.getOrThrow()
    }
}