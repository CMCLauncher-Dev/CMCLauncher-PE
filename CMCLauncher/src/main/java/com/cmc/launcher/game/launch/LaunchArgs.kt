package com.cmc.launcher.game.launch

import androidx.collection.ArrayMap
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.bridge.LoggerBridge
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.isAuthServerAccount
import com.cmc.launcher.game.account.isLocalAccount
import com.cmc.launcher.game.account.offline.OfflineYggdrasilServer
import com.cmc.launcher.game.multirt.Runtime
import com.cmc.launcher.game.path.getAssetsHome
import com.cmc.launcher.game.path.getLibrariesHome
import com.cmc.launcher.game.plugin.natives.NativePluginManager
import com.cmc.launcher.game.version.download.artifactToPath
import com.cmc.launcher.game.version.download.filterLibrary
import com.cmc.launcher.game.version.download.getLibraryReplacement
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionInfo
import com.cmc.launcher.game.versioninfo.models.GameManifest
import com.cmc.launcher.path.LibPath
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.ui.screens.content.elements.QuickPlay
import com.cmc.launcher.utils.file.child
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.ServerAddress
import com.cmc.launcher.utils.string.insertJSONValueList
import com.cmc.launcher.utils.string.isEmptyOrBlank
import com.cmc.launcher.utils.string.isLowerTo
import com.cmc.launcher.utils.string.isNotEmptyOrBlank
import com.cmc.launcher.utils.string.splitPreservingQuotes
import com.cmc.launcher.utils.string.toUnicodeEscaped
import java.io.File

private const val TAG = "LaunchArgs"

/**
 * 启动参数组装器：负责把一次游戏启动所需的全部命令行参数拼装起来。
 *
 * 最终参数由 [getAllArgs] 统一输出，内部按职责拆分为几部分：
 * - [getJavaArgs]：JVM 级参数（认证注入 javaagent、Cacio AWT 桥接参数、
 *   MIO 补丁器、Log4j 配置、客户端 Jar 路径、启动器品牌信息等）；
 * - [getMinecraftJVMArgs]：来自版本清单（GameManifest）的 `arguments.jvm`，
 *   经过变量替换与 classpath 修正；
 * - [getMinecraftClientArgs]：来自清单的 `arguments.game` / `minecraftArguments`，
 *   替换账号、资源、目录等占位变量；
 * - 快速游玩（Quick Play）参数：单人存档或多人服务器地址；
 * - 版本自定义游戏参数（`version.getGameArgs()`）。
 *
 * Launch argument assembler: responsible for assembling all command-line
 * arguments needed for a single game launch.
 *
 * The final arguments are produced by [getAllArgs], internally split by
 * responsibility:
 * - [getJavaArgs]: JVM-level arguments (auth-injection javaagent, Cacio AWT
 *   bridge args, MIO patcher, Log4j config, client Jar path, launcher brand
 *   info, etc.);
 * - [getMinecraftJVMArgs]: `arguments.jvm` from the version manifest
 *   (GameManifest), after variable substitution and classpath correction;
 * - [getMinecraftClientArgs]: `arguments.game` / `minecraftArguments` from the
 *   manifest, with account/assets/directory placeholders substituted;
 * - Quick Play arguments: singleplayer save or multiplayer server address;
 * - Version custom game arguments (`version.getGameArgs()`).
 */
