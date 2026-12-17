package com.cmc.launcher.game.version.installed

import com.cmc.launcher.game.path.getGameHome
import com.cmc.launcher.game.path.getVersionsHome
import com.cmc.launcher.game.version.installed.utils.parseJsonToVersionInfo
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.commons.io.FileUtils
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

private const val TAG = "VersionsManager"

object VersionsManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val listeners: MutableList<suspend () -> Unit> = CopyOnWriteArrayList()

    fun registerListener(listener: suspend () -> Unit) {
        listeners.add(listener)
    }

    fun unregisterListener(listener: suspend () -> Unit) {
        listeners.remove(listener)
    }

    private val _versions = MutableStateFlow<List<Version>>(emptyList())

    val versions = _versions.asStateFlow()

    var gameInfo: CurrentGameInfo? = null
        private set

    private val _currentVersion = MutableStateFlow<Version?>(null)
    val currentVersion = _currentVersion.asStateFlow()

    @Volatile
    private var currentJob: Job? = null

    private val _isRefreshing = MutableStateFlow(false)

    val isRefreshing = _isRefreshing.asStateFlow()

    fun isVersionExists(versionName: String, checkJson: Boolean = false): Boolean {
        val folder = File(getVersionsHome(), versionName)

        return if (checkJson) File(folder, "${folder.name}.json").exists()
        else folder.exists()
    }

    @Synchronized
    fun refresh(tag: String, trySetVersion: String? = null) {
        currentJob?.cancel()
        val refresh = scope.launch(start = CoroutineStart.LAZY) {
            mutex.withLock {
                _isRefreshing.update { true }
                try {
                    Logger.debug(TAG, "Initiated by $tag: starting to refresh the version list.")
                    val gameHome = getGameHome()
                    if (_versions.value.firstOrNull()?.getGameHome()?.let { it != gameHome } == true) {
                        _versions.value = emptyList()
                        _currentVersion.value = null
                    }
                    val newVersions = mutableListOf<Version>()
                    File(getVersionsHome(gameHome)).listFiles()?.forEach { versionFile ->
                        // 旧任务被取消后要尽快退出目录扫描，避免和新任务抢同一把锁。
                        // Bail out of a cancelled scan promptly instead of holding the lock.
                        currentCoroutineContext().ensureActive()
                        runCatching {
                            processVersionFile(gameHome, versionFile)
                        }.getOrNull()?.let {
                            newVersions.add(it)
                        }
                    }
                    val sorted = newVersions.sortedWith(VersionComparator)
                    val info = refreshCurrentInfo(gameHome)
                    currentCoroutineContext().ensureActive()
                    if (gameHome != getGameHome()) return@withLock
                    if (trySetVersion != null && sorted.getVersion(trySetVersion) != null) {
                        info.version = trySetVersion
                        info.saveCurrentInfo(gameHome)
                    }
                    gameInfo = info
                    _versions.value = sorted
                    Logger.debug(TAG, "Version list refreshed, refreshing the current version now.")
                    refreshCurrentVersion()
                    listeners.forEach { listener ->
                        currentCoroutineContext().ensureActive()
                        try {
                            listener()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Logger.error(TAG, "A version refresh listener threw an exception.", error)
                        }
                    }
                    VersionViewModelStores.clearStale(newVersions)
                } finally {
                    // 取消时也必须复位，否则刷新按钮会一直处于禁用状态。
                    // Reset on cancellation too, otherwise the refresh button stays disabled.
                    _isRefreshing.update { false }
                }
            }
        }
        currentJob = refresh
        refresh.start()
    }

    suspend fun waitForRefresh() {
        do {
            val refresh = currentJob ?: return
            refresh.join()
        } while (refresh !== currentJob)
    }

    private fun processVersionFile(gameHome: String, versionFile: File): Version? {
        if (versionFile.name.startsWith(".cmc-copy-") &&
            !File(versionFile, "${versionFile.name}.json").isFile
        ) return null
        val version = loadVersion(gameHome, versionFile.name) ?: return null
        Logger.info(TAG,
            "Identified and added version: ${version.getVersionName()}, " +
                    "Path: (${version.getVersionPath()}), " +
                    "Info: ${version.getVersionInfo()?.getInfoString()}"
        )
        return version
    }

    fun loadVersion(gameHome: String, versionName: String): Version? {
        val versionFile = File(getVersionsHome(gameHome), versionName)
        if (!versionFile.exists() || !versionFile.isDirectory) return null

        var isVersion = false

        val jsonFile = File(versionFile, "${versionFile.name}.json")
        val versionInfo = if (jsonFile.exists() && jsonFile.isFile) {
            parseJsonToVersionInfo(jsonFile)?.also {

                isVersion = true
            }
        } else {
            null
        }

        val versionConfig = VersionConfig.parseConfig(versionFile)

        return Version(
            versionFile.name,
            gameHome,
            versionConfig,
            versionInfo,
            isVersion,
            versionInfo.getVersionType()
        )
    }

    private fun refreshCurrentVersion() {
        val version = run {
            val currentList = _versions.value
            if (currentList.isEmpty()) return@run null

            fun getVersionByFirst(): Version? {
                return currentList.find { it.isValid() }?.apply {

                    saveCurrentVersion(getVersionName(), refresh = false)
                }
            }

            runCatching {
                val versionString = gameInfo!!.version
                currentList.getVersion(versionString) ?: run {
                    Logger.debug(TAG, "Stored version $versionString not found, using the first available version instead.")
                    getVersionByFirst()
                }
            }.onFailure { e ->
                Logger.warning(TAG, "The current version information has not been initialized yet.", e)
            }.getOrElse {
                getVersionByFirst()
            }
        }.also { version ->
            Logger.debug(TAG, "The current version is: ${version?.getVersionName()}")
        }

        _currentVersion.update { version }
    }

    private fun List<Version>.getVersion(name: String?): Version? {
        name?.let { versionName ->
            return find { it.getVersionName() == versionName }?.takeIf { it.isValid() }
        }
        return null
    }

    fun saveVersion(version: Version, refresh: Boolean = true): Boolean {
        if (!version.isValid()) return false
        saveCurrentVersion(version.getVersionName(), refresh)
        return true
    }

    fun saveCurrentVersion(versionName: String, refresh: Boolean = true) {
        runCatching {
            gameInfo!!.apply {
                version = versionName
                saveCurrentInfo(getGameHome())
            }
            if (refresh) {
                Logger.debug(TAG, "Current game info file saved, refreshing the current version now.")
                refreshCurrentVersion()
            }
        }.onFailure { e ->
            Logger.error(TAG, "An exception occurred while saving the currently selected version information.", e)
        }
    }

    fun renameVersion(
        version: Version,
        name: String,
        refresh: Boolean = true
    ) {
        if (name == version.getVersionName()) return

        val home = version.getGameHome()
        val saveToCurrent = home == getGameHome() &&
            version.getVersionName() == _currentVersion.value?.getVersionName()

        VersionDirectoryOperations.rename(version.getVersionPath(), name)

        if (saveToCurrent && home == getGameHome()) {
            saveCurrentVersion(name, refresh = false)
        }

        if (refresh) refresh("VersionsManager.renameVersion")
    }

    fun copyVersion(version: Version, name: String, copyAllFile: Boolean) {
        val source = version.getVersionPath()
        val target = VersionDirectoryOperations.destination(source, name)
        if (VersionDirectoryOperations.isOccupied(target)) throw FileAlreadyExistsException(target.path)
        require(source.isDirectory) { "Version folder does not exist: $source" }
        val staging = Files.createTempDirectory(target.parentFile!!.toPath(), ".cmc-copy-").toFile()
        val originalName = version.getVersionName()

        var committed = false
        try {
            if (copyAllFile) {
                FileUtils.copyDirectory(source, staging)
                VersionDirectoryOperations.renamePayload(staging, originalName, name)
            } else {
                for (extension in listOf("json", "jar")) {
                    val original = File(source, "$originalName.$extension")
                    if (original.isFile) original.copyTo(File(staging, "$name.$extension"))
                }
            }

            version.getVersionConfig().copy().let { config ->
                config.setVersionPath(staging)
                config.isolationType = SettingState.ENABLE
                config.saveWithThrowable()
            }
            Files.move(staging.toPath(), target.toPath())
            committed = true
        } finally {
            if (!committed) FileUtils.deleteQuietly(staging)
        }

        refresh("VersionsManager.copyVersion")
    }

    fun deleteVersion(version: Version) {
        FileUtils.deleteQuietly(version.getVersionPath())
        refresh("VersionsManager.deleteVersion")
    }
}
