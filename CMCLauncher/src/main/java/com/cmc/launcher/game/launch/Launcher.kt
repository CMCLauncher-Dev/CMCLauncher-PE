package com.cmc.launcher.game.launch

import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.system.Os
import android.util.ArrayMap
import androidx.annotation.CallSuper
import androidx.compose.ui.unit.IntSize
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.bridge.LoggerBridge
import com.cmc.launcher.bridge.ZLBridge
import com.cmc.launcher.bridge.ZLNativeInvoker
import com.cmc.launcher.components.Components
import com.cmc.launcher.components.InstallableItem
import com.cmc.launcher.components.UnpackComponentsTask
import com.cmc.launcher.context.GlobalContext
import com.cmc.launcher.game.multirt.Runtime
import com.cmc.launcher.game.multirt.RuntimesManager
import com.cmc.launcher.game.path.getGameHome
import com.cmc.launcher.game.plugin.ffmpeg.FFmpegPluginManager
import com.cmc.launcher.game.plugin.natives.NativePluginManager
import com.cmc.launcher.game.plugin.renderer.RendererPluginManager
import com.cmc.launcher.path.LibPath
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.setting.getRamAllocation
import com.cmc.launcher.utils.device.Architecture
import com.cmc.launcher.utils.device.Architecture.ARCH_X86
import com.cmc.launcher.utils.device.Architecture.is64BitsDevice
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.getSystemDnsServerAddresses
import com.cmc.launcher.utils.string.splitPreservingQuotes
import com.oracle.dalvik.VMLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.TimeZone

private const val TAG = "Launcher"

/**
 * 游戏启动器抽象基类。
 *
 * 负责在 Android 上启动 Minecraft 的完整流程：
 * 初始化 LWJGL 组件、设置环境变量、dlopen 加载 Java 运行时与引擎库、
 * 组装 JVM 参数并最终通过 [VMLauncher.launchJVM] 启动虚拟机。
 *
 * 具体游戏版本（如 Forge、Fabric、OptiFine）通过继承本类并实现
 * [launch]、[chdir]、[getLogFile]、[exit] 等抽象方法来定制。
 *
 * Abstract base class for the game launcher.
 *
 * Responsible for the full flow of launching Minecraft on Android:
 * initializing the LWJGL component, setting environment variables,
 * dlopen-loading the Java runtime and engine libraries, assembling JVM
 * arguments, and finally starting the VM via [VMLauncher.launchJVM].
 *
 * Specific game versions (e.g. Forge, Fabric, OptiFine) customize the
 * behavior by extending this class and implementing the abstract methods
 * [launch], [chdir], [getLogFile] and [exit].
 */
