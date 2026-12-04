package com.cmc.launcher.game.launch

import android.content.Context
import android.os.Build
import android.os.FileObserver
import com.cmc.launcher.context.copyAssetFile
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.string.splitPreservingQuotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "MCOptions"

/**
 * Minecraft 游戏选项（options.txt）管理器。
 *
 * 负责读取、修改与保存游戏目录下的 `options.txt`（键值对格式，
 * 每行 `key:value`），并在文件被外部（如游戏进程）修改时自动重新加载。
 *
 * 主要能力：
 * - [setup]：绑定版本并初始化（必要时从 assets 解包默认 options.txt）；
 * - [set] / [get] / [getAsList] / [containsKey]：读写单个选项；
 * - [save]：原子化写回文件（先写临时文件再重命名）；
 * - [refreshKey]：StateFlow 刷新信号，每次重新加载后翻转，
 *   供 UI 层观察以刷新选项界面。
 *
 * 线程安全：所有对 [parameterMap] 的批量读写都在 [lock] 同步块内进行；
 * 文件观察器（[FileObserver]）在 Android Q 及以上使用文件对象构造，
 * 低版本使用绝对路径构造。
 *
 * Minecraft game options (options.txt) manager.
 *
 * Responsible for reading, modifying and saving the `options.txt`
 * (key-value format, one `key:value` per line) in the game directory, and
 * automatically reloading it when the file is modified externally (e.g. by
 * the game process).
 *
 * Main capabilities:
 * - [setup]: bind a version and initialize (unpacking the default
 *   options.txt from assets when necessary);
 * - [set] / [get] / [getAsList] / [containsKey]: read/write a single option;
 * - [save]: atomically write the file back (write a temp file first, then
 *   rename);
 * - [refreshKey]: a StateFlow refresh signal that toggles after each reload,
 *   for the UI layer to observe and refresh the options screen.
 *
 * Thread safety: all batch reads/writes of [parameterMap] happen inside the
 * [lock] synchronized block; the file observer ([FileObserver]) is
 * constructed with a File object on Android Q and above, and with an
 * absolute path on lower versions.
 */
object MCOptions {
    // 全局锁：保护 parameterMap 的批量读写与文件观察器的启停。
    // Global lock: protects batch reads/writes of parameterMap and the
    // start/stop of the file observer.
    private val lock = Any()

    // 选项键值对缓存（线程安全 Map）。
    // Option key-value cache (thread-safe Map).
    private val parameterMap = ConcurrentHashMap<String, String>()

    // 文件观察器：监听 options.txt 的外部修改。
    // File observer: watches for external modifications of options.txt.
    private var fileObserver: FileObserver? = null

    // 当前绑定的版本（setup 时赋值）。
    // The currently bound version (assigned in setup).
    private lateinit var version: Version

    // 刷新信号内部流：每次重新加载后翻转。
    // Internal refresh signal flow: toggles after each reload.
    private val _refreshKey = MutableStateFlow(false)

    /**
     * 刷新信号（只读）：每次 options.txt 重新加载后翻转，
     * UI 层可收集它来刷新选项界面。
     *
     * Refresh signal (read-only): toggles after each options.txt reload;
     * the UI layer can collect it to refresh the options screen.
     */
    val refreshKey = _refreshKey.asStateFlow()

    /**
     * 初始化：绑定版本并加载选项文件。
     1. 清空缓存并停止旧的文件观察器；
     2. 确保 options.txt 存在（不存在时从 assets 解包默认文件）；
     3. 加载文件内容到缓存；
     4. 启动文件观察器以监听外部修改。
     *
     * Initializes: binds the version and loads the options file.
     * 1. Clears the cache and stops the old file observer;
     * 2. Ensures options.txt exists (unpacking the default file from assets
     *    when missing);
     * 3. Loads the file content into the cache;
     * 4. Starts the file observer to watch for external modifications.
     */
    fun setup(context: Context, version: Version) {
        this.version = version
        synchronized(lock) {
            parameterMap.clear()
            fileObserver?.stopWatching()

            val optionsFile = getOptionsFile()
            optionsFile.parentFile?.takeIf { !it.exists() }?.mkdirs()
            if (!optionsFile.exists()) {
                optionsFile.createWithDefaults(context)
            }

            loadInternal()
            setupFileObserver()
        }
    }

    /**
     * 从 assets 解包默认 options.txt 到指定目录（覆盖已有文件）。
     失败时仅记录警告日志，不抛出异常。
     *
     * Unpacks the default options.txt from assets into the given directory
     * (overwriting an existing file). On failure, only a warning is logged;
     * no exception is thrown.
     */
    private fun File.createWithDefaults(context: Context) {
        runCatching {
            context.copyAssetFile(
                "game/options.txt",
                parentFile?.absolutePath ?: return,
                false
            )
        }.onFailure {
            Logger.warning(TAG, "Failed to unpack options.txt!", it)
        }
    }

    /**
     * 从 options.txt 重新加载选项到缓存：
     - 逐行解析 `key:value`（以第一个 `:` 为分隔符，跳过无 `:` 的行）；
     - 清空旧缓存后写入新数据；
     - 翻转 [refreshKey] 通知 UI 刷新；
     - 解析失败时记录警告日志。
     *
     * Reloads options from options.txt into the cache:
     * - Parses `key:value` line by line (splitting on the first `:`,
     *   skipping lines without `:`);
     * - Clears the old cache and writes the new data;
     * - Toggles [refreshKey] to notify the UI to refresh;
     * - Logs a warning on parse failure.
     */
    private fun loadInternal() {
        val optionsFile = getOptionsFile()
        runCatching {
            val newMap = optionsFile.readLines()
                .mapNotNull { line ->
                    line.indexOf(':').takeIf { it > 0 }?.let { idx ->
                        line.take(idx) to line.substring(idx + 1)
                    }
                }.toMap()

            parameterMap.clear()
            parameterMap.putAll(newMap)

            _refreshKey.update { it.not() }
        }.onFailure {
            Logger.warning(TAG, "Failed to load options!", it)
        }
    }

