package com.cmc.launcher.path

import android.content.Context
import android.os.Environment
import com.cmc.launcher.game.launch.LogName
import com.cmc.launcher.utils.file.ensureDirectorySilently
import com.cmc.launcher.utils.logging.Logger
import org.apache.commons.io.FileUtils
import java.io.File

private const val TAG = "PathManager"

/**
 * 应用路径管理器。
 *
 * 集中定义并初始化启动器使用的全部目录与文件路径，
 * 在应用启动时通过 [refreshPaths] 统一刷新。
 *
 * Path manager for the launcher.
 *
 * Centralizes and initializes all directories and file paths used by the
 * launcher. All paths are (re)initialized at app startup via [refreshPaths].
 */
class PathManager {
    companion object {
        private var readyRoots: List<File>? = null
        // 应用私有文件目录（内部存储）
        // App private files directory (internal storage)
        lateinit var DIR_FILES_PRIVATE: File
        // 应用外部文件目录（外部存储，不可访问时回退到内部存储）
        // App external files directory (external storage; falls back to internal storage when inaccessible)
        lateinit var DIR_FILES_EXTERNAL: File
        // 应用缓存目录
        // App cache directory
        lateinit var DIR_CACHE: File
        // 原生库（.so）所在目录
        // Directory containing native libraries (.so)
        lateinit var DIR_NATIVE_LIB: String
        // 运行时 Mod 目录（可选）
        // Runtime mod directory (optional)
        var DIR_RUNTIME_MOD: File? = null

        // 游戏根目录
        // Game root directory
        lateinit var DIR_GAME: File
        // 数据库目录
        // Database directory
        lateinit var DIR_DATA_BASES: File
        // 账号皮肤目录
        // Account skins directory
        lateinit var DIR_ACCOUNT_SKIN: File
        // 账号披风目录
        // Account capes directory
        lateinit var DIR_ACCOUNT_CAPE: File
        // 多运行时（JRE）目录
        // Multi-runtime (JRE) directory
        lateinit var DIR_MULTIRT: File
        // JNA 原生库目录
        // JNA native library directory
        lateinit var DIR_JNA: File
        // 组件目录（如 log4j 配置等）
        // Components directory (e.g. log4j configs)
        lateinit var DIR_COMPONENTS: File
        // 鼠标指针资源目录
        // Mouse pointer assets directory
        lateinit var DIR_MOUSE_POINTER: File
        // 启动器背景目录
        // Launcher background directory
        lateinit var DIR_BACKGROUND: File
        // 游戏下载临时缓存
        // Temporary cache for game downloads
        lateinit var DIR_CACHE_GAME_DOWNLOADER: File
        // Mod 包下载临时缓存
        // Temporary cache for modpack downloads
        lateinit var DIR_CACHE_MODPACK_DOWNLOADER: File
        // Mod 包导出临时缓存
        // Temporary cache for modpack export
        lateinit var DIR_CACHE_MODPACK_EXPORTER: File
        // 存档导出临时缓存
        // Temporary cache for save export
        lateinit var DIR_CACHE_SAVE_EXPORTER: File
        // Mod 更新临时缓存
        // Temporary cache for mod updates
        lateinit var DIR_CACHE_MOD_UPDATER: File
        // 应用图标缓存
        // App icon cache
        lateinit var DIR_CACHE_APP_ICON: File
        // 远程主页缓存
        // Remote homepage cache
        lateinit var DIR_CACHE_HOME_PAGE: File
        // 启动器日志目录
        // Launcher logs directory
        lateinit var DIR_LAUNCHER_LOGS: File
        // 原生（JNI）日志目录
        // Native (JNI) logs directory
        lateinit var DIR_NATIVE_LOGS: File
        // 图片缓存目录
        // Image cache directory
        lateinit var DIR_IMAGE_CACHE: File
        // 触控布局（按键映射）目录
        // Touch control layout directory
        lateinit var DIR_CONTROL_LAYOUTS: File
        // Terracotta（联机 VPN）数据目录
        // Terracotta (multiplayer VPN) data directory
        lateinit var DIR_TERRACOTTA: File
        // 特殊样式目录
        // Special styles directory
        lateinit var DIR_STYLES: File

        // 崩溃报告文件
        // Crash report file
        lateinit var FILE_CRASH_REPORT: File
        // 启动器设置文件
        // Launcher settings file
        lateinit var FILE_SETTINGS: File
        // Minecraft 版本列表缓存文件
        // Minecraft version list cache file
        lateinit var FILE_MINECRAFT_VERSIONS: File
        // 启动器默认背景文件
        // Default launcher background file
        lateinit var FILE_LAUNCHER_BACKGROUND: File
        // Terracotta 日志文件
        // Terracotta log file
        lateinit var FILE_TERRACOTTA_LOG: File
        // 月度赞助者缓存文件
        // Monthly sponsors cache file
        lateinit var FILE_SPONSORS_CACHE: File

        /**
         * 根据 [Context] 刷新并初始化所有路径，创建缺失的目录，
         * 并处理旧版本遗留文件。
         *
         * Refreshes and initializes all paths based on the given [Context],
         * creates missing directories, and handles legacy files.
         */
        @Synchronized
        fun refreshPaths(context: Context, force: Boolean = false) {
            DIR_FILES_PRIVATE = context.filesDir
            // 外部文件目录不可访问时，回退到内部存储下的 data_files 目录
            // Fall back to an internal data_files directory when the external files dir is inaccessible
            DIR_FILES_EXTERNAL = context.getExternalFilesDir(null) ?: run {
                val externalDir = File(Environment.getExternalStorageDirectory(), "Android/data/${context.packageName}/files")
                if (externalDir.ensureDirectorySilently()) externalDir
                else {
                    Logger.warning(TAG, "External files dir is inaccessible, falling back to internal storage: ${externalDir.absolutePath}")
                    File(DIR_FILES_PRIVATE, "data_files")
                }
            }
            DIR_CACHE = context.cacheDir
            DIR_NATIVE_LIB = context.applicationInfo.nativeLibraryDir
            DIR_RUNTIME_MOD = context.getDir("runtime_mod", 0)

            DIR_DATA_BASES = File(DIR_FILES_PRIVATE.parentFile, "databases")
            DIR_GAME = File(DIR_FILES_PRIVATE, "games")
            DIR_ACCOUNT_SKIN = File(DIR_GAME, "account_skins")
            DIR_ACCOUNT_CAPE = File(DIR_GAME, "account_capes")
            DIR_MULTIRT = File(DIR_GAME, "runtimes")
            DIR_JNA = File(DIR_GAME, "jna_dir")
            DIR_COMPONENTS = File(DIR_FILES_PRIVATE, "components")
            DIR_MOUSE_POINTER = File(DIR_FILES_PRIVATE, "mouse_pointer")
            DIR_BACKGROUND = File(DIR_FILES_PRIVATE, "background")
            DIR_CACHE_GAME_DOWNLOADER = File(DIR_CACHE, "temp_game")
            DIR_CACHE_MODPACK_DOWNLOADER = File(DIR_CACHE, "temp_modpack")
            DIR_CACHE_MODPACK_EXPORTER = File(DIR_CACHE, "temp_modpack_exporter")
            DIR_CACHE_SAVE_EXPORTER = File(DIR_CACHE, "temp_save_exporter")
            DIR_CACHE_MOD_UPDATER = File(DIR_CACHE, "temp_mod_updater")
            DIR_CACHE_APP_ICON = File(DIR_CACHE, "app_icons")
            DIR_CACHE_HOME_PAGE = File(DIR_CACHE, "remote_homepage")
            DIR_LAUNCHER_LOGS = File(DIR_FILES_EXTERNAL, "logs")
            DIR_NATIVE_LOGS = File(DIR_LAUNCHER_LOGS, "native")
            DIR_IMAGE_CACHE = File(DIR_CACHE, "images")
            DIR_CONTROL_LAYOUTS = File(DIR_FILES_EXTERNAL, "control_layouts")
            DIR_TERRACOTTA = File(DIR_FILES_PRIVATE, "net.burningtnt.terracotta")
            DIR_STYLES = File(DIR_FILES_PRIVATE, "special_styles")

            FILE_CRASH_REPORT = File(DIR_LAUNCHER_LOGS, "launcher_crash.log")
            FILE_SETTINGS = File(DIR_FILES_PRIVATE, "settings.json")
            FILE_MINECRAFT_VERSIONS = File(DIR_GAME, "minecraft_versions.json")
            FILE_LAUNCHER_BACKGROUND = File(DIR_BACKGROUND, "background01.file")
            FILE_TERRACOTTA_LOG = File(DIR_FILES_EXTERNAL, "terracotta.log")
            FILE_SPONSORS_CACHE = File(DIR_CACHE, "monthly_sponsors.json")

            val roots = listOfNotNull(DIR_FILES_PRIVATE, DIR_FILES_EXTERNAL, DIR_CACHE, DIR_RUNTIME_MOD)
            if (force || readyRoots != roots) {
                val dirsReady = createDirs()
                val legacyHandled = handleLegacy()
                readyRoots = roots.takeIf { dirsReady && legacyHandled }
            }
        }

        /**
         * 创建所有缺失的目录；创建失败时记录警告日志。
         *
         * Creates all missing directories; logs a warning on failure.
         */
        private fun createDirs(): Boolean {
            var ready = true
            listOfNotNull(
                DIR_RUNTIME_MOD, DIR_GAME, DIR_ACCOUNT_SKIN, DIR_ACCOUNT_CAPE, DIR_MULTIRT,
                DIR_JNA, DIR_COMPONENTS, DIR_MOUSE_POINTER, DIR_BACKGROUND,
                DIR_CACHE_GAME_DOWNLOADER, DIR_CACHE_MODPACK_DOWNLOADER, DIR_CACHE_MODPACK_EXPORTER,
                DIR_CACHE_SAVE_EXPORTER, DIR_CACHE_MOD_UPDATER, DIR_CACHE_APP_ICON, DIR_CACHE_HOME_PAGE,
                DIR_LAUNCHER_LOGS, DIR_NATIVE_LOGS, DIR_IMAGE_CACHE, DIR_CONTROL_LAYOUTS,
                DIR_TERRACOTTA, DIR_STYLES
            ).forEach { dir ->
                if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
                    ready = false
                    Logger.warning(TAG, "Failed to create directory: ${dir.absolutePath}")
                }
            }
            return ready
        }

        /**
         * 处理旧版本遗留文件：删除外部存储中残留的旧游戏日志文件。
         *
         * Handles legacy files: removes the old game log file left in external storage.
         */
        private fun handleLegacy(): Boolean {
            val legacy = File(DIR_FILES_EXTERNAL, LogName.GAME.fileName)
            return !legacy.exists() || FileUtils.deleteQuietly(legacy)
        }
    }
}