abstract class Launcher(
    // 游戏退出回调：(退出码, 是否由信号触发)
    // Game exit callback: (exit code, whether triggered by a signal)
    val onExit: (code: Int, isSignal: Boolean) -> Unit,
    // 打开文件夹回调（用于在文件管理器中打开指定目录）
    // Callback to open a folder (in a file manager)
    val openPath: (folder: File) -> Unit
) {
    // 当前使用的 Java 运行时
    // The Java runtime in use
    lateinit var runtime: Runtime
        protected set

    // LWJGL 版本号（0 表示未初始化）
    // LWJGL version number (0 means not initialized)
    protected var lwjglVersion: Int = 0
        private set

    // LWJGL 原生库目录
    // LWJGL native library directory
    protected lateinit var lwjglNativesDir: String
        private set

    /**
     * 初始化 LWJGL 组件：记录版本号、计算原生库目录并校验组件完整性。
     *
     * Initializes the LWJGL component: records the version, computes the
     * native library directory and verifies component integrity.
     */
    protected suspend fun initLwjglComponent(context: Context, version: Int) {
        check(!::lwjglNativesDir.isInitialized) { "LWJGL component has already been initialized" }
        lwjglVersion = version
        lwjglNativesDir = File(
            PathManager.DIR_COMPONENTS,
            "lwjgl/${lwjglVersionDir(version)}/natives/${Architecture.archAsStringAndroid(Architecture.getDeviceArchitecture())}"
        ).absolutePath
        verifyLwjglNatives(context)
    }

    /**
     * 校验 LWJGL 组件的 SHA-1 完整性；校验失败时重新解压组件。
     *
     * Verifies the SHA-1 integrity of the LWJGL component; re-unpacks the
     * component when verification fails.
     */
    private suspend fun verifyLwjglNatives(context: Context) {
        val versionDir = lwjglVersionDir(lwjglVersion)
        val component = Components.entries.firstOrNull {
            it.component == "lwjgl/$versionDir"
        } ?: error("Unrecognized LWJGL component: lwjgl/$versionDir")
        val task = UnpackComponentsTask(context, component)

        withContext(Dispatchers.IO) {
            if (task.checkState() == InstallableItem.State.FINISHED) {
                LoggerBridge.appendInfo("LWJGL: LWJGL $versionDir passed SHA-1 verification")
                return@withContext
            }

            LoggerBridge.appendInfo("LWJGL: LWJGL $versionDir failed verification, re-unpacking the component now")
            task.run()
            check(task.checkState() == InstallableItem.State.FINISHED) {
                "LWJGL component failed SHA-1 verification after re-unpack: $versionDir"
            }
            LoggerBridge.appendInfo("LWJGL: LWJGL $versionDir passed SHA-1 verification after re-unpack")
        }
    }

    // 运行时主目录（懒加载）
    // Runtime home directory (lazy)
    private val runtimeHome: String by lazy {
        RuntimesManager.getRuntimeHome(runtime.name).absolutePath
    }

    // 获取 Java 主目录：JDK8 位于 jre 子目录，其他版本位于运行时根目录
    // Gets the Java home: JDK8 lives in the jre subdirectory, others in the runtime root
    private fun getJavaHome() = if (runtime.isJDK8) "$runtimeHome/jre" else runtimeHome

    // 启动游戏并返回退出码
    // Launches the game and returns the exit code
    abstract suspend fun launch(screenSize: IntSize): Int
    // 返回游戏工作目录
    // Returns the game working directory
    abstract fun chdir(): String
    // 返回游戏日志文件
    // Returns the game log file
    abstract fun getLogFile(): File
    // 退出游戏
    // Exits the game
    abstract fun exit()

    // 获取 Minecraft 游戏目录（子类可重写）
    // Gets the Minecraft game directory (overridable by subclasses)
    protected open fun getMinecraftPath(): String = getGameHome()

    /**
     * 启动 JVM 的通用流程：
     * 设置库路径与环境变量 → dlopen 加载 Java 运行时 → dlopen 加载引擎库 →
     * 组装参数并启动 Java 虚拟机。
     *
     * Generic JVM launch flow:
     * set library path and environment variables → dlopen the Java runtime →
     * dlopen the engine libraries → assemble arguments and start the JVM.
     */
    protected suspend fun launchJvm(
        context: Context,
        jvmArgs: List<String>,
        userHome: String,
        userArgs: String,
        screenSize: IntSize,
        useLocalLanguage: Boolean = true
    ): Int {
        ZLNativeInvoker.staticLauncher = this

        ZLBridge.setLdLibraryPath(getRuntimeLibraryPath())

        LoggerBridge.appendTitle("Env Map")
        setEnv(screenSize)

        LoggerBridge.appendTitle("DLOPEN Java Runtime")
        dlopenJavaRuntime()
        LaunchTiming.mark("java_runtime")

        dlopenEngine()
        LaunchTiming.mark("engine")

        return launchJavaVM(
            context = context,
            jvmArgs = jvmArgs,
            userHome = userHome,
            userArgs = userArgs,
            screenSize = screenSize,
            useLocalLanguage = useLocalLanguage
        )
    }

    /**
     * 组装最终 JVM 参数并启动虚拟机，返回退出码。
     * 启动前会记录参数日志（对 accessToken 参数做脱敏处理），
     * 并注册退出钩子、切换工作目录。
     *
     * Assembles the final JVM arguments and starts the VM, returning the
     * exit code. Before launch it logs the arguments (masking the
     * accessToken), registers the exit hook and changes the working
     * directory.
     */
    private suspend fun launchJavaVM(
        context: Context,
        jvmArgs: List<String>,
        userHome: String,
        userArgs: String,
        screenSize: IntSize,
        useLocalLanguage: Boolean
    ): Int {
        val args = getJavaArgs(
            userHome = userHome,
            userArgumentsString = userArgs,
            screenSize = screenSize,
            useLocalLanguage = useLocalLanguage
        ).toMutableList()
        progressFinalUserArgs(args)

        args.addAll(jvmArgs)
        args.add(0, "$runtimeHome/bin/java")

        LoggerBridge.appendTitle("JVM Args")
        val iterator = args.iterator()
        while (iterator.hasNext()) {
            val arg = iterator.next()
            if (arg.startsWith("--accessToken") && iterator.hasNext()) {
                // 脱敏处理：跳过 accessToken 的值
                // Masking: skip the value of accessToken
                iterator.next()
                LoggerBridge.appendInfo(arg)
                LoggerBridge.appendInfo("********************")
                continue
            }
            LoggerBridge.appendInfo(arg)
        }

        ZLBridge.setupExitMethod(context.applicationContext)
        ZLBridge.initializeGameExitHook()
        ZLBridge.chdir(chdir())

        LaunchTiming.mark("jvm_spawn")
        val exitCode = VMLauncher.launchJVM(args.toTypedArray())
        LaunchTiming.mark("jvm_exit")
        LoggerBridge.append("Java Exit code: $exitCode")
        return exitCode
    }

    // 子类可在此追加自定义 JVM 参数
    // Subclasses can append custom JVM arguments here
    protected open fun MutableMap<String, String>.putJavaArgs() {}

    /**
     * 构建 JVM 系统属性参数列表（-D 形式）。
     *
     * 包含 Java 运行时路径、LWJGL 库路径、窗口尺寸、DNS 配置、
     * 编码、安全加固（禁用 RMI/JNDI codebase）等大量属性。
     * 用户已显式指定的属性会覆盖默认值（默认值被跳过并记录日志）。
     *
     * Builds the list of JVM system property arguments (-D form).
     *
     * Includes Java runtime paths, LWJGL library paths, window size, DNS
     * configuration, encoding, security hardening (disabling RMI/JNDI
     * codebase) and many other properties. Properties explicitly set by the
     * user override the defaults (defaults are skipped and logged).
     */
    private fun getJavaArgs(
        userHome: String,
        userArgumentsString: String,
        screenSize: IntSize,
        useLocalLanguage: Boolean
    ): List<String> {
        val userArguments = userArgumentsString.splitPreservingQuotes().toMutableList()
        val resolvFile = ensureDNSConfig()

        val overridableArguments = mutableMapOf<String, String>().apply {
            put("java.home", getJavaHome())
            put("java.io.tmpdir", PathManager.DIR_CACHE.absolutePath)
            put("jna.boot.library.path", PathManager.DIR_NATIVE_LIB)
            put("user.home", userHome)
            if (useLocalLanguage) {
                put("user.language", System.getProperty("user.language") ?: "en")
                put("user.country", Locale.getDefault().country)
            }
            put("user.timezone", TimeZone.getDefault().id)
            put("os.name", "Linux")
            put("os.version", "Android-${Build.VERSION.RELEASE}")
            put("pojav.path.minecraft", getMinecraftPath())
            put("pojav.path.private.account", PathManager.DIR_DATA_BASES.absolutePath)
            put("org.lwjgl.vulkan.libname", "libvulkan.so")

            put("org.lwjgl.librarypath", lwjglNativesDir)
            put("glfwstub.windowWidth", screenSize.width.toString())
            put("glfwstub.windowHeight", screenSize.height.toString())
            put("glfwstub.initEgl", "false")
            put("ext.net.resolvPath", resolvFile.absolutePath)

            put("log4j2.formatMsgNoLookups", "true")

            put("java.rmi.server.useCodebaseOnly", "true")
            put("com.sun.jndi.rmi.object.trustURLCodebase", "false")
            put("com.sun.jndi.cosnaming.object.trustURLCodebase", "false")

            put("net.minecraft.clientmodname", BuildKeys.LAUNCHER_NAME)

            put("fml.earlyprogresswindow", "false")
            put("fml.ignoreInvalidMinecraftCertificates", "true")
            put("fml.ignorePatchDiscrepancies", "true")

            put("loader.disable_forked_guis", "true")
            put("jdk.lang.Process.launchMechanism", "FORK")

            put("sodium.checks.issue2561", "false")

            put("file.encoding", "UTF-8")
            put("sun.stdout.encoding", "UTF-8")
            put("sun.stderr.encoding", "UTF-8")

            put("cpu.name", getSocName())

            putJavaArgs()
        }.map { entry ->
            "-D${entry.key}=${entry.value}"
        }

        // 过滤掉用户已显式覆盖的属性
        // Filters out properties that the user has explicitly overridden
        val additionalArguments = overridableArguments.filter { arg ->
            val stripped = arg.substringBefore('=')
            val overridden = userArguments.any { it.startsWith(stripped) }
            if (overridden) {
                Logger.info(TAG, "Arg skipped: $arg")
            }
            !overridden
        }

        userArguments += additionalArguments
        return userArguments
    }

    /**
     * 确保游戏目录下的 resolv.conf 存在且内容正确（DNS 配置）。
     *
     * Ensures resolv.conf in the game directory exists with correct content
     * (DNS configuration).
     */
    private fun ensureDNSConfig(): File {
        val resolvFile = File(PathManager.DIR_GAME, "resolv.conf")
        val servers = buildResolvConfSet()
        Logger.info(TAG, "Using DNS servers for game: $servers")
        val configText = servers.joinToString(separator = "\n") { "nameserver $it" }
        runCatching {

            if (!resolvFile.exists() || resolvFile.readText().trim() != configText.trim()) {
                resolvFile.writeText(configText)
            }
        }.onFailure {
            Logger.warning(TAG, "Failed to create resolv.conf", it)
            FileUtils.deleteQuietly(resolvFile)
        }
        return resolvFile
    }

    /**
     * 构建 DNS 服务器集合：优先使用系统 DNS（仅 IPv4），
     * 并根据系统语言追加公共 DNS（中国大陆使用阿里/腾讯 DNS，其他使用 Cloudflare）。
     *
     * Builds the DNS server set: prefers system DNS (IPv4 only), and appends
     * public DNS based on system language (Ali/Tencent DNS for mainland
     * China, Cloudflare otherwise).
     */
    private fun buildResolvConfSet(): Set<String> {
        return buildSet {
            getSystemDnsServerAddresses()

                ?.filterNot { it.contains(':') }
                ?.let { addAll(it) }

            if (LocaleList.getDefault().get(0).displayName != Locale.CHINA.displayName) {
                add("1.1.1.1")
                add("1.0.0.1")
            } else {
                add("223.5.5.5")
                add("119.29.29.29")
            }
        }
    }

    /**
     * 处理最终用户参数：清除冲突的内存/架构/库路径参数，
     * 并按设置重新设置 -Xms/-Xmx 内存分配及 LWJGL 库路径。
     *
     * Processes the final user arguments: purges conflicting memory/arch/
     * library-path arguments, then re-sets -Xms/-Xmx memory allocation and
     * LWJGL library paths according to settings.
     */
    protected open fun progressFinalUserArgs(
        args: MutableList<String>,
        ramAllocation: Int = getRamAllocation(GlobalContext)
    ) {
        args.purgeArg("-Xms")
        args.purgeArg("-Xmx")
        args.purgeArg("-d32")
        args.purgeArg("-d64")
        args.purgeArg("-Xint")
        args.purgeArg("-XX:+UseTransparentHugePages")
        args.purgeArg("-XX:+UseLargePagesInMetaspace")
        args.purgeArg("-XX:+UseLargePages")
        args.purgeArg("-Dorg.lwjgl.opengl.libname")

        args.purgeArg("-Dorg.lwjgl.freetype.libname")

        args.purgeArg("-XX:ActiveProcessorCount")

        val ramAllocationString = ramAllocation.toString()
        args.add("-Xms${ramAllocationString}M")
        args.add("-Xmx${ramAllocationString}M")

        args.add("-Dorg.lwjgl.openal.libname=${PathManager.DIR_NATIVE_LIB}/libopenal.so")

        args.add("-Dorg.lwjgl.freetype.libname=${File(lwjglNativesDir, "libfreetype.so").absolutePath}")

        args.add("-Dorg.lwjgl.spvc.libname=spirv-cross-c-shared")

        args.add("-Dorg.lwjgl.system.allocator=system")
        args.add("-XX:ActiveProcessorCount=${java.lang.Runtime.getRuntime().availableProcessors()}")
        if (is64BitsDevice && args.none { it.startsWith("-XX:+Use") && it.endsWith("GC") }) {
            args.add("-XX:+UseG1GC")
            args.add("-XX:MaxGCPauseMillis=40")
            args.add("-XX:+ParallelRefProcEnabled")
        }
    }

    /**
     * 从参数列表中移除所有以 [argStart] 开头的参数。
     *
     * Removes all arguments starting with [argStart] from the list.
     */
    protected fun MutableList<String>.purgeArg(argStart: String) {
        removeIf { arg: String -> arg.startsWith(argStart) }
    }

    /**
     * 获取 Java 库目录（根据运行时架构选择 lib 子目录）。
     *
     * Gets the Java library directory (selects the lib subdirectory based on
     * the runtime architecture).
     */
    protected fun getJavaLibDir(): String {
        val architecture = runtime.arch?.let { arch ->
            if (Architecture.archAsInt(arch) == ARCH_X86) "i386/i486/i586"
            else arch
        } ?: throw IOException("Unsupported runtime environment: ${runtime.name}, arch is null!")

        var libDir = "/lib"
        architecture.split("/").forEach { arch ->
            val file = File(runtimeHome, "lib/$arch")
            if (file.exists() && file.isDirectory()) {
                libDir = "/lib/$arch"
            }
        }
        return libDir
    }

    /**
     * 获取 JVM 库目录：优先 server 版 libjvm.so，否则使用 client 版。
     *
     * Gets the JVM library directory: prefers the server libjvm.so, falls
     * back to the client version.
     */
    private fun getJvmLibDir(): String {
        val jvmLibDir: String
        val path = (if (RuntimesManager.isJDK8(runtimeHome)) "/jre" else "") + getJavaLibDir()
        val jvmFile = File("$runtimeHome$path/server/libjvm.so")
        jvmLibDir = if (jvmFile.exists()) "/server" else "/client"
        return jvmLibDir
    }

    /**
     * 获取运行时库搜索路径（LD_LIBRARY_PATH 形式，冒号分隔）。
     * 包含 FFmpeg/渲染器/原生插件路径、JVM 库目录、系统库目录、
     * JNA、运行时 mod 目录、LWJGL 原生目录等。
     *
     * Gets the runtime library search path (LD_LIBRARY_PATH form,
     * colon-separated). Includes FFmpeg/renderer/native plugin paths, JVM
     * library directories, system library directories, JNA, runtime mod
     * directory, LWJGL natives directory, etc.
     */
    protected open fun getRuntimeLibraryPath(): String {
        val javaLibDir = getJavaLibDir()
        val jvmLibDir = getJvmLibDir()

        val libName = if (is64BitsDevice) "lib64" else "lib"
        val paths = buildList {
            FFmpegPluginManager.takeIf { it.isAvailable }?.libraryPath?.let { add(it) }
            RendererPluginManager.selectedRendererPlugin?.path?.let { add(it) }
            addAll(NativePluginManager.getPaths())
            add("$runtimeHome$javaLibDir/jli")
            if (runtime.isJDK8) {
                add("$runtimeHome/jre$javaLibDir$jvmLibDir:$runtimeHome/jre$javaLibDir")
            } else {
                add("$runtimeHome$javaLibDir$jvmLibDir")
            }
            add("/system/$libName")
            add("/vendor/$libName")
            add("/vendor/$libName/hw")
            add("/system_ext/$libName")
            add(LibPath.JNA.absolutePath)
            PathManager.DIR_RUNTIME_MOD?.absolutePath?.let { add(it) }
            add(lwjglNativesDir)
            add(PathManager.DIR_NATIVE_LIB)
        }
        return paths.joinToString(":")
    }

    /**
     * 获取游戏库搜索路径（不含 JVM 目录，用于环境变量 LD_LIBRARY_PATH）。
     *
     * Gets the game library search path (without JVM directories, used for
     * the LD_LIBRARY_PATH environment variable).
     */
    protected fun getLibraryPath(): String {
        val libDirName = if (is64BitsDevice) "lib64" else "lib"
        val path = listOfNotNull(

            lwjglNativesDir,
            "/system/$libDirName",
            "/vendor/$libDirName",
            "/vendor/$libDirName/hw",
            "/system_ext/$libDirName",
            RendererPluginManager.selectedRendererPlugin?.path,
            PathManager.DIR_RUNTIME_MOD?.absolutePath,
            PathManager.DIR_NATIVE_LIB
        )
        return path.joinToString(":")
    }

    /**
     * 在库搜索路径中查找指定库文件，返回其绝对路径；未找到时原样返回库名。
     *
     * Finds the given library file in the library search path and returns its
     * absolute path; returns the library name as-is when not found.
     */
    protected fun findInLdLibPath(libName: String): String {
        val path = getLibraryPath()
        return path.split(":").find { libPath ->
            val file = File(libPath, libName)
            file.exists() && file.isFile
        }?.let {
            File(it, libName).absolutePath
        } ?: libName
    }

    /**
     * 递归查找指定目录下所有 .so 库文件。
     *
     * Recursively finds all .so library files under the given directory.
     */
    private fun locateLibs(path: File): List<File> {
        val libraries = ArrayList<File>()
        fun collect(directory: File) {
            val children = directory.listFiles() ?: return
            for (file in children) {
                if (file.name.endsWith(".so") && file.isFile) {
                    libraries.add(file)
                } else if (file.isDirectory) {
                    collect(file)
                }
            }
        }
        collect(path)
        return libraries
    }

    /**
     * 设置环境变量：调用 [initEnv] 构建环境映射，
     * 逐项通过 Os.setenv 设置并记录日志。
     *
     * Sets environment variables: builds the environment map via [initEnv],
     * then sets each entry via Os.setenv with logging.
     */
    private fun setEnv(screenSize: IntSize) {
        val envMap = runCatching {
            initEnv(screenSize)
        }.onFailure {
            LoggerBridge.appendTitle("Init Env Failed")
            LoggerBridge.append(it.stackTraceToString())
        }.getOrThrow()
        envMap.forEach { (key, value) ->
            LoggerBridge.appendInfo("$key = $value")
            runCatching {
                Os.setenv(key, value, true)
            }.onFailure {
                Logger.error(TAG, "Unable to set environment variable.", it)
            }
        }
    }

    /**
     * 初始化环境变量映射（子类可重写以追加自定义变量）。
     *
     * Initializes the environment variable map (subclasses may override to
     * append custom variables).
     */
    @CallSuper
    protected open fun initEnv(screenSize: IntSize): MutableMap<String, String> {
        val envMap: MutableMap<String, String> = ArrayMap()
        setJavaEnv(
            screenSize = screenSize,
            envMap = { envMap }
        )
        return envMap
    }

    /**
     * 设置 Java 相关环境变量：JAVA_HOME、HOME、TMPDIR、LD_LIBRARY_PATH、
     * PATH、窗口尺寸、Dalvik 指针、音频驱动，以及根据设置启用的
     * shader dump / zink 驱动 / vsync / FFmpeg 等选项。
     *
     * Sets Java-related environment variables: JAVA_HOME, HOME, TMPDIR,
     * LD_LIBRARY_PATH, PATH, window size, Dalvik pointers, audio driver,
     * plus options enabled by settings such as shader dump / zink driver /
     * vsync / FFmpeg.
     */
    private fun setJavaEnv(
        screenSize: IntSize,
        envMap: () -> MutableMap<String, String>
    ) {
        val path = listOfNotNull("$runtimeHome/bin", Os.getenv("PATH"))

        envMap().let { map ->
            map["POJAV_NATIVEDIR"] = PathManager.DIR_NATIVE_LIB
            map["JAVA_HOME"] = getJavaHome()
            map["HOME"] = PathManager.DIR_FILES_EXTERNAL.absolutePath
            map["TMPDIR"] = PathManager.DIR_CACHE.absolutePath
            map["LD_LIBRARY_PATH"] = getLibraryPath()
            map["PATH"] = path.joinToString(":")
            map["AWTSTUB_WIDTH"] = screenSize.width.toString()
            map["AWTSTUB_HEIGHT"] = screenSize.height.toString()
            map["MOD_ANDROID_RUNTIME"] = PathManager.DIR_RUNTIME_MOD?.absolutePath ?: ""
            map["DALVIK_JAVAVM"] = ZLBridge.getJavaVMPointer().toString()
            map["DALVIK_APPLICATION"] = ZLBridge.jObjectToString(GlobalContext.applicationContext)
            map["ALSOFT_DRIVERS"] = "opensl"

            if (AllSettings.dumpShaders.getValue()) map["LIBGL_VGPU_DUMP"] = "1"
            if (AllSettings.zinkPreferSystemDriver.getValue()) map["POJAV_ZINK_PREFER_SYSTEM_DRIVER"] = "1"
            if (AllSettings.vsyncInZink.getValue()) map["POJAV_VSYNC_IN_ZINK"] = "1"

            if (FFmpegPluginManager.isAvailable) map["POJAV_FFMPEG_PATH"] = FFmpegPluginManager.executablePath!!
        }
    }

    /**
     * dlopen 加载 Java 运行时的所有核心库：
     * libjli、libjvm、libfreetype、libverify、libjava、libnet、libnio、
     * libawt、libawt_headless、libfontmanager，以及运行时目录下的其他 .so 库。
     *
     * dlopen-loads all core libraries of the Java runtime:
     * libjli, libjvm, libfreetype, libverify, libjava, libnet, libnio,
     * libawt, libawt_headless, libfontmanager, plus other .so libraries in
     * the runtime directory.
     */
    private fun dlopenJavaRuntime() {
        var javaLibDir = "$runtimeHome${getJavaLibDir()}"
        val jliLibDir = if (File("$javaLibDir/jli/libjli.so").exists()) "$javaLibDir/jli" else javaLibDir

        if (runtime.isJDK8) {
            javaLibDir = "$runtimeHome/jre${getJavaLibDir()}"
        }
        val jvmLibDir = "$javaLibDir${getJvmLibDir()}"
        ZLBridge.dlopen("$jliLibDir/libjli.so")
        ZLBridge.dlopen("$jvmLibDir/libjvm.so")
        ZLBridge.dlopen("$javaLibDir/libfreetype.so")
        ZLBridge.dlopen("$javaLibDir/libverify.so")
        ZLBridge.dlopen("$javaLibDir/libjava.so")
        ZLBridge.dlopen("$javaLibDir/libnet.so")
        ZLBridge.dlopen("$javaLibDir/libnio.so")
        ZLBridge.dlopen("$javaLibDir/libawt.so")
        ZLBridge.dlopen("$javaLibDir/libawt_headless.so")
        ZLBridge.dlopen("$javaLibDir/libfontmanager.so")
        locateLibs(File(runtimeHome)).forEach { file ->
            ZLBridge.dlopen(file.absolutePath)
        }
    }

    /**
     * dlopen 加载游戏引擎库（默认加载 OpenAL 音频库，子类可重写）。
     *
     * dlopen-loads the game engine libraries (loads the OpenAL audio library
     * by default; subclasses may override).
     */
    @CallSuper
    protected open fun dlopenEngine() {
        ZLBridge.dlopen("${PathManager.DIR_NATIVE_LIB}/libopenal.so")
    }
}