    /**
     * 设置单个字符串选项。
     *
     * Sets a single string option.
     */
    fun set(key: String, value: String) = parameterMap.put(key, value)

    /**
     * 设置列表型选项：将列表序列化为 `["a","b",...]` 形式后存储。
     *
     * Sets a list option: serializes the list into `["a","b",...]` form
     * before storing.
     */
    fun set(key: String, value: List<String>) {
        set(key, value.joinToString(prefix = "[", postfix = "]") { "\"$it\"" })
    }

    /**
     * 获取单个选项的原始字符串值（不存在时返回 null）。
     *
     * Gets the raw string value of a single option (null when absent).
     */
    fun get(key: String): String? = parameterMap[key]

    /**
     * 获取列表型选项：
     - 去掉首尾的 `[` `]`；
     - 用引号感知的逗号拆分（[splitPreservingQuotes]）；
     - 去除每项首尾空白；
     - 不存在或为空时返回空列表。
     *
     * Gets a list option:
     * - Strips the surrounding `[` `]`;
     * - Splits by comma with quote awareness ([splitPreservingQuotes]);
     * - Trims each item;
     * - Returns an empty list when absent or blank.
     */
    fun getAsList(key: String): List<String> {
        val raw = get(key) ?: return emptyList()

        return raw
            .removeSurrounding("[", "]")
            .takeIf { it.isNotBlank() }
            ?.splitPreservingQuotes(',')
            ?.map { it.trim() }
            ?: emptyList()
    }

    /**
     * 判断选项是否存在。
     *
     * Checks whether an option exists.
     */
    fun containsKey(key: String): Boolean = parameterMap.containsKey(key)

    /**
     * 保存选项到文件（原子写）：
     - 在锁内执行，先暂停文件观察器避免写回触发重复加载；
     - 通过 [writeFileAtomically] 写临时文件再重命名；
     - 无论成功与否都恢复文件观察器。
     *
     * Saves options to the file (atomic write):
     * - Runs inside the lock, pausing the file observer first to avoid a
     *   write-back triggering a redundant reload;
     * - Writes a temp file then renames via [writeFileAtomically];
     * - Restores the file observer regardless of success.
     */
    fun save() {
        synchronized(lock) {
            getOptionsFile().takeIf { it.exists() }?.let { file ->
                try {
                    fileObserver?.stopWatching()
                    writeFileAtomically(file)
                } finally {
                    fileObserver?.startWatching()
                }
            }
        }
    }

    /**
     * 原子化写文件：
     - 先写入同目录下的 `<文件名>.tmp` 临时文件；
     - 成功后重命名覆盖目标文件（避免写一半被读到）；
     - 失败时记录错误日志并删除临时文件。
     *
     * Writes the file atomically:
     * - First writes a `<name>.tmp` temp file in the same directory;
     * - On success, renames it over the target file (avoiding a half-written
     *   file being read);
     * - On failure, logs an error and deletes the temp file.
     */
    private fun writeFileAtomically(targetFile: File) {
        val tempFile = File(targetFile.parent, "${targetFile.name}.tmp").apply {
            deleteOnExit()
        }

        runCatching {
            tempFile.writeText(
                parameterMap.entries.joinToString("\n") { "${it.key}:${it.value}" }
            )
            tempFile.renameTo(targetFile)
        }.onFailure {
            Logger.error(TAG, "Failed to save options.txt!", it)
            tempFile.delete()
        }
    }

    /**
     * 获取当前版本的 options.txt 文件路径。
     *
     * Gets the options.txt file path for the current version.
     */
    private fun getOptionsFile() = File(version.getGameDir(), "options.txt")

    /**
     * 启动（或重启）文件观察器。
     *
     * Starts (or restarts) the file observer.
     */
    private fun setupFileObserver() {
        fileObserver?.stopWatching()
        fileObserver = createPlatformFileObserver().apply {
            startWatching()
        }
    }

    /**
     * 按平台版本创建文件观察器：
     - Android Q（API 29）及以上：用文件对象构造（推荐方式）；
     - 低版本：用绝对路径构造（旧 API）。
     两者都在检测到 MODIFY 事件时加锁重新加载选项。
     *
     * Creates the file observer based on the platform version:
     * - Android Q (API 29) and above: constructed with a File object
     *   (the recommended way);
     * - Lower versions: constructed with an absolute path (legacy API).
     * Both reload the options under the lock when a MODIFY event is
     * detected.
     */
    @Suppress("DEPRECATION")
    private fun createPlatformFileObserver(): FileObserver {
        val observeTarget = getOptionsFile()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(observeTarget, MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    if (event and MODIFY != 0) {
                        synchronized(lock) {
                            loadInternal()
                        }
                    }
                }
            }
        } else {
            object : FileObserver(observeTarget.absolutePath, MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    if (event and MODIFY != 0) {
                        synchronized(lock) {
                            loadInternal()
                        }
                    }
                }
            }
        }
    }
}
