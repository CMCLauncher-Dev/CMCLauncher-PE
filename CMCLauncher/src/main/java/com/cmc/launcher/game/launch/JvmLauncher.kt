package com.cmc.launcher.game.launch

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.compose.ui.unit.IntSize
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.cmc.launcher.R
import com.cmc.launcher.bridge.LoggerBridge
import com.cmc.launcher.game.multirt.Runtime
import com.cmc.launcher.game.multirt.RuntimesManager
import com.cmc.launcher.game.path.GamePathManager
import com.cmc.launcher.game.path.getGameHome
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.activities.runJar
import com.cmc.launcher.ui.theme.showThemed
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.string.getMessageOrToString
import com.cmc.launcher.utils.string.splitPreservingQuotes
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private const val TAG = "JvmLauncher"

// 非游戏场景（如运行 Jar）下固定使用的内存分配值（MB），
// 避免把用户为游戏设置的大内存直接套用到普通 JVM 进程上。
// Fixed RAM allocation (MB) used for non-game scenarios (e.g. running a Jar),
// so the user's game memory setting is not blindly applied to a plain JVM process.
private const val INSTALL_RAM_ALLOCATION = 512

/**
 * 通用 JVM 启动器：继承自 [Launcher]，用于启动任意 Java 程序（例如通过 URI 运行 Jar 包），
 * 而不是专门针对 Minecraft 的 [GameLauncher]。
 *
 * 主要职责：
 * - 根据 [JvmLaunchInfo] 中指定的 JRE 名称（或设置中的默认运行时）加载运行时；
 * - 组装 Cacio AWT 桥接所需的 JVM 参数与用户自定义参数；
 * - 在用户主目录下生成默认的 `launcher_profiles.json`（供部分 Java 程序读取）；
 * - 通过 [launchJvm] 真正拉起 JVM 进程并返回退出码。
 *
 * A generic JVM launcher: extends [Launcher] to start arbitrary Java programs
 * (e.g. running a Jar via a content URI), rather than the Minecraft-specific
 * [GameLauncher].
 *
 * Main responsibilities:
 * - Load the runtime based on the JRE name in [JvmLaunchInfo] (or the default
 *   runtime from settings);
 * - Assemble the Cacio AWT bridge JVM arguments plus user-defined arguments;
 * - Generate a default `launcher_profiles.json` under the user home directory
 *   (read by some Java programs);
 * - Actually spawn the JVM process via [launchJvm] and return the exit code.
 */
