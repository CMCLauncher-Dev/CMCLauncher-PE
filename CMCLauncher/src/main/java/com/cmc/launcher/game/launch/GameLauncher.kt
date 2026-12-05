package com.cmc.launcher.game.launch

import android.app.Activity
import android.os.Build
import android.os.Parcelable
import android.widget.Toast
import androidx.annotation.Keep
import androidx.compose.ui.unit.IntSize
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.R
import com.cmc.launcher.ZLApplication
import com.cmc.launcher.bridge.LoggerBridge.appendInfo
import com.cmc.launcher.bridge.LoggerBridge.appendTitle
import com.cmc.launcher.bridge.ZLBridge
import com.cmc.launcher.context.readAssetFile
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.AccountType
import com.cmc.launcher.game.account.offline.OfflineYggdrasilServer
import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.download.game.parseLibraryComponents
import com.cmc.launcher.game.multirt.Runtime
import com.cmc.launcher.game.multirt.RuntimesManager
import com.cmc.launcher.game.plugin.Plugin
import com.cmc.launcher.game.plugin.driver.DriverPluginManager
import com.cmc.launcher.game.plugin.renderer.RendererPluginManager
import com.cmc.launcher.game.renderer.ConfigurableRenderer
import com.cmc.launcher.game.renderer.RendererLaunchConfig
import com.cmc.launcher.game.renderer.Renderers
import com.cmc.launcher.game.renderer.getSfpewLibraryPath
import com.cmc.launcher.game.renderer.isSfpewEnabledFor
import com.cmc.launcher.game.renderer.prepareRendererLaunchConfig
import com.cmc.launcher.game.support.touch_controller.ControllerProxy
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionInfoParser
import com.cmc.launcher.game.versioninfo.models.GameManifest
import com.cmc.launcher.path.LibPath
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.game.version.installed.GraphicsApi
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.device.Architecture
import com.cmc.launcher.utils.file.child
import com.cmc.launcher.utils.file.ensureDirectorySilently
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.string.isEqualTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext

private const val TAG = "GameLauncher"

// 游戏配置目录名
// Game configuration directory name
private const val GAME_CONFIG_DIR = "config"
// FML 配置目录（与游戏配置目录相同）
// FML configuration directory (same as the game configuration directory)
private const val FML_CONFIG_DIR = GAME_CONFIG_DIR
// FML 配置文件名
// FML configuration file name
private const val FML_CONFIG_FILE = "fml.toml"
// FML 早期窗口控制键
// FML early window control key
private const val FML_KEY_EARLY_WINDOW = "earlyWindowControl"
// FML 版本检查键
// FML version check key
private const val FML_KEY_VERSION_CHECK = "versionCheck"
// Forge 启动画面配置文件名
// Forge splash screen configuration file name
private const val SPLASH_CONFIG_FILE = "splash.properties"
// 启动画面启用键
// Splash screen enable key
private const val SPLASH_KEY_ENABLED = "enabled"

/**
 * 启动配置：描述一次游戏启动所需的最小信息。
 *
 * 包含目标游戏版本（[Version]）与登录账号（[Account]）。
 * 实现 [Parcelable] 以便通过 Intent 传递给 [GameService] 等组件。
 *
 * Launch configuration: the minimal information required for one game launch.
 *
 * Contains the target game version ([Version]) and the login account ([Account]).
 * Implements [Parcelable] so it can be passed via Intent to components such as [GameService].
 */
@Keep
@Parcelize
class LaunchConfig(
    val version: Version,
    val account: Account,
): Parcelable

/**
 * 游戏启动器：负责把一次 Minecraft 启动的所有准备工作串起来。
 *
 * 主要职责：
 * 1. 解析版本清单（GameManifest），必要时继承父版本；
 * 2. 选择并校验渲染器（Renderer），准备渲染器环境变量；
 * 3. 选择 Java 运行时（可自动挑选满足版本要求的 JRE）；
 * 4. 组装 JVM 参数、环境变量、工作目录；
 * 5. 处理 Forge/NeoForge 相关配置（splash、early window、版本检查）；
 * 6. 最终调用 [Launcher.launchJvm] 启动游戏进程。
 *
 * Game launcher: orchestrates all the preparation work for one Minecraft launch.
 *
 * Main responsibilities:
 * 1. Parse the version manifest (GameManifest), inheriting from the parent version if needed;
 * 2. Select and validate the renderer, and prepare renderer environment variables;
 * 3. Pick the Java runtime (can auto-select a JRE that satisfies the version requirement);
 * 4. Assemble JVM arguments, environment variables, and the working directory;
 * 5. Handle Forge/NeoForge related configuration (splash, early window, version check);
 * 6. Finally call [Launcher.launchJvm] to start the game process.
 */