/**
 * 构建 Cacio（AWT 桥接）所需的 JVM 参数列表。
 *
 * 包含 headless 设置、屏幕尺寸、字体管理器、Swing 主题，
 * 以及 Java 8 与 Java 17+ 不同的 toolkit 类名、javaagent 与
 * JPMS 模块导出/开放参数，最后追加 Cacio jar 的 bootclasspath。
 *
 * Builds the JVM argument list required by Cacio (the AWT bridge).
 *
 * Includes headless settings, screen size, font manager, Swing theme,
 * plus different toolkit class names, javaagent and JPMS module
 * export/open parameters for Java 8 vs Java 17+, and finally appends the
 * Cacio jars to the bootclasspath.
 */
fun getCacioJavaArgs(
    screenSize: IntSize,
    isJava8: Boolean
): List<String> {
    val argsList: MutableList<String> = ArrayList()

    argsList.add("-Djava.awt.headless=false")
    argsList.add("-Dcacio.managed.screensize=${screenSize.width}x${screenSize.height}")
    argsList.add("-Dcacio.font.fontmanager=sun.awt.X11FontManager")
    argsList.add("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler")
    argsList.add("-Dswing.defaultlaf=javax.swing.plaf.nimbus.NimbusLookAndFeel")
    if (isJava8) {
        argsList.add("-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit")
        argsList.add("-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment")
    } else {
        argsList.add("-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit")
        argsList.add("-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment")
        argsList.add("-javaagent:${LibPath.CACIO_17_AGENT.absolutePath}")

        argsList.add("--add-exports=java.desktop/java.awt=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.java2d=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED")
        argsList.add("--add-exports=java.desktop/sun.font=ALL-UNNAMED")
        argsList.add("--add-exports=java.base/sun.security.action=ALL-UNNAMED")
        argsList.add("--add-opens=java.base/java.util=ALL-UNNAMED")
        argsList.add("--add-opens=java.desktop/java.awt=ALL-UNNAMED")
        argsList.add("--add-opens=java.desktop/sun.font=ALL-UNNAMED")
        argsList.add("--add-opens=java.desktop/sun.java2d=ALL-UNNAMED")
        argsList.add("--add-opens=java.base/java.lang.reflect=ALL-UNNAMED")

        argsList.add("--add-opens=java.base/java.net=ALL-UNNAMED")
    }

    // 构建 Cacio jar 的 bootclasspath 参数
    // Builds the bootclasspath argument for the Cacio jars
    val cacioClassPath = StringBuilder()
    cacioClassPath.append("-Xbootclasspath/").append(if (isJava8) "p" else "a")
    val cacioFiles = if (isJava8) LibPath.CACIO_8 else LibPath.CACIO_17
    cacioFiles.listFiles()?.onEach {
        if (it.name.endsWith(".jar")) cacioClassPath.append(":").append(it.absolutePath)
    }

    argsList.add(cacioClassPath.toString())

    return argsList
}

/**
 * 获取 SoC（芯片）型号名称：优先读取 ro.soc.model 系统属性，
 * 失败时回退到 Build.HARDWARE。
 *
 * Gets the SoC (chip) model name: prefers the ro.soc.model system property,
 * falls back to Build.HARDWARE on failure.
 */
fun getSocName(): String {
    return runCatching {
        ProcessBuilder("getprop", "ro.soc.model")
            .start()
            .inputStream
            .bufferedReader()
            .use { reader ->
                reader.readLine()
            }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.HARDWARE
}