open class JvmLauncher(
    private val context: Context,
    private val jvmLaunchInfo: JvmLaunchInfo,
    onExit: (code: Int, isSignal: Boolean) -> Unit,
    openPath: (folder: File) -> Unit
) : Launcher(onExit, openPath) {
    // JVM 进程由外部（runJar 等）自行管理生命周期，这里不实现退出逻辑。
    // The JVM process lifecycle is managed externally (e.g. by runJar),
    // so no exit logic is implemented here.
    override fun exit() {}

    /**
     * 组装最终的用户参数：
     - 若 [JvmLaunchInfo.useUserJvm] 为 true（用户自定义 JVM 场景），
       使用用户实际设置的内存分配值；
     - 否则使用固定的 [INSTALL_RAM_ALLOCATION]（512MB），
       防止普通 Jar 程序占用过多内存。
     *
     * Assembles the final user arguments:
     * - If [JvmLaunchInfo.useUserJvm] is true (user-defined JVM scenario),
     *   the user's actual RAM allocation setting is used;
     * - Otherwise the fixed [INSTALL_RAM_ALLOCATION] (512MB) is used,
     *   preventing a plain Jar program from consuming too much memory.
     */
    override fun progressFinalUserArgs(args: MutableList<String>, ramAllocation: Int) {
        if (jvmLaunchInfo.useUserJvm) {
            super.progressFinalUserArgs(args, ramAllocation)
        } else {
            super.progressFinalUserArgs(args, INSTALL_RAM_ALLOCATION)
        }
    }

    /**
     * 启动流程入口：
     1. 在用户主目录下生成默认的 `launcher_profiles.json`；
     2. 初始化 LWJGL 组件（校验/下载，失败时抛出异常）；
     3. 通过 [getStartupNeeded] 解析出运行时与完整 JVM 参数列表；
     4. 调用 [launchJvm] 启动 JVM 进程，返回进程退出码。
     *
     * Entry point of the launch flow:
     * 1. Generate the default `launcher_profiles.json` under the user home;
     * 2. Initialize the LWJGL component (verify/download, throws on failure);
     * 3. Resolve the runtime and the full JVM argument list via [getStartupNeeded];
     * 4. Spawn the JVM process via [launchJvm] and return its exit code.
     */
    override suspend fun launch(screenSize: IntSize): Int {
        generateLauncherProfiles(jvmLaunchInfo.userHome)
        initLwjglComponent(context, 0)
        val (runtime, argList) = getStartupNeeded(screenSize)

        // 记录当前使用的运行时，供基类的后续逻辑（如日志、退出处理）使用。
        // Record the runtime in use, for later logic in the base class
        // (logging, exit handling, etc.).
        this.runtime = runtime

        return launchJvm(
            context = context,
            jvmArgs = argList,
            // 优先使用 JvmLaunchInfo 中指定的用户主目录，否则回退到游戏路径管理器。
            // Prefer the user home specified in JvmLaunchInfo,
            // falling back to the game path manager otherwise.
            userHome = jvmLaunchInfo.userHome ?: GamePathManager.getUserPath(),
            // 仅当 useUserJvm 为 true 时才附加用户在设置中填写的自定义 JVM 参数。
            // Only append the user's custom JVM arguments from settings
            // when useUserJvm is true.
            userArgs = if (jvmLaunchInfo.useUserJvm) {
                AllSettings.jvmArgs.getValue()
            } else {
                ""
            },
            screenSize = screenSize,
            useLocalLanguage = false
        )
    }

    /**
     * 返回 JVM 进程的工作目录：游戏主目录（如 `.minecraft`）。
     *
     * Returns the working directory of the JVM process: the game home
     * (e.g. `.minecraft`).
     */
    override fun chdir(): String {
        return getGameHome()
    }

    /**
     * 返回 JVM 启动日志文件位置（外部存储 files 目录下的 JVM 日志）。
     *
     * Returns the location of the JVM launch log file
     * (the JVM log under the external storage files directory).
     */
    override fun getLogFile(): File = File(
        PathManager.DIR_FILES_EXTERNAL, LogName.JVM.fileName
    )

    /**
     * 解析启动所需的运行时与 JVM 参数列表：
     1. 将 [JvmLaunchInfo.jvmArgs] 按引号感知的方式拆分为参数数组
    （保留带引号的参数为单个元素）；
     2. 若指定了 `jreName` 则强制加载该 JRE，否则加载设置中的默认运行时；
     3. 以 Cacio AWT 桥接参数为基础（Java 8 时会有额外处理），
       再追加用户参数，得到最终参数列表；
     4. 向日志桥接写入标题与完整参数，便于排查问题。
     *
     * Resolves the runtime and JVM argument list needed for startup:
     * 1. Split [JvmLaunchInfo.jvmArgs] into an argument array in a
     *    quote-aware way (quoted arguments stay as single elements);
     * 2. Force-load the specified `jreName` if present, otherwise load the
     *    default runtime from settings;
     * 3. Start from the Cacio AWT bridge arguments (with extra handling for
     *    Java 8), then append the user arguments to get the final list;
     * 4. Write the title and full argument list to the logger bridge
     *    for easier troubleshooting.
     */
    private fun getStartupNeeded(
        screenSize: IntSize
    ): Pair<Runtime, List<String>> {
        val args = jvmLaunchInfo.jvmArgs.splitPreservingQuotes()

        val runtime = jvmLaunchInfo.jreName?.let { jreName ->
            RuntimesManager.forceReload(jreName)
        } ?: run {
            RuntimesManager.forceReload(AllSettings.javaRuntime.getValue())
        }

        val argList: MutableList<String> = ArrayList(
            getCacioJavaArgs(screenSize, runtime.javaVersion == 8)
        ).apply {
            addAll(args)
        }

        LoggerBridge.appendTitle("Launch JVM")
        LoggerBridge.appendInfo("Java arguments: \r\n${argList.joinToString("\r\n")}")

        return Pair(runtime, argList)
    }
}