class GameLauncher(
    private val activity: Activity,
    config: LaunchConfig,
    onExit: (code: Int, isSignal: Boolean) -> Unit,
    openPath: (folder: File) -> Unit
) : Launcher(onExit, openPath) {
    // 最终用于启动的完整版本清单（可能由继承构建而来）
    // The final full version manifest used for launch (may be built via inheritance)
    private lateinit var gameManifest: GameManifest
    // JNA 原生库目录（若版本依赖 JNA 且本地存在对应版本）
    // JNA native library directory (if the version depends on JNA and the matching version exists locally)
    private var jnaDir: File? = null
    // 可配置渲染器的启动配置（由 prepareRendererLaunchConfig 异步准备）
    // Launch configuration for a configurable renderer (prepared asynchronously by prepareRendererLaunchConfig)
    private var configuredRenderer: RendererLaunchConfig? = null
    // 离线 Yggdrasil 认证服务器，用于离线模式下的登录请求
    // Offline Yggdrasil auth server, used for login requests in offline mode
    private val offlineServer = OfflineYggdrasilServer(0)

    // 目标游戏版本
    // The target game version
    private val version = config.version
    // 实际使用的账号：若版本配置为离线登录，则强制转换为本地（离线）账号
    // The account actually used: if the version is configured for offline login, force-convert to a local (offline) account
    private val usingAccount = if (version.offlineAccountLogin) {

        config.account.copy(
            accountType = AccountType.LOCAL.tag
        )
    } else {
        config.account
    }

    /**
     * 退出时清理资源：停止离线认证服务器。
     *
     * Cleanup on exit: stop the offline auth server.
     */
    override fun exit() {
        offlineServer.stop()
    }

    /**
     * 启动游戏的主入口。
     *
     * 流程：
     1. 记录启动计时点（game_begin）；
     2. 校验/设置当前渲染器；
     3. 并行读取版本清单 JSON 与准备渲染器配置；
     4. 解析继承关系得到最终 [gameManifest]；
     5. 定位 JNA 目录、设置输入回调模式、确定自定义 JVM 参数与 Java 运行时；
     6. 初始化 LWJGL 组件后调用 [launchGame]。
     *
     * Main entry point for launching the game.
     *
     * Flow:
     1. Record launch timing marks (game_begin);
     2. Validate/set the current renderer;
     3. Read the version manifest JSON and prepare the renderer config in parallel;
     4. Resolve inheritance to obtain the final [gameManifest];
     5. Locate the JNA directory, set the input callback mode, and determine custom JVM args and the Java runtime;
     6. Initialize LWJGL components, then call [launchGame].
     */
    override suspend fun launch(screenSize: IntSize): Int {
        LaunchTiming.startIfNeeded()
        LaunchTiming.mark("game_begin")
        if (!Renderers.isCurrentRendererValid()) {
            Renderers.setCurrentRenderer(version.getRenderer())
        }
        val (manifest, rendererConfig) = coroutineScope {
            // 在 IO 线程异步准备渲染器启动配置
            // Prepare the renderer launch config asynchronously on the IO dispatcher
            val rendererJob = async(Dispatchers.IO) {
                (Renderers.getCurrentRenderer() as? ConfigurableRenderer)?.let { renderer ->
                    prepareRendererLaunchConfig(renderer, version)
                }
            }
            // 读取版本清单 JSON 文件
            // Read the version manifest JSON file
            val manifest = withContext(Dispatchers.IO) {
                GSON.fromJson(
                    File(version.getVersionPath(), "${version.getVersionName()}.json").readText(),
                    GameManifest::class.java
                )
            }
            manifest to rendererJob.await()
        }
        configuredRenderer = rendererConfig
        LaunchTiming.mark("prepared")
        // 客户端 jar：优先使用继承链上的 jar，否则使用本版本的 jar
        // Client jar: prefer the one from the inheritance chain, otherwise use this version's jar
        val clientJar = manifest.inheritsFrom?.let { inheritsFrom ->

            version.getInheritedClientJar(inheritsFrom)
        } ?: version.getClientJar()

        // 优先使用版本自带的启动清单（launchManifest），否则基于当前清单构建（含继承）
        // Prefer the version's carried launch manifest; otherwise build one from the current manifest (with inheritance)
        gameManifest = version.launchManifest?.let { json ->
            runCatching {
                GSON.fromJson(json, GameManifest::class.java)
            }.onFailure {
                Logger.warning(TAG, "Failed to parse the carried launch manifest", it)
            }.getOrNull()
        } ?: VersionInfoParser(version)
            .setManifest(manifest)
            .setInheriting()
            .build()

        // 若依赖 JNA，定位本地 JNA 原生库目录
        // If JNA is a dependency, locate the local JNA native library directory
        jnaDir = gameManifest.libraries?.find { library ->
            library.name.startsWith("net.java.dev.jna:jna:")
        }?.let { library ->
            parseLibraryComponents(library.name).version
        }?.let { jnaVersion ->
            File(LibPath.JNA, jnaVersion)
        }?.takeIf { it.exists() }

        // 若清单包含参数（即需要输入回调），启用输入栈队列模式
        // If the manifest contains arguments (i.e. input callbacks are needed), enable the input stack queue mode
        CallbackBridge.nativeSetUseInputStackQueue(gameManifest.arguments != null)

        // 自定义 JVM 参数：优先版本级设置，其次全局设置
        // Custom JVM args: prefer the version-level setting, then the global setting
        val customArgs = version.getJvmArgs().takeIf { it.isNotBlank() } ?: AllSettings.jvmArgs.getValue()
        val javaRuntime = getRuntime()

        printLauncherInfo(
            javaArguments = customArgs.takeIf { it.isNotEmpty() } ?: "NONE",
            javaRuntime = javaRuntime,
        )

        initLwjglComponent(activity, detectLwjglVersion(gameManifest))

        return launchGame(
            screenSize = screenSize,
            clientJar = clientJar,
            javaRuntime = javaRuntime,
            customArgs = customArgs,
        )
    }

    /**
     * 追加版本相关的 Java 系统属性（-D 参数）。
     *
     * - Forge 1.7.2：启用补丁版排序方式（修复旧版 Forge 的类加载问题）；
     * - JNA：设置 jna.boot.library.path 指向本地 JNA 库目录。
     *
     * Append version-related Java system properties (-D arguments).
     *
     * - Forge 1.7.2: enable the patched sorting method (fixes class loading issues in old Forge);
     * - JNA: set jna.boot.library.path to the local JNA library directory.
     */
    override fun MutableMap<String, String>.putJavaArgs() {
        val versionInfo = version.getVersionInfo()

        val is172 = (versionInfo?.minecraftVersion ?: "0.0").isEqualTo("1.7.2")
        if (is172 && versionInfo?.hasLoader(ModLoader.FORGE) == true) {
            Logger.debug(TAG, "Is Forge 1.7.2, use the patched sorting method.")
            put("sort.patch", "true")
        }

        jnaDir?.let { dir ->
            val dirPath = dir.absolutePath
            put("jna.boot.library.path", dirPath)
        }
    }

    /**
     * 游戏工作目录（chdir 目标）：版本的游戏目录。
     *
     * Game working directory (chdir target): the version's game directory.
     */
    override fun chdir(): String {
        return version.getGameDir().absolutePath
    }

    /**
     * 用户主目录（user.home）：版本的游戏主目录。
     *
     * User home directory (user.home): the version's game home.
     */
    override fun getMinecraftPath(): String = version.getGameHome()

    /**
     * 最新日志文件路径。
     *
     * Path of the latest log file.
     */
    override fun getLogFile(): File = version.getLatestLog()

    /**
     * 构建游戏进程的环境变量。
     *
     * 在基类环境基础上追加：
     * - DRIVER_PATH：驱动插件路径；
     * - JSP：Java 声音补丁库（Java 11+）；
     * - 各 Mod 加载器的环境开关（如 Forge/Fabric）；
     * - 渲染器相关环境变量（见 [setRendererEnv]）；
     * - ZALITH_VERSION_CODE：启动器版本码；
     * - XDG_DATA_HOME：lwjgl3ify 场景下的数据目录。
     *
     * Build the environment variables for the game process.
     *
     * On top of the base environment, append:
     * - DRIVER_PATH: driver plugin path;
     * - JSP: Java sound patch library (Java 11+);
     * - Environment switches for each mod loader (e.g. Forge/Fabric);
     * - Renderer-related environment variables (see [setRendererEnv]);
     * - ZALITH_VERSION_CODE: launcher version code;
     * - XDG_DATA_HOME: data directory for the lwjgl3ify scenario.
     */
    override fun initEnv(screenSize: IntSize): MutableMap<String, String> {
        val envMap = super.initEnv(screenSize)

        envMap["DRIVER_PATH"] = DriverPluginManager.getDriver(version.getDriver()).path

        checkAndUsedJSPH(envMap, runtime)
        version.getVersionInfo()?.loaderInfos?.forEach { info ->
            info.getLoaderEnvKey()?.let { loaderKey ->
                envMap[loaderKey] = "1"
            }
        }
        if (Renderers.isCurrentRendererValid()) {
            setRendererEnv(envMap, version, configuredRenderer)
        }
        envMap["ZALITH_VERSION_CODE"] = BuildConfig.VERSION_CODE.toString()

        // lwjgl3ify 需要 XDG_DATA_HOME 指向游戏目录下的 .local/share
        // lwjgl3ify requires XDG_DATA_HOME to point to .local/share under the game directory
        if (File(version.getGameDir(), "config/lwjgl3ify.cfg").isFile()) {
            val xdgDataHome = File(version.getGameDir(), ".local/share")
            if (!xdgDataHome.isDirectory) xdgDataHome.mkdirs()
            envMap["XDG_DATA_HOME"] = xdgDataHome.absolutePath
        }
        return envMap
    }

    /**
     * 加载渲染器动态库。
     *
     * 先加载渲染器插件自带的库，再加载渲染器主库；
     * 主库加载失败时尝试在 LD_LIBRARY_PATH 中查找。
     *
     * Load the renderer shared libraries.
     *
     * First load the libraries bundled with the renderer plugin, then the renderer's main library;
     * if loading the main library fails, try to find it in LD_LIBRARY_PATH.
     */
    override fun dlopenEngine() {
        super.dlopenEngine()
        appendTitle("DLOPEN Renderer")

        RendererPluginManager.selectedRendererPlugin?.let { renderer ->
            val libs by renderer.getDlopenLibrary()
            libs.forEach { libPath ->
                ZLBridge.dlopen(libPath)
            }
        }

        val rendererLib = getRendererLibrary() ?: return
        if (!ZLBridge.dlopen(rendererLib) && !ZLBridge.dlopen(findInLdLibPath(rendererLib))) {
            Logger.error(TAG, "Failed to load renderer $rendererLib")
        }
    }

    /**
     * 追加最终的用户级 JVM 参数。
     *
     * 在基类（内存分配等）基础上，若渲染器有效则追加
     * -Dorg.lwjgl.opengl.libname 指定 LWJGL 使用的 OpenGL 库。
     *
     * Append the final user-level JVM arguments.
     *
     * On top of the base class (memory allocation, etc.), if the renderer is valid,
     * append -Dorg.lwjgl.opengl.libname to specify the OpenGL library used by LWJGL.
     */
    override fun progressFinalUserArgs(args: MutableList<String>, ramAllocation: Int) {
        super.progressFinalUserArgs(args, version.getRamAllocation(activity))
        if (Renderers.isCurrentRendererValid()) {
            args.add("-Dorg.lwjgl.opengl.libname=${getGameRendererLibrary(version, configuredRenderer)}")
        }
    }

    /**
     * 执行实际的游戏启动。
     *
     * 步骤：
     1. 强制加载指定 Java 运行时；
     2. 禁用 Forge 启动画面（1.12.2 及以下）；
     3. NeoForge：配置 FML 早期窗口（Vulkan 下禁用）并禁用版本检查；
     4. 构建 [LaunchArgs] 并生成完整 JVM 参数列表；
     5. 按需启动触控代理（ControllerProxy）；
     6. 调用 [launchJvm] 启动 JVM。
     *
     * Perform the actual game launch.
     *
     * Steps:
     1. Force-load the specified Java runtime;
     2. Disable the Forge splash screen (1.12.2 and below);
     3. NeoForge: configure the FML early window (disabled under Vulkan) and disable the version check;
     4. Build [LaunchArgs] and generate the full JVM argument list;
     5. Start the touch proxy (ControllerProxy) if needed;
     6. Call [launchJvm] to start the JVM.
     */
    private suspend fun launchGame(
        screenSize: IntSize,
        clientJar: File,
        javaRuntime: String,
        customArgs: String
    ): Int {
        val runtime = RuntimesManager.forceReload(javaRuntime)
        LaunchTiming.mark("runtime")

        val gameDirPath = version.getGameDir()

        disableSplash(gameDirPath)

        if (version.getVersionInfo()?.hasLoader(ModLoader.NEOFORGE) == true) {
            val vulkan = AllSettings.graphicsApi.state == GraphicsApi.VULKAN
            configureFmlEarlyWindow(gameDirPath, vulkan)
            disableFmlVersionCheck(gameDirPath)
        }

        this.runtime = runtime
        val launchArgs = LaunchArgs(
            runtimeLibraryPath = getRuntimeLibraryPath(),
            account = usingAccount,
            offlineServer = offlineServer,
            gameDirPath = gameDirPath,
            version = version,
            clientJar = clientJar,
            gameManifest = gameManifest,
            lwjglVersion = lwjglVersion,
            runtime = runtime,
            readAssetsFile = { path -> activity.readAssetFile(path) },
            getCacioJavaArgs = { isJava8 ->
                getCacioJavaArgs(screenSize, isJava8)
            }
        ).getAllArgs()
        LaunchTiming.mark("args")

        tryStartTouchProxy()

        return launchJvm(
            context = activity,
            jvmArgs = launchArgs,
            userHome = version.getGameHome(),
            userArgs = customArgs,
            screenSize = screenSize
        )
    }

    /**
     * 运行时库搜索路径：在基类路径基础上追加 JNA 目录（若存在）。
     *
     * Runtime library search path: append the JNA directory (if present) to the base path.
     */
    override fun getRuntimeLibraryPath(): String {
        val parent = super.getRuntimeLibraryPath()
        return jnaDir?.absolutePath?.let { dirPath ->
            "$parent:$dirPath"
        } ?: parent
    }

    /**
     * 若版本启用了触控代理，则启动 ControllerProxy（震动反馈等）。
     *
     * If the version has the touch proxy enabled, start ControllerProxy (vibration feedback, etc.).
     */
    private fun tryStartTouchProxy() {
        if (version.enableTouchProxy) {
            ControllerProxy.startProxy(
                context = activity,
                vibrateDuration = version.getTouchVibrateDuration(),
                vibrateKind = version.getTouchVibrateKind(),
            )
        }
    }

    /**
     * 向日志面板打印启动信息（启动器版本、设备信息、渲染器、版本、路径、账号等）。
     *
     * Print launch information to the log panel (launcher version, device info, renderer, version, paths, account, etc.).
     */
    private fun printLauncherInfo(
        javaArguments: String,
        javaRuntime: String,
    ) {
        var mcInfo = version.getVersionName()
        version.getVersionInfo()?.let { info -> mcInfo = info.getInfoString() }
        val renderer = Renderers.getCurrentRenderer()

        appendTitle("Launch Minecraft")
        appendInfo("Launcher version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendInfo("Architecture: ${Architecture.archAsString(ZLApplication.DEVICE_ARCHITECTURE)}")
        appendInfo("Device model: ${Build.MANUFACTURER}, ${Build.MODEL}")
        appendInfo("API version: ${Build.VERSION.SDK_INT}")
        appendInfo("Renderer: ${renderer.getRendererName()}")
        renderer.getRendererSummary()?.let { summary ->
            appendInfo("Renderer Summary: $summary")
        }
        appendInfo("Selected Minecraft version: ${version.getVersionName()}")
        appendInfo("Minecraft Info: $mcInfo")
        appendInfo("Game Path: ${version.getGameDir().absolutePath} (Isolation: ${version.isIsolation()})")
        appendInfo("Custom Java arguments: $javaArguments")
        appendInfo("Java Runtime: $javaRuntime")
        appendInfo("Account: ${usingAccount.username} (${usingAccount.accountType})")
    }

    /**
     * 确定本次启动使用的 Java 运行时名称。
     *
     * 优先级：
     1. 版本级指定的运行时（非空则直接返回）；
     2. 全局设置中的运行时；
     3. 若开启“自动挑选运行时”，则根据加载器/清单要求的 Java 版本
     *    （Babric 需要 17，否则取清单 javaVersion，默认 8）挑选最近的 JRE；
     *    挑选失败时弹出 Toast 提示。
     *
     * Determine the Java runtime name used for this launch.
     *
     * Priority:
     1. The version-level runtime (returned directly if non-empty);
     2. The runtime from global settings;
     3. If "auto pick runtime" is enabled, pick the nearest JRE based on the Java version
     *    required by the loader/manifest (Babric needs 17, otherwise the manifest javaVersion, default 8);
     *    show a Toast if picking fails.
     */
    private fun getRuntime(): String {
        val versionRuntime = version.getJavaRuntime().takeIf { it.isNotEmpty() } ?: ""
        if (versionRuntime.isNotEmpty()) return versionRuntime

        val runtime = AllSettings.javaRuntime.getValue()
        val pickedRuntime = RuntimesManager.loadRuntime(runtime)

        if (AllSettings.autoPickJavaRuntime.getValue()) {
            val loaderInfo = version.getVersionInfo()?.primaryLoader

            val targetJavaVersion = when (loaderInfo?.loader) {
                ModLoader.BABRIC -> 17
                else -> gameManifest.javaVersion?.majorVersion ?: 8
            }
            if (pickedRuntime.javaVersion == 0 || pickedRuntime.javaVersion < targetJavaVersion) {
                val runtime0 = RuntimesManager.getNearestJreName(targetJavaVersion)
                if (runtime0 != null) {
                    return runtime0
                } else {
                    activity.runOnUiThread {
                        Toast.makeText(activity, activity.getString(R.string.game_auto_pick_runtime_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        return runtime
    }

    /**
     * 禁用 Forge（1.12.2 及以下）的启动画面。
     *
     * 通过修改 config/splash.properties 中的 enabled=true 为 enabled=false 实现；
     * 文件不存在时不做处理（由 Forge 自行创建默认值）。
     *
     * Disable the Forge (1.12.2 and below) splash screen.
     *
     * Implemented by changing enabled=true to enabled=false in config/splash.properties;
     * if the file does not exist, do nothing (Forge will create the default value itself).
     */
    private fun disableSplash(dir: File) {
        File(dir, GAME_CONFIG_DIR).let { configDir ->
            if (configDir.ensureDirectorySilently()) {
                val forgeSplashFile = configDir.child(SPLASH_CONFIG_FILE)
                runCatching {
                    var forgeSplashContent = "$SPLASH_KEY_ENABLED=true"
                    if (forgeSplashFile.exists()) {
                        forgeSplashContent = forgeSplashFile.readText()
                    }
                    if (forgeSplashContent.contains("$SPLASH_KEY_ENABLED=true")) {
                        forgeSplashFile.writeText(
                            forgeSplashContent.replace("$SPLASH_KEY_ENABLED=true", "$SPLASH_KEY_ENABLED=false")
                        )
                    }
                }.onFailure {
                    Logger.warning(TAG, "Could not disable Forge 1.12.2 and below splash screen!", it)
                }
            } else {
                Logger.warning(TAG, "Failed to create the configuration directory")
            }
        }
    }

    /**
     * 配置 NeoForge 的 FML 早期加载窗口（earlyWindowControl）。
     *
     * [disable] 为 true 时（如 Vulkan 渲染下）将 earlyWindowControl 设为 false，
     * 否则设为 true。处理 fml.toml 不存在、键不存在、值已正确等情况。
     *
     * Configure NeoForge's FML early loading window (earlyWindowControl).
     *
     * When [disable] is true (e.g. under Vulkan rendering), set earlyWindowControl to false,
     * otherwise set it to true. Handles cases where fml.toml does not exist, the key is missing,
     * or the value is already correct.
     */
    private fun configureFmlEarlyWindow(dir: File, disable: Boolean) {
        writeFmlFlag(dir, FML_KEY_EARLY_WINDOW, !disable)
    }

    /**
     * 禁用 NeoForge 的 FML 版本检查（versionCheck）。
     *
     * 将 config/fml.toml 中的 versionCheck 设为 false，避免版本检查导致启动失败。
     *
     * Disable NeoForge's FML version check (versionCheck).
     *
     * Set versionCheck to false in config/fml.toml to avoid launch failures caused by the version check.
     */
    private fun disableFmlVersionCheck(dir: File) {
        writeFmlFlag(dir, FML_KEY_VERSION_CHECK, false)
    }

    /**
     * 把 config/fml.toml 里的布尔键改成指定值；
     * 键不存在时只在需要写入 false 的情况下追加（默认值为 true）。
     *
     * Set a boolean key in config/fml.toml;
     * when the key is missing only a false value is appended (the default is true).
     */
    private fun writeFmlFlag(dir: File, key: String, value: Boolean) {
        File(dir, FML_CONFIG_DIR).let { configDir ->
            if (!configDir.ensureDirectorySilently()) {
                Logger.warning(TAG, "Failed to create the FML configuration directory")
                return@let
            }
            val fmlToml = configDir.child(FML_CONFIG_FILE)
            val target = value.toString()
            runCatching {
                // 文件不存在时：仅在需要写入 false 时创建（默认值为 true，无需显式写入）
                // If the file does not exist: only create it when writing false (the default is true, no need to write explicitly)
                if (!fmlToml.isFile) {
                    if (!value) fmlToml.writeText("$key = $target\n")
                    return@runCatching
                }
                // 读取所有行，查找目标键所在的行
                // Read all lines and find the line containing the target key
                val lines = fmlToml.readLines()
                val keyLine = lines.firstOrNull { it.trim().startsWith(key) }
                // 键不存在时：仅在需要写入 false 时追加到文件头部
                // If the key is missing: only prepend it to the file when writing false
                if (keyLine == null) {
                    if (!value) {
                        fmlToml.writeText(
                            lines.joinToString(separator = "\n", prefix = "$key = $target\n", postfix = "\n")
                        )
                    }
                    return@runCatching
                }
                // 解析当前值（去掉注释和引号），与目标值比较
                // Parse the current value (stripping comments and quotes) and compare with the target
                val current = keyLine.substringAfter('=').substringBefore('#').trim().trim('"', '\'')
                if (!current.equals(target, ignoreCase = true)) {
                    // 替换行中的布尔值（true→false 或 false→true）
                    // Replace the boolean value in the line (true→false or false→true)
                    val fixed = keyLine.replaceFirst(
                        Regex(if (value) "false" else "true", RegexOption.IGNORE_CASE),
                        target
                    )
                    fmlToml.writeText(
                        lines.joinToString(separator = "\n", postfix = "\n") { if (it == keyLine) fixed else it }
                    )
                }
            }.onFailure {
                Logger.warning(TAG, "Could not update $key in the FML configuration", it)
            }
        }
    }
}

/**
 * 若运行时为 Java 11+，检查并启用 Java 声音补丁（JSPH）。
 *
 * 在原生库目录中查找 libjsph17/libjsph21 前缀的库文件，
 * 找到则设置环境变量 JSP 指向 libjsphXX.so。
 *
 * If the runtime is Java 11+, check for and enable the Java Sound Patch (JSPH).
 *
 * Look for libraries prefixed with libjsph17/libjsph21 in the native library directory;
 * if found, set the environment variable JSP to point to libjsphXX.so.
 */
private fun checkAndUsedJSPH(envMap: MutableMap<String, String>, runtime: Runtime) {
    if (runtime.javaVersion < 11) return
    val dir = File(PathManager.DIR_NATIVE_LIB).takeIf { it.isDirectory } ?: return
    val jsphHome = if (runtime.javaVersion == 17) "libjsph17" else "libjsph21"
    dir.listFiles { _, name -> name.startsWith(jsphHome) }?.takeIf { it.isNotEmpty() }?.let {
        val libName = "${PathManager.DIR_NATIVE_LIB}/$jsphHome.so"
        envMap["JSP"] = libName
    }
}

/**
 * 设置渲染器相关的环境变量。
 *
 * 包括：
 * - SDL_OPENGL_LIBRARY / POJAV_RENDERER：渲染器标识；
 * - opengles2 渲染器：Mesa 的 LIBGL_* 系列选项；
 * - 可配置渲染器：合并其 environment 配置；
 * - POJAVEXEC_EGL / SDL_EGL_LIBRARY：EGL 库路径；
 * - SFPEW（SurfaceFlinger 像素交换窗口）：启用时重定向 OpenGL/EGL 库；
 * - Mesa 渲染器：LIB_MESA_NAME、着色器缓存目录；
 * - zink 驱动覆盖：强制使用 zink 并覆盖 GL/GLSL 版本；
 * - LIBGL_ES：根据渲染器标识或实际检测到的 GLES 版本确定。
 *
 * Set renderer-related environment variables.
 *
 * Includes:
 * - SDL_OPENGL_LIBRARY / POJAV_RENDERER: renderer identifier;
 * - opengles2 renderer: Mesa's LIBGL_* options;
 * - Configurable renderer: merge its environment configuration;
 * - POJAVEXEC_EGL / SDL_EGL_LIBRARY: EGL library path;
 * - SFPEW (SurfaceFlinger pixel exchange window): when enabled, redirect the OpenGL/EGL libraries;
 * - Mesa renderer: LIB_MESA_NAME and shader cache directory;
 * - zink driver override: force zink and override GL/GLSL versions;
 * - LIBGL_ES: determined from the renderer id or the actually detected GLES version.
 */
private fun setRendererEnv(
    envMap: MutableMap<String, String>,
    version: Version,
    configuredRenderer: RendererLaunchConfig?,
) {
    val renderer = Renderers.getCurrentRenderer()
    val rendererId = renderer.getRendererId()

    envMap["SDL_OPENGL_LIBRARY"] = rendererId

    if (rendererId.startsWith("opengles2")) {
        envMap["LIBGL_ES"] = "2"
        envMap["LIBGL_MIPMAP"] = "3"
        envMap["LIBGL_NOERROR"] = "1"
        envMap["LIBGL_NOINTOVLHACK"] = "1"
        envMap["LIBGL_NORMALIZE"] = "1"
    }

    if (renderer is ConfigurableRenderer) {
        envMap += checkNotNull(configuredRenderer) {
            "Renderer configuration has not been prepared"
        }.environment
    } else {
        envMap += renderer.getRendererEnv().value
    }

    renderer.getRendererEGL()?.let { eglName ->
        envMap["POJAVEXEC_EGL"] = eglName

        // EGL 库路径：绝对路径直接使用，否则拼接到原生库目录（插件则用插件目录）
        // EGL library path: use absolute paths directly, otherwise append to the native library directory (plugin directory for plugins)
        val eglPath = if (eglName.startsWith("/")) {

            eglName
        } else {

            val nativeLibPath = if (renderer is Plugin) {
                renderer.getNativeLibPath()
            } else {
                PathManager.DIR_NATIVE_LIB
            }
            "$nativeLibPath/$eglName"
        }
        if (eglPath.isNotEmpty() && File(eglPath).isFile()) {
            envMap["SDL_EGL_LIBRARY"] = eglPath
        }
    }

    envMap["POJAV_RENDERER"] = rendererId

    // SFPEW 启用时：将 OpenGL/EGL 库重定向到 SFPEW 库
    // When SFPEW is enabled: redirect the OpenGL/EGL libraries to the SFPEW library
    if (isSfpewEnabledFor(renderer, version, configuredRenderer)) {
        envMap["SFPEW_LAYER"] = "1"
        envMap["SFPEW_EGL"] = envMap["SDL_EGL_LIBRARY"]
            ?: envMap["POJAVEXEC_EGL"]
            ?: "libEGL.so"
        if (version.isSfpewRelaxedContextEnabled()) {
            envMap["SFPEW_RELAXED_CONTEXT"] = "1"
        }
        val sfpewLibraryPath = getSfpewLibraryPath()
        envMap["SDL_OPENGL_LIBRARY"] = sfpewLibraryPath
        envMap["SDL_EGL_LIBRARY"] = sfpewLibraryPath
    }

    // 已选择渲染器插件时，后续 Mesa 相关设置由插件自行处理
    // When a renderer plugin is selected, the subsequent Mesa-related settings are handled by the plugin itself
    if (RendererPluginManager.selectedRendererPlugin != null) return

    if (renderer.mesaBased) {

        envMap["LIB_MESA_NAME"] = getRendererLibrary() ?: "null"
        envMap["MESA_GLSL_CACHE_DIR"] = PathManager.DIR_CACHE.absolutePath
    }

    // zink 驱动覆盖：用于在缺少原生 GL 驱动时通过 zink（LLVMpipe）渲染
    // zink driver override: used to render via zink (LLVMpipe) when no native GL driver is available
    if (renderer.needsZinkDriverOverride) {
        envMap["MESA_LOADER_DRIVER_OVERRIDE"] = "zink"
        envMap["MESA_GL_VERSION_OVERRIDE"] = "4.6"
        envMap["MESA_GLSL_VERSION_OVERRIDE"] = "460"
        envMap["force_glsl_extensions_warn"] = "true"
        envMap["allow_higher_compat_version"] = "true"
        envMap["allow_glsl_extension_directive_midshader"] = "true"
    }

    // 确定 LIBGL_ES：优先从渲染器标识解析，否则使用实际检测到的 GLES 版本
    // Determine LIBGL_ES: prefer parsing from the renderer id, otherwise use the actually detected GLES version
    if (!envMap.containsKey("LIBGL_ES")) {
        val declared = rendererId.removePrefix("opengles").substringBefore('_').toIntOrNull()
        if (declared != null) {
            envMap["LIBGL_ES"] = if (declared < 3) "2" else declared.toString()
        } else {
            val glesMajor = getDetectedVersion()
            Logger.info(TAG, "GLES version detected: $glesMajor")

            envMap["LIBGL_ES"] = if (glesMajor < 3) {

                "2"
            } else if (rendererId.startsWith("opengles")) {
                rendererId.replace("opengles", "").replace("_5", "")
            } else {

                "3"
            }
        }
    }
}

/**
 * 获取当前渲染器的动态库名称（渲染器无效时返回 null）。
 *
 * Get the current renderer's shared library name (returns null if the renderer is invalid).
 */
private fun getRendererLibrary(): String? {
    return if (!Renderers.isCurrentRendererValid()) null
    else Renderers.getCurrentRenderer().getRendererLibrary()
}

/**
 * 获取游戏实际使用的 OpenGL 库名称。
 *
 * SFPEW 启用时返回 SFPEW 库路径，否则返回渲染器库名称。
 *
 * Get the OpenGL library name actually used by the game.
 *
 * Returns the SFPEW library path when SFPEW is enabled, otherwise the renderer library name.
 */
private fun getGameRendererLibrary(version: Version, configuredRenderer: RendererLaunchConfig?): String? {
    if (!Renderers.isCurrentRendererValid()) return null
    val renderer = Renderers.getCurrentRenderer()
    return if (isSfpewEnabledFor(renderer, version, configuredRenderer)) {
        getSfpewLibraryPath()
    } else {
        renderer.getRendererLibrary()
    }
}

/**
 * 判断 EGL 扩展字符串中是否包含指定扩展名（按空格分隔的完整词匹配）。
 *
 * Check whether the EGL extension string contains the given extension name (whole-word match, space-separated).
 */
private fun hasExtension(extensions: String, name: String): Boolean {
    var start = extensions.indexOf(name)
    while (start >= 0) {

        val end = start + name.length
        if (end == extensions.length || extensions[end] == ' ') {
            return true
        }
        start = extensions.indexOf(name, end)
    }
    return false
}

// EGL 可渲染类型位标志（OpenGL ES 1/2/3）
// EGL renderable type bit flags (OpenGL ES 1/2/3)
private const val EGL_OPENGL_ES_BIT: Int = 0x0001
private const val EGL_OPENGL_ES2_BIT: Int = 0x0004
private const val EGL_OPENGL_ES3_BIT_KHR: Int = 0x0040

// 缓存检测到的 GLES 版本，避免重复查询 EGL
// Cache the detected GLES version to avoid querying EGL repeatedly
private var detectedGlesVersion: Int? = null

/**
 * 获取（带缓存的）检测到的 GLES 主版本号。
 *
 * Get the detected GLES major version (cached).
 */
private fun getDetectedVersion(): Int {
    detectedGlesVersion?.let { return it }
    val detected = detectGlesVersion()
    detectedGlesVersion = detected
    return detected
}

/**
 * 通过 EGL 接口检测设备支持的最高 OpenGL ES 版本。
 *
 * 遍历所有 EGLConfig，检查 EGL_RENDERABLE_TYPE 中的 ES3/ES2/ES1 位标志，
 * 返回最高支持的主版本号；失败时返回负数错误码（-1/-2/-3）。
 *
 * Detect the highest OpenGL ES version supported by the device via the EGL interface.
 *
 * Iterate over all EGLConfigs, check the ES3/ES2/ES1 bit flags in EGL_RENDERABLE_TYPE,
 * and return the highest supported major version; return a negative error code (-1/-2/-3) on failure.
 */
private fun detectGlesVersion(): Int {
    val egl = EGLContext.getEGL() as EGL10
    val display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
    val numConfigs = IntArray(1)
    if (egl.eglInitialize(display, null)) {
        try {
            val checkES3: Boolean = hasExtension(egl.eglQueryString(display, EGL10.EGL_EXTENSIONS), "EGL_KHR_create_context")
            if (egl.eglGetConfigs(display, null, 0, numConfigs)) {
                val configs = arrayOfNulls<EGLConfig>(
                    numConfigs[0]
                )
                if (egl.eglGetConfigs(display, configs, numConfigs[0], numConfigs)) {
                    var highestEsVersion = 0
                    val value = IntArray(1)
                    for (i in 0..<numConfigs[0]) {
                        if (egl.eglGetConfigAttrib(
                                display, configs[i],
                                EGL10.EGL_RENDERABLE_TYPE, value
                            )
                        ) {
                            if (checkES3 && ((value[0] and EGL_OPENGL_ES3_BIT_KHR) == EGL_OPENGL_ES3_BIT_KHR)) {
                                if (highestEsVersion < 3) highestEsVersion = 3
                            } else if ((value[0] and EGL_OPENGL_ES2_BIT) == EGL_OPENGL_ES2_BIT) {
                                if (highestEsVersion < 2) highestEsVersion = 2
                            } else if ((value[0] and EGL_OPENGL_ES_BIT) == EGL_OPENGL_ES_BIT) {
                                if (highestEsVersion < 1) highestEsVersion = 1
                            }
                        } else {
                            Logger.warning(TAG,
                                ("Getting config attribute with "
                                        + "EGL10#eglGetConfigAttrib failed "
                                        + "(" + i + "/" + numConfigs[0] + "): "
                                        + egl.eglGetError())
                            )
                        }
                    }
                    return highestEsVersion
                } else {
                    Logger.error(TAG,
                        "Getting configs with EGL10#eglGetConfigs failed: "
                                + egl.eglGetError()
                    )
                    return -1
                }
            } else {
                Logger.error(TAG,
                    "Getting number of configs with EGL10#eglGetConfigs failed: "
                            + egl.eglGetError()
                )
                return -2
            }
        } finally {
            egl.eglTerminate(display)
        }
    } else {
        Logger.error(TAG, "Couldn't initialize EGL.")
        return -3
    }
}