class LaunchArgs(
    private val runtimeLibraryPath: String,
    private val account: Account,
    private val offlineServer: OfflineYggdrasilServer,
    private val gameDirPath: File,
    private val version: Version,
    private val clientJar: File,
    private val gameManifest: GameManifest,
    private val lwjglVersion: Int,
    private val runtime: Runtime,
    private val readAssetsFile: (path: String) -> String,
    private val getCacioJavaArgs: (isJava8: Boolean) -> List<String>
) {
    /**
     * 组装完整的启动参数列表，顺序为：
     1. JVM 级参数（[getJavaArgs]）；
     2. 清单中的 JVM 参数（[getMinecraftJVMArgs]）；
     3. 原生插件提供的 JVM 环境变量（NativePluginManager）；
     4. Java 9+ 的 JPMS 模块导出（`--add-exports`，按主类所在包推导）；
     5. 入口类：`mio.Wrapper`（MIO 启动包装器）+ 清单主类；
     6. 客户端参数（[getMinecraftClientArgs]）；
     7. 快速游玩参数（单人存档 / 服务器地址）；
     8. 版本自定义游戏参数。
     *
     * Assembles the complete launch argument list, in order:
     * 1. JVM-level arguments ([getJavaArgs]);
     * 2. Manifest JVM arguments ([getMinecraftJVMArgs]);
     * 3. JVM environment variables from native plugins (NativePluginManager);
     * 4. JPMS module exports for Java 9+ (`--add-exports`, derived from the
     *    main class's package);
     * 5. Entry classes: `mio.Wrapper` (MIO launch wrapper) + manifest main
     *    class;
     * 6. Client arguments ([getMinecraftClientArgs]);
     * 7. Quick Play arguments (singleplayer save / server address);
     * 8. Version custom game arguments.
     */
    fun getAllArgs(): List<String> {
        val argsList: MutableList<String> = ArrayList()

        argsList.addAll(getJavaArgs())
        argsList.addAll(getMinecraftJVMArgs())
        argsList.addAll(NativePluginManager.getJVMEnv())

        // Java 9+ 需要显式导出模块包，否则主类所在模块无法被反射访问。
        // 包名从主类全限定名中截取（去掉最后一个 "." 之后的类名）。
        // Java 9+ requires explicit module package exports, otherwise the
        // main class's module cannot be accessed via reflection.
        // The package name is derived from the main class's fully-qualified
        // name (stripping everything after the last ".").
        if (runtime.javaVersion > 8) {
            argsList.add("--add-exports")
            val pkg: String = gameManifest.mainClass.substring(0, gameManifest.mainClass.lastIndexOf("."))
            argsList.add("$pkg/$pkg=ALL-UNNAMED")
        }

        argsList.add("mio.Wrapper")
        argsList.add(gameManifest.mainClass)
        argsList.addAll(getMinecraftClientArgs())

        // 快速游玩（Quick Play）：
        // - 若版本设置了 quickPlaySingle（存档或服务器），优先使用它；
        // - 否则回退到版本记录的服务器 IP（getServerIp）。
        // Quick Play:
        // - If the version has quickPlaySingle (a save or server), prefer it;
        // - Otherwise fall back to the server IP recorded on the version
        //   (getServerIp).
        version.getVersionInfo()?.let { info ->
            val quickPlay = version.quickPlaySingle
            if (quickPlay != null) {
                when (quickPlay) {
                    is QuickPlay.Save -> {
                        if (quickPlay.saveName.isEmptyOrBlank()) return@let

                        if (info.quickPlay.isQuickPlaySingleplayer) {

                            // 存档名做 Unicode 转义，避免非 ASCII 字符在命令行中出问题。
                            // The save name is Unicode-escaped to avoid
                            // non-ASCII characters causing issues on the
                            // command line.
                            val saveName = quickPlay.saveName.toUnicodeEscaped()
                            argsList.apply {
                                add("--quickPlaySingleplayer")
                                add(saveName)
                            }
                        } else {
                            // 该版本不支持单人快速游玩，跳过并记录日志。
                            // This version does not support singleplayer Quick
                            // Play; skip and log it.
                            val msg = "Quick Play for singleplayer is not supported and has been skipped."
                            LoggerBridge.append(msg)
                            Logger.warning(TAG, msg)
                        }
                    }
                    is QuickPlay.Server -> {
                        argsList.addQuickPlayServer(
                            address = quickPlay.serverAddress,
                            quickPlay = info.quickPlay
                        )
                    }
                }
            } else {
                version.getServerIp()?.let { address ->
                    argsList.addQuickPlayServer(
                        address = address,
                        quickPlay = info.quickPlay
                    )
                }
            }
        }

        // 追加版本自定义的游戏参数（引号感知拆分，保留带引号的参数）。
        // Append the version's custom game arguments (quote-aware split,
        // preserving quoted arguments as single elements).
        argsList.addAll(version.getGameArgs().splitPreservingQuotes())

        return argsList
    }

    /**
     * 为参数列表追加快速游玩的服务器参数：
     1. 先解析服务器地址（支持 `host`、`host:port`、`http(s)://...` 等形式），
       解析失败则记录警告并放弃（自动进服功能不可用）；
     2. 若版本支持 `--quickPlayMultiplayer`，输出
       `--quickPlayMultiplayer host:port`（端口缺省时用默认端口）；
     3. 否则使用旧版参数形式 `--server host --port port`。
     *
     * Appends Quick Play server arguments to the argument list:
     * 1. Parse the server address first (supports `host`, `host:port`,
     *    `http(s)://...` forms); on parse failure, log a warning and give up
     *    (auto server join becomes unavailable);
     * 2. If the version supports `--quickPlayMultiplayer`, emit
     *    `--quickPlayMultiplayer host:port` (default port when missing);
     * 3. Otherwise use the legacy form `--server host --port port`.
     */
    private fun MutableList<String>.addQuickPlayServer(
        address: String,
        quickPlay: VersionInfo.QuickPlay
    ) {
        runCatching {
            ServerAddress.parse(address)
        }.onFailure {
            val msg = "Unable to resolve the server address: $address. The automatic server join feature is unavailable."
            LoggerBridge.append(msg)
            Logger.warning(TAG, msg, it)
        }.getOrNull()?.let { parsed ->
            val args = if (quickPlay.isQuickPlayMultiplayer) {
                // 地址未带端口（port < 0）时使用默认端口。
                // Use the default port when the address has no port
                // (port < 0).
                val port = if (parsed.port < 0) {
                    ServerAddress.DEFAULT_PORT
                } else {
                    parsed.port
                }

                listOf(
                    "--quickPlayMultiplayer",
                    "${parsed.getASCIIHost()}:$port"
                )
            } else {
                val port = parsed.port.takeIf { it >= 0 } ?: ServerAddress.DEFAULT_PORT
                listOf("--server", parsed.getASCIIHost(), "--port", port.toString())
            }

            addAll(args)
        }
    }

    /**
     * 构建 LWJGL 3 的 classpath：
     - 组件目录为 `components/lwjgl/<3.3.3|3.4.1>`（由 [lwjglVersionDir] 决定）；
     - 收集目录下所有 `.jar`，按 [lwjglJarOrder] 定义的顺序排序
       （核心 jar 在前，合并模块 jar 次之，lwjglx 最后）；
     - LWJGL 2 场景（版本值 1..299）不过滤 `lwjgl-lwjglx.jar`，
       LWJGL 3 场景则排除它。
     *
     * Builds the LWJGL 3 classpath:
     * - The component directory is `components/lwjgl/<3.3.3|3.4.1>`
     *   (decided by [lwjglVersionDir]);
     * - Collects all `.jar` files in the directory, sorted by the order
     *   defined in [lwjglJarOrder] (core jar first, merged-modules jar next,
     *   lwjglx last);
     * - For LWJGL 2 scenarios (version value 1..299) `lwjgl-lwjglx.jar` is
     *   not filtered out; for LWJGL 3 it is excluded.
     */
    private fun getLWJGL3ClassPath(): String {
        val versionDir = lwjglVersionDir(lwjglVersion)
        val dir = File(PathManager.DIR_COMPONENTS, "lwjgl/$versionDir")
        val isLwjgl2 = lwjglVersion in 1..299
        return dir.listFiles { file -> file.name.endsWith(".jar") }
            ?.sortedBy { file -> lwjglJarOrder(file.name, versionDir, isLwjgl2) }
            ?.filter { file -> isLwjgl2 || file.name != "lwjgl-lwjglx.jar" }
            ?.joinToString(":") { it.absolutePath }
            ?: ""
    }

    /**
     * LWJGL jar 的排序权重：
     - `lwjgl.jar`（核心）权重 0；
     - 合并模块 jar（`lwjgl-<版本>-merged-modules.jar`）权重 1；
     - 其他 jar 权重 2；
     - `lwjgl-lwjglx.jar` 权重 3（放最后）。
     *
     * Sort weights for LWJGL jars:
     * - `lwjgl.jar` (core) has weight 0;
     * - the merged-modules jar (`lwjgl-<version>-merged-modules.jar`) has
     *   weight 1;
     * - other jars have weight 2;
     * - `lwjgl-lwjglx.jar` has weight 3 (placed last).
     */
    private fun lwjglJarOrder(name: String, versionDir: String, isLwjgl2: Boolean): Int = when (name) {
        "lwjgl.jar" -> 0
        "lwjgl-$versionDir-merged-modules.jar" -> 1
        "lwjgl-lwjglx.jar" -> 3
        else -> 2
    }

    /**
     * 组装 JVM 级参数：
     1. 认证注入（按账号类型分支）：
        - 本地账号（离线）且带皮肤文件：启动内置离线 Yggdrasil 认证服务器，
          注入 AuthLib Injector 指向 `http://localhost:<port>`；
          启动失败则停止服务器并记录警告；
        - 认证服务器账号：若地址含 `auth.mc-user.com` 使用 NIDE-8 认证注入，
          否则使用 AuthLib Injector 指向该服务器地址；
     2. Cacio AWT 桥接参数（[getCacioJavaArgs]，Java 8 时不同）；
     3. MIO 库补丁器 javaagent；
     4. Log4j 配置：若版本目录下没有 `log4j2.xml`，从 assets 中按版本
       （1.12 及以下用 log4j-1.7 配置，否则用 1.12 配置）写入兜底配置；
     5. 客户端 Jar 路径、启动器品牌与版本等系统属性。
     *
     * Assembles JVM-level arguments:
     * 1. Auth injection (branched by account type):
     *    - Local (offline) account with a skin file: start the built-in
     *      offline Yggdrasil auth server and inject AuthLib Injector pointing
     *      to `http://localhost:<port>`; on failure, stop the server and log
     *      a warning;
     *    - Auth server account: if the address contains `auth.mc-user.com`,
     *      use NIDE-8 auth injection; otherwise use AuthLib Injector pointing
     *      to that server address;
     * 2. Cacio AWT bridge arguments ([getCacioJavaArgs], different for
     *    Java 8);
     * 3. MIO library patcher javaagent;
     * 4. Log4j configuration: if the version directory has no `log4j2.xml`,
     *    write a fallback config from assets (log4j-1.7 config for 1.12 and
     *    below, otherwise the 1.12 config);
     * 5. System properties such as the client Jar path, launcher brand and
     *    version.
     */
    private fun getJavaArgs(): List<String> {
        val argsList: MutableList<String> = ArrayList()

        if (account.isLocalAccount()) {
            if (account.hasSkinFile) {

                offlineServer.start()
                offlineServer.addCharacter(account)
                offlineServer.getPort()?.let { port ->
                    val msg = "Using offline Yggdrasil server on port $port"
                    LoggerBridge.append(msg)
                    Logger.info(TAG, msg)
                    argsList.add("-javaagent:${LibPath.AUTHLIB_INJECTOR.absolutePath}=http://localhost:$port")
                    argsList.add("-Dauthlibinjector.side=client")
                } ?: run {

                    val msg = "Failed to start offline Yggdrasil server!"
                    LoggerBridge.append(msg)
                    Logger.warning(TAG, msg)

                    offlineServer.stop()
                }
            }
        } else if (account.isAuthServerAccount()) {
            // mc-user 认证服务器使用专用的 NIDE-8 注入器，
            // 其余认证服务器使用通用 AuthLib Injector。
            // The mc-user auth server uses the dedicated NIDE-8 injector;
            // other auth servers use the generic AuthLib Injector.
            if (account.otherBaseUrl!!.contains("auth.mc-user.com")) {
                argsList.add("-javaagent:${LibPath.NIDE_8_AUTH.absolutePath}=${account.otherBaseUrl!!.replace("https://auth.mc-user.com:233/", "")}")
                argsList.add("-Dnide8auth.client=true")
            } else {
                argsList.add("-javaagent:${LibPath.AUTHLIB_INJECTOR.absolutePath}=${account.otherBaseUrl}")
                argsList.add("-Dauthlibinjector.side=client")
            }
        }

        argsList.addAll(getCacioJavaArgs(runtime.javaVersion == 8))

        argsList.add("-javaagent:${LibPath.MIO_LIB_PATCHER.absolutePath}")

        // Log4j 兜底配置：部分旧版本游戏自带 log4j2.xml，
        // 缺失时从 assets 按版本区间写入对应配置，避免日志系统初始化失败。
        // Log4j fallback config: some older game versions ship their own
        // log4j2.xml; when missing, write the matching config from assets by
        // version range to avoid log system initialization failure.
        val configFilePath = version.getVersionPath().child("log4j2.xml")
        if (!configFilePath.exists()) {
            val is7 = (version.getVersionInfo()?.minecraftVersion ?: "0.0").isLowerTo("1.12")
            runCatching {
                val content = if (is7) {
                    readAssetsFile("components/log4j-1.7.xml")
                } else {
                    readAssetsFile("components/log4j-1.12.xml")
                }
                configFilePath.writeText(content)
            }.onFailure {
                Logger.warning(TAG, "Failed to write fallback Log4j configuration autonomously!", it)
            }
        }
        argsList.add("-Dlog4j.configurationFile=${configFilePath.absolutePath}")
        argsList.add("-Dminecraft.client.jar=${clientJar.absolutePath}")
        argsList.add("-Dminecraft.launcher.brand=${BuildKeys.LAUNCHER_NAME}")
        argsList.add("-Dminecraft.launcher.version=${BuildConfig.VERSION_NAME}")

        return argsList
    }

    /**
     * 组装清单中的 JVM 参数（`arguments.jvm`）：
     1. 先构建完整的启动 classpath（LWJGL 组件 + MIO 启动包装器 +
        库依赖 + 客户端 Jar），用于替换清单中的 `${classpath}` 占位符；
     2. 准备变量映射表（classpath_separator、library_directory、
        version_name、natives_directory、启动器信息等）；
     3. 逐条处理清单 JVM 参数：
        - `-Djava.library.path=` 强制改写为运行时原生库目录；
        - `-DignoreList=` 追加当前版本 Jar 名；
        - netty/jna/lwjgl 的临时目录类参数改写为缓存目录；
        - `${classpath}` 占位符替换为实际 classpath（并标记 hasClasspath）；
     4. 通过 [insertJSONValueList] 做 `${var}` 变量替换；
     5. 若清单中没有 classpath 参数，则手动追加 `-cp <classpath>`。
     *
     * Assembles the manifest JVM arguments (`arguments.jvm`):
     * 1. First build the full launch classpath (LWJGL components + MIO launch
     *    wrapper + library dependencies + client Jar), used to replace the
     *    `${classpath}` placeholder in the manifest;
     * 2. Prepare the variable map (classpath_separator, library_directory,
     *    version_name, natives_directory, launcher info, etc.);
     * 3. Process each manifest JVM argument:
     *    - `-Djava.library.path=` is forcibly rewritten to the runtime native
     *      library directory;
     *    - `-DignoreList=` appends the current version Jar name;
     *    - netty/jna/lwjgl temp-directory arguments are rewritten to the
     *      cache directory;
     *    - the `${classpath}` placeholder is replaced with the actual
     *      classpath (and hasClasspath is set);
     * 4. Perform `${var}` substitution via [insertJSONValueList];
     * 5. If the manifest has no classpath argument, manually append
     *    `-cp <classpath>`.
     */
    private fun getMinecraftJVMArgs(): Array<String> {

        val varArgMap: MutableMap<String, String> = android.util.ArrayMap()
        val launchClassPath = buildList {
            add(getLWJGL3ClassPath())
            add(LibPath.MIO_LAUNCH_WRAPPER.absolutePath)
            putLaunchClassPath(gameManifest)
        }.joinToString(":")
        var hasClasspath = false

        varArgMap["classpath_separator"] = ":"
        varArgMap["library_directory"] = getLibrariesHome(version.getGameHome())
        varArgMap["version_name"] = gameManifest.id
        varArgMap["natives_directory"] = runtimeLibraryPath
        setLauncherInfo(varArgMap)

        // 单条 JVM 参数的处理逻辑（见函数 KDoc 第 3 步）。
        // Per-argument processing logic (see step 3 of the function KDoc).
        fun Any.processJvmArg(): String? = (this as? String)?.let { argument ->
            if (argument.startsWith("-Djava.library.path=")) {

                return@let $$"-Djava.library.path=${natives_directory}"
            }
            when {
                argument.startsWith("-DignoreList=") -> {
                    "$argument,${version.getVersionName()}.jar"
                }
                argument.contains("-Dio.netty.native.workdir") ||
                argument.contains("-Djna.tmpdir") ||
                argument.contains("-Dorg.lwjgl.system.SharedLibraryExtractPath") -> {

                    argument.replace($$"${natives_directory}", PathManager.DIR_CACHE.absolutePath)
                }
                argument == $$"${classpath}" -> {
                    hasClasspath = true
                    launchClassPath
                }
                else -> argument
            }
        }

        val jvmArgs = gameManifest.arguments?.jvm
            ?.mapNotNull { it.processJvmArg() }
            ?.toTypedArray()
            ?: emptyArray()

        val replacedArgs = insertJSONValueList(jvmArgs, varArgMap)
        return if (hasClasspath) {
            replacedArgs
        } else {

            replacedArgs + arrayOf("-cp", launchClassPath)
        }
    }

    /**
     * 将启动 classpath 追加到参数列表：
     - 先通过 [generateLibClasspath] 生成库依赖路径数组；
     - 跳过不存在的文件（记录 debug 日志）；
     - 最后追加客户端 Jar（若存在）。
     *
     * Appends the launch classpath to the argument list:
     * - First generate the library dependency path array via
     *   [generateLibClasspath];
     * - Skip non-existent files (logging at debug level);
     * - Finally append the client Jar (if it exists).
     */
    private fun MutableList<String>.putLaunchClassPath(gameManifest: GameManifest) {
        val classpath: Array<String> = generateLibClasspath(gameManifest)

        for (jarFile in classpath) {
            val jarFileObj = File(jarFile)
            if (!jarFileObj.exists()) {
                Logger.debug(TAG, "Ignored non-exists file: $jarFile")
                continue
            }
            add(jarFile)
        }
        if (clientJar.exists()) {
            add(clientJar.absolutePath)
        }
    }

    /**
     * 生成库依赖的 classpath 数组：
     - 使用 [LibSortFix] 对库做排序修正（处理清单中库顺序不稳定的问题）；
     - 仅纳入通过规则检查（OS 等）且非 native 的库；
     - 每个库经 [GameManifest.Library.progressLibrary] 解析出实际路径
       （含版本替换），再拼上库根目录。
     *
     * Generates the classpath array for library dependencies:
     * - Uses [LibSortFix] to correct library ordering (handling unstable
     *   library order in manifests);
     * - Only includes libraries that pass rule checks (OS, etc.) and are not
     *   native;
     * - Each library is resolved to its actual path (including version
     *   replacement) via [GameManifest.Library.progressLibrary], then
     *   prefixed with the libraries root directory.
     */
    private fun generateLibClasspath(gameManifest: GameManifest): Array<String> {
        val libSortFix = LibSortFix()
        val libs = LinkedHashMap<GameManifest.Library, String>()

        for (libItem in gameManifest.libraries) {
            if (!(GameManifest.Rule.checkRules(libItem.rules) && !libItem.isNative)) continue
            val path = libItem.progressLibrary() ?: continue
            with(libSortFix) {
                libs.insertLib(libItem, getLibrariesHome(version.getGameHome()) + "/" + path)
            }
        }

        return libs.values.toTypedArray<String>()
    }

    /**
     * 解析单个库的实际路径：
     1. 若该库被 [filterLibrary] 过滤（如与当前环境不兼容），返回 null；
     2. 通过 [artifactToPath] 把 Maven 坐标（`group:artifact:version`）
        转换为相对路径；
     3. 查询 [getLibraryReplacement] 是否存在版本替换规则
       （如某库需要锁定到特定版本），有则替换路径并记录 debug 日志。
     *
     * Resolves the actual path of a single library:
     * 1. If the library is filtered by [filterLibrary] (e.g. incompatible
     *    with the current environment), return null;
     * 2. Convert the Maven coordinate (`group:artifact:version`) to a
     *    relative path via [artifactToPath];
     * 3. Query [getLibraryReplacement] for a version replacement rule
     *    (e.g. a library that must be pinned to a specific version); if
     *    present, replace the path and log at debug level.
     */
    private fun GameManifest.Library.progressLibrary(): String? {
        if (filterLibrary()) return null

        var path = artifactToPath(this)

        val versionSegment = name.split(":").getOrNull(2) ?: return path
        val versionParts = versionSegment.split(".")

        getLibraryReplacement(name, versionParts)?.let { replacement ->
            Logger.debug(TAG, "Library ${this.name} has been changed to version ${replacement.newName.split(":").last()}")
            path = replacement.newPath
        }

        return path
    }

    /**
     * 组装客户端（游戏进程）参数：
     1. 准备变量映射表：认证信息（session/token/玩家名/UUID/XUID）、
        资源目录与索引、游戏目录、用户属性、用户类型、版本名等；
     2. 参数来源优先取清单的 `arguments.game`（新版清单格式），
        否则回退到旧版 `minecraftArguments` 字符串（按空格拆分并过滤空项）；
     3. 通过 [insertJSONValueList] 完成 `${var}` 变量替换后返回。
     *
     * Assembles the client (game process) arguments:
     * 1. Prepare the variable map: auth info (session/token/player name/
     *    UUID/XUID), assets directory and index, game directory, user
     *    properties, user type, version name, etc.;
     * 2. The argument source prefers the manifest's `arguments.game` (new
     *    manifest format), falling back to the legacy `minecraftArguments`
     *    string (split by spaces and empty items filtered out);
     * 3. Return after completing `${var}` substitution via
     *    [insertJSONValueList].
     */
    private fun getMinecraftClientArgs(): Array<String> {
        val varArgMap: MutableMap<String, String> = ArrayMap()
        varArgMap["auth_session"] = account.accessToken
        varArgMap["auth_access_token"] = account.accessToken
        varArgMap["auth_player_name"] = account.username
        varArgMap["auth_uuid"] = account.profileId.replace("-", "")
        varArgMap["auth_xuid"] = account.xUid ?: ""
        varArgMap["assets_root"] = getAssetsHome(version.getGameHome())
        varArgMap["assets_index_name"] = gameManifest.assetIndex.id
        varArgMap["game_assets"] = getAssetsHome(version.getGameHome())
        varArgMap["game_directory"] = gameDirPath.absolutePath
        varArgMap["user_properties"] = "{}"
        varArgMap["user_type"] = "msa"
        varArgMap["version_name"] = gameManifest.id

        setLauncherInfo(varArgMap)

        val minecraftArgs: MutableList<String> = ArrayList()
        gameManifest.arguments?.apply {

            game.forEach { if (it is String) minecraftArgs.add(it) }
        }

        return insertJSONValueList(
            splitAndFilterEmpty(
                gameManifest.minecraftArguments ?:
                minecraftArgs.toTypedArray().joinToString(" ")
            ), varArgMap
        )
    }

    /**
     * 向变量映射表写入启动器信息：
     - `launcher_name` / `launcher_version`：启动器品牌与版本；
     - `version_type`：优先使用版本自定义信息（如用户标注），
       否则使用清单中的类型（release/snapshot 等）。
     *
     * Writes launcher info into the variable map:
     * - `launcher_name` / `launcher_version`: launcher brand and version;
     * - `version_type`: prefers the version's custom info (e.g. user
     *   annotation), otherwise the type from the manifest
     *   (release/snapshot, etc.).
     */
    private fun setLauncherInfo(verArgMap: MutableMap<String, String>) {
        verArgMap["launcher_name"] = BuildKeys.LAUNCHER_NAME
        verArgMap["launcher_version"] = BuildConfig.VERSION_NAME
        verArgMap["version_type"] = version.getCustomInfo()
            .takeIf { it.isNotEmptyOrBlank() }
            ?: gameManifest.type
    }

    /**
     * 按空格拆分参数字符串并过滤空项（旧版 `minecraftArguments` 可能含多余空格）。
     *
     * Splits an argument string by spaces and filters out empty items
     * (the legacy `minecraftArguments` may contain extra spaces).
     */
    private fun splitAndFilterEmpty(arg: String): Array<String> {
        val list: MutableList<String> = ArrayList()
        arg.split(" ").forEach {
            if (it.isNotEmpty()) list.add(it)
        }
        return list.toTypedArray()
    }
}

/**
 * 从版本清单中检测 LWJGL 版本号：
 - 遍历库列表，匹配 `org.lwjgl.lwjgl:lwjgl:`（LWJGL 2）或
   `org.lwjgl:lwjgl:`（LWJGL 3）前缀；
 - 将版本号中的数字与点提取后转为整数（如 `3.3.3` -> 333，`2.9.4` -> 294）；
 - 返回值约定：200..999 表示 LWJGL 2.x，300..999 表示 LWJGL 3.x；
   未检测到时返回 0。
 *
 * Detects the LWJGL version from a version manifest:
 * - Iterates the library list, matching the `org.lwjgl.lwjgl:lwjgl:`
 *   (LWJGL 2) or `org.lwjgl:lwjgl:` (LWJGL 3) prefix;
 * - Extracts digits and dots from the version and converts to an integer
 *   (e.g. `3.3.3` -> 333, `2.9.4` -> 294);
 * - Return value convention: 200..999 means LWJGL 2.x, 300..999 means
 *   LWJGL 3.x; returns 0 when not detected.
 */
fun detectLwjglVersion(manifest: GameManifest): Int {
    for (lib in manifest.libraries) {
        val name = lib.name ?: continue
        val versionPrefix = when {
            name.startsWith("org.lwjgl.lwjgl:lwjgl:") -> "org.lwjgl.lwjgl:lwjgl:"
            name.startsWith("org.lwjgl:lwjgl:") -> "org.lwjgl:lwjgl:"
            else -> continue
        }
        val intVersion = name.substring(versionPrefix.length)
            .takeWhile { it.isDigit() || it == '.' }
            .filter { it != '.' }
            .toIntOrNull()
        if (intVersion != null && intVersion in 200..999) return intVersion
    }
    return 0
}

/**
 * 根据 LWJGL 版本整数选择组件目录名：
 - >= 341 使用 `3.4.1` 组件；
 - 否则使用 `3.3.3` 组件。
 *
 * Selects the component directory name based on the LWJGL version integer:
 * - >= 341 uses the `3.4.1` component;
 * - otherwise uses the `3.3.3` component.
 */
fun lwjglVersionDir(lwjglVersion: Int): String = if (lwjglVersion >= 341) "3.4.1" else "3.3.3"