/**
 * 通过内容 URI 执行 Jar 文件：
 1. 将 URI 指向的内容流拷贝到缓存目录下的临时文件 `temp-jar.jar`
   （JVM 进程无法直接读取 content:// URI，必须先落盘）；
 2. 调用 [runJar] 启动该 Jar；
 3. 若打开输入流失败则抛出 IOException；
 4. 任何失败都会弹出统一的错误对话框。
 *
 * Executes a Jar file via a content URI:
 * 1. Copy the content pointed to by the URI into a temporary file
 *    `temp-jar.jar` under the cache directory (the JVM process cannot read
 *    content:// URIs directly, so it must be written to disk first);
 * 2. Launch the Jar via [runJar];
 * 3. Throw an IOException if opening the input stream fails;
 * 4. Any failure shows a unified error dialog.
 */
fun executeJarWithUri(activity: Activity, uri: Uri, jreName: String? = null) {
    runCatching {
        val cacheFile = File(PathManager.DIR_CACHE, "temp-jar.jar")
        activity.contentResolver.openInputStream(uri)?.use { contentStream ->
            FileOutputStream(cacheFile).use { fileOutputStream ->
                contentStream.copyTo(fileOutputStream)
            }
            runJar(activity, cacheFile, jreName, null)
        } ?: throw IOException("Failed to open content stream")
    }.onFailure { e ->
        finalErrorDialog(activity, e.getMessageOrToString())
    }
}

/**
 * 在 UI 线程弹出不可取消的错误对话框，展示错误信息；
 点击确认后关闭对话框并执行可选的 [onDismiss] 回调。
 *
 * Shows a non-cancelable error dialog on the UI thread displaying the error
 * message; after the user confirms, the dialog is dismissed and the optional
 * [onDismiss] callback is executed.
 */
private fun finalErrorDialog(
    activity: Activity,
    error: String,
    onDismiss: () -> Unit = {}
) {
    activity.runOnUiThread {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.generic_error)
            .setMessage(error)
            .setCancelable(false)
            .setPositiveButton(R.string.generic_confirm) { dialog, _ ->
                dialog.dismiss()
                onDismiss()
            }
            .showThemed()
    }
}

// 默认的 launcher_profiles.json 内容：
// 仅包含一个 "default" 配置档，指向 latest-release 版本。
// 部分 Java 程序（如某些 Mod 启动器）启动时会读取该文件，缺失可能导致异常。
// Default content of launcher_profiles.json:
// contains only a "default" profile pointing to the latest-release version.
// Some Java programs (e.g. certain mod launchers) read this file at startup;
// its absence may cause exceptions.
private val DEFAULT_LAUNCHER_PROFILES = """{"profiles":{"default":{"lastVersionId":"latest-release"}},"selectedProfile":"default"}""".trimIndent()

/**
 * 在用户主目录下生成默认的 `launcher_profiles.json`：
 - 目标路径为 `<userHome>/.minecraft/launcher_profiles.json`，
   若 userHome 为空则使用当前游戏路径；
 - 仅当文件不存在时创建（先确保父目录存在），并写入默认内容；
 - 任何失败只记录警告日志，不中断启动流程。
 *
 * Generates a default `launcher_profiles.json` under the user home:
 * - The target path is `<userHome>/.minecraft/launcher_profiles.json`;
 *   if userHome is null, the current game path is used;
 * - The file is created only if it does not exist (ensuring the parent
 *   directory exists first), then the default content is written;
 * - Any failure only logs a warning and does not interrupt the launch flow.
 */
private fun generateLauncherProfiles(userHome: String?) {
    runCatching {
        File(userHome?.let { "$it/.minecraft" } ?: GamePathManager.currentPath.value, "launcher_profiles.json").run {
            if (!exists()) {
                if (parentFile?.exists() == false) parentFile?.mkdirs()
                if (!createNewFile()) throw IOException("Failed to create launcher_profiles.json file!")
                writeText(DEFAULT_LAUNCHER_PROFILES)
                Logger.info(TAG, "The content has already been written! File Location: $absolutePath")
            }
        }
    }.onFailure {
        Logger.warning(TAG, "Unable to generate launcher_profiles.json file!", it)
    }
}
