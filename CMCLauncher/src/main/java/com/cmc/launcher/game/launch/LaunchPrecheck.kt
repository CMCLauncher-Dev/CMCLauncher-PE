package com.cmc.launcher.game.launch

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.annotation.Keep
import com.cmc.launcher.R
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionFolders
import com.cmc.launcher.game.version.mod.LaunchModScan
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModIssueChecker
import com.cmc.launcher.game.version.mod.ModIssueType
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.platform.getMaxMemoryForSettings
import com.cmc.launcher.utils.platform.getTotalMemory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "LaunchPrecheck"

/**
 * 预检结果等级：
 * - [Info]：提示信息，不影响启动；
 * - [Warning]：警告，可能影响游戏体验但通常仍可启动；
 * - [Error]：错误，大概率导致启动失败。
 *
 * Precheck result level:
 * - [Info]: informational, does not affect launch;
 * - [Warning]: warning, may affect the experience but usually still launchable;
 * - [Error]: error, most likely to cause launch failure.
 */
@Keep
enum class PrecheckLevel { Info, Warning, Error }

/**
 * 预检项类型，对应启动前可能出现的各类问题：
 * - [MISSING_CLIENT_JAR]：缺少客户端 Jar；
 * - [MISSING_LIBRARIES]：缺少库目录；
 * - [MISSING_ASSETS]：缺少资源目录；
 * - [JAVA_VERSION]：Java 版本过低；
 * - [LOADER_MIX]：Mod 加载器混用（如 Forge 与 Fabric 混装）；
 * - [MOD_ISSUES]：其他 Mod 问题（依赖缺失、ID 重复、版本不匹配等）；
 * - [LOW_STORAGE]：存储空间不足；
 * - [MEMORY_TOO_HIGH]：内存分配超过设备总内存；
 * - [MEMORY_TOO_LOW]：内存分配过低。
 *
 * Precheck item kinds, corresponding to various issues that may occur before
 * launch:
 * - [MISSING_CLIENT_JAR]: missing client Jar;
 * - [MISSING_LIBRARIES]: missing libraries directory;
 * - [MISSING_ASSETS]: missing assets directory;
 * - [JAVA_VERSION]: Java version too low;
 * - [LOADER_MIX]: Mod loader mix (e.g. Forge and Fabric installed together);
 * - [MOD_ISSUES]: other Mod issues (missing dependency, duplicate ID, version
 *   mismatch, etc.);
 * - [LOW_STORAGE]: insufficient storage;
 * - [MEMORY_TOO_HIGH]: memory allocation exceeds device total memory;
 * - [MEMORY_TOO_LOW]: memory allocation too low.
 */
@Keep
enum class PrecheckKind {
    MISSING_CLIENT_JAR,
    MISSING_LIBRARIES,
    MISSING_ASSETS,
    JAVA_VERSION,
    LOADER_MIX,
    MOD_ISSUES,
    LOW_STORAGE,
    MEMORY_TOO_HIGH,
    MEMORY_TOO_LOW
}

/**
 * 单条预检结果项：
 * - [kind]：问题类型（[PrecheckKind]）；
 * - [level]：严重等级（[PrecheckLevel]）；
 * - [title]：标题（已本地化）；
 * - [detail]：详情描述（已本地化，可含参数）；
 * - [suggestion]：给用户的处理建议（已本地化）。
 *
 * A single precheck result item:
 * - [kind]: issue type ([PrecheckKind]);
 * - [level]: severity ([PrecheckLevel]);
 * - [title]: title (localized);
 * - [detail]: detail description (localized, may contain arguments);
 * - [suggestion]: suggestion for the user (localized).
 */
@Keep
data class PrecheckItem(
    val kind: PrecheckKind,
    val level: PrecheckLevel,
    val title: String,
    val detail: String,
    val suggestion: String
)

/**
 * 启动预检器：在游戏启动前对当前版本做一系列环境检查，
 * 收集所有可能影响启动的问题并以 [PrecheckItem] 列表返回。
 *
 * 检查项（见 [check]）：
 * 1. 客户端 Jar 是否存在（[checkClientJar]）；
 * 2. 库目录与资源目录是否存在（[checkLibrariesAndAssets]）；
 * 3. Java 运行时版本是否满足要求（[checkJavaVersion]）；
 * 4. Mod 问题：加载器混用、依赖缺失等（[checkMods]）；
 * 5. 存储空间是否充足（[checkStorage]）；
 * 6. 内存分配是否合理（[checkMemory]）。
 *
 * 所有检查都在 IO 线程执行，单项检查失败不会中断整体流程
 * （异常被捕获并记录警告日志）。
 *
 * Launch prechecker: performs a series of environment checks on the current
 * version before game launch, collecting all issues that may affect launch
 * and returning them as a list of [PrecheckItem].
 *
 * Check items (see [check]):
 * 1. Whether the client Jar exists ([checkClientJar]);
 * 2. Whether the libraries and assets directories exist
 *    ([checkLibrariesAndAssets]);
 * 3. Whether the Java runtime version meets the requirement
 *    ([checkJavaVersion]);
 * 4. Mod issues: loader mix, missing dependencies, etc. ([checkMods]);
 * 5. Whether storage is sufficient ([checkStorage]);
 * 6. Whether the memory allocation is reasonable ([checkMemory]).
 *
 * All checks run on the IO dispatcher; a failure of a single check does not
 * abort the whole flow (exceptions are caught and logged as warnings).
 */
object LaunchPrecheck {

    // 最低可用存储空间阈值：512 MB。
    // Minimum available storage threshold: 512 MB.
    private const val MIN_FREE_STORAGE_BYTES = 512L * 1024 * 1024

    // 最低内存分配阈值：512 MB。
    // Minimum memory allocation threshold: 512 MB.
    private const val MIN_RAM_MB = 512

    /**
     * 执行全部预检，返回问题项列表（无问题时为空列表）。
     *
     * Runs all prechecks and returns the list of issue items (empty list when
     * there are no issues).
     */
    suspend fun check(context: Context, version: Version, modScan: LaunchModScan): List<PrecheckItem> =
        withContext(Dispatchers.IO) {
            val items = mutableListOf<PrecheckItem>()
            runCatching {
                checkClientJar(version, items)
                checkLibrariesAndAssets(version, items)
                checkJavaVersion(version, items)
                checkMods(version, items, modScan)
                checkStorage(items)
                checkMemory(context, version, items)
            }.onFailure {
                if (it is CancellationException) throw it
                Logger.warning(TAG, "Launch precheck failed", it)
            }
            items
        }

    /**
     * 检查客户端 Jar 是否存在：
     - 在版本目录下查找 `<版本名>.jar`，存在则直接通过；
     - 若版本清单（json）声明了 `inheritsFrom`（继承自其他版本），
       或无法读取清单，则跳过检查（继承版本的 Jar 由父版本提供）；
     - 否则报告 [PrecheckKind.MISSING_CLIENT_JAR] 错误。
     *
     * Checks whether the client Jar exists:
     * - Looks for `<version name>.jar` in the version directory; passes
     *   immediately if present;
     * - If the version manifest (json) declares `inheritsFrom` (inherits from
     *   another version), or the manifest cannot be read, the check is
     *   skipped (the inherited version's Jar is provided by the parent
     *   version);
     * - Otherwise reports a [PrecheckKind.MISSING_CLIENT_JAR] error.
     */
    private fun checkClientJar(version: Version, items: MutableList<PrecheckItem>) {
        val versionDir = version.getVersionPath()
        val jar = File(versionDir, "${version.getVersionName()}.jar")
        if (jar.isFile) return
        val manifest = runCatching { version.getVersionInfo() }.getOrNull()
        val inherits = runCatching {
            val json = com.cmc.launcher.utils.GSON.fromJson(
                File(versionDir, "${version.getVersionName()}.json").readText(),
                com.google.gson.JsonObject::class.java
            )
            json?.has("inheritsFrom") == true && !json.get("inheritsFrom").isJsonNull
        }.getOrDefault(false)
        if (inherits || manifest == null) return
        items += PrecheckItem(
            kind = PrecheckKind.MISSING_CLIENT_JAR,
            level = PrecheckLevel.Error,
            title = contextString(R.string.pe_precheck_jar_title),
            detail = contextString(R.string.pe_precheck_jar_detail, jar.name),
            suggestion = contextString(R.string.pe_precheck_jar_suggestion)
        )
    }

    /**
     * 检查库目录与资源目录是否存在：
     - 优先在版本的游戏目录下查找 `libraries` / `assets`；
     - 找不到时回退到版本根目录（versions 的父目录）下查找；
     - 库目录缺失报告 [PrecheckKind.MISSING_LIBRARIES] 错误，
       资源目录缺失报告 [PrecheckKind.MISSING_ASSETS] 警告。
     *
     * Checks whether the libraries and assets directories exist:
     * - First looks for `libraries` / `assets` under the version's game
     *   directory;
     * - Falls back to the version root directory (parent of versions) when
     *   not found;
     * - A missing libraries directory reports a
     *   [PrecheckKind.MISSING_LIBRARIES] error; a missing assets directory
     *   reports a [PrecheckKind.MISSING_ASSETS] warning.
     */
    private fun checkLibrariesAndAssets(version: Version, items: MutableList<PrecheckItem>) {
        val gameDir = version.getGameDir()
        val libraries = File(gameDir, "libraries")
        val assets = File(gameDir, "assets")
        val librariesDir = libraries.takeIf { it.isDirectory }
            ?: File(version.getVersionsFolder()).parentFile?.let { File(it, "libraries") }
                ?.takeIf { it.isDirectory }
        if (librariesDir == null) {
            items += PrecheckItem(
                kind = PrecheckKind.MISSING_LIBRARIES,
                level = PrecheckLevel.Error,
                title = contextString(R.string.pe_precheck_libraries_title),
                detail = contextString(R.string.pe_precheck_libraries_detail),
                suggestion = contextString(R.string.pe_precheck_libraries_suggestion)
            )
        }
        val assetsDir = assets.takeIf { it.isDirectory }
            ?: File(version.getVersionsFolder()).parentFile?.let { File(it, "assets") }
                ?.takeIf { it.isDirectory }
        if (assetsDir == null) {
            items += PrecheckItem(
                kind = PrecheckKind.MISSING_ASSETS,
                level = PrecheckLevel.Warning,
                title = contextString(R.string.pe_precheck_assets_title),
                detail = contextString(R.string.pe_precheck_assets_detail),
                suggestion = contextString(R.string.pe_precheck_assets_suggestion)
            )
        }
    }

    /**
     * 检查 Java 运行时版本是否满足游戏版本要求：
     - 通过 [requiredJavaMajor] 计算该 MC 版本所需的最低 Java 主版本；
     - 取版本配置的运行时（缺省时用全局设置），解析出实际 Java 主版本；
     - 实际版本低于要求时报告 [PrecheckKind.JAVA_VERSION] 错误。
     *
     * Checks whether the Java runtime version meets the game version's
     * requirement:
     * - Computes the minimum required Java major version for this MC version
     *   via [requiredJavaMajor];
     * - Takes the version's configured runtime (falling back to the global
     *   setting) and parses the actual Java major version;
     * - Reports a [PrecheckKind.JAVA_VERSION] error when the actual version
     *   is lower than required.
     */
    private fun checkJavaVersion(version: Version, items: MutableList<PrecheckItem>) {
        val mcVersion = version.getVersionInfo()?.minecraftVersion ?: return
        val required = requiredJavaMajor(mcVersion) ?: return
        val configured = version.getJavaRuntime().ifBlank { AllSettings.javaRuntime.state }
        if (configured.isBlank()) return
        val actual = javaMajorFromName(configured) ?: return
        if (actual >= required) return
        items += PrecheckItem(
            kind = PrecheckKind.JAVA_VERSION,
            level = PrecheckLevel.Error,
            title = contextString(R.string.pe_precheck_java_title),
            detail = contextString(R.string.pe_precheck_java_detail, configured, required, mcVersion),
            suggestion = contextString(R.string.pe_precheck_java_suggestion)
        )
    }

    /**
     * 检查 Mod 问题：
     - 读取 mods 目录下所有本地 Mod；
     - 通过 [ModIssueChecker] 检测问题；
     - 加载器混用（[ModIssueType.LOADER_MISMATCH]）单独报告为
       [PrecheckKind.LOADER_MIX] 错误（最多展示 3 条）；
     - 其余问题（依赖缺失、ID 重复、版本不匹配）汇总报告为
       [PrecheckKind.MOD_ISSUES] 警告（最多展示 5 条）。
     *
     * Checks Mod issues:
     * - Reads all local Mods in the mods directory;
     * - Detects issues via [ModIssueChecker];
     * - Loader mix ([ModIssueType.LOADER_MISMATCH]) is reported separately as
     *   a [PrecheckKind.LOADER_MIX] error (up to 3 shown);
     * - Other issues (missing dependency, duplicate ID, version mismatch) are
     *   aggregated into a [PrecheckKind.MOD_ISSUES] warning (up to 5 shown).
     */
    private suspend fun checkMods(version: Version, items: MutableList<PrecheckItem>, modScan: LaunchModScan) {
        val modsDir = VersionFolders.MOD.getDir(version.getGameDir())
        if (!modsDir.isDirectory) return
        val mods: List<LocalMod> = runCatching {
            modScan.precheck(modsDir)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            emptyList()
        }
        if (mods.isEmpty()) return
        val issues = ModIssueChecker.check(mods)
        if (issues.isEmpty()) return
        val loaderMix = issues.filter { it.type == ModIssueType.LOADER_MISMATCH }
        if (loaderMix.isNotEmpty()) {
            items += PrecheckItem(
                kind = PrecheckKind.LOADER_MIX,
                level = PrecheckLevel.Error,
                title = contextString(R.string.pe_precheck_loader_mix_title),
                detail = loaderMix.take(3).joinToString("\n") { "${it.modName}: ${it.detail} / ${it.versions}" },
                suggestion = contextString(R.string.pe_precheck_loader_mix_suggestion)
            )
        }
        val others = issues.filter { it.type != ModIssueType.LOADER_MISMATCH }
        if (others.isNotEmpty()) {
            items += PrecheckItem(
                kind = PrecheckKind.MOD_ISSUES,
                level = PrecheckLevel.Warning,
                title = contextString(R.string.pe_precheck_mods_title, others.size),
                detail = others.take(5).joinToString("\n") { issue ->
                    when (issue.type) {
                        ModIssueType.MISSING_DEPENDENCY ->
                            contextString(R.string.mods_dependency_missing, issue.modName, issue.detail)
                        ModIssueType.DUPLICATE_ID ->
                            contextString(R.string.mods_dependency_duplicate, issue.modName, issue.versions.ifBlank { issue.detail })
                        ModIssueType.VERSION_MISMATCH ->
                            contextString(R.string.mods_dependency_version_mismatch, issue.modName, issue.detail, issue.versions)
                        ModIssueType.LOADER_MISMATCH -> issue.modName
                    }
                },
                suggestion = contextString(R.string.pe_precheck_mods_suggestion)
            )
        }
    }

    /**
     * 检查存储空间：
     - 通过 [StatFs] 获取数据目录的可用空间；
     - 低于 [MIN_FREE_STORAGE_BYTES]（512 MB）时报告
       [PrecheckKind.LOW_STORAGE] 警告。
     *
     * Checks storage:
     * - Gets the available space of the data directory via [StatFs];
     * - Reports a [PrecheckKind.LOW_STORAGE] warning when it is below
     *   [MIN_FREE_STORAGE_BYTES] (512 MB).
     */
    private fun checkStorage(items: MutableList<PrecheckItem>) {
        val stat = runCatching { StatFs(Environment.getDataDirectory().absolutePath) }.getOrNull() ?: return
        val available = stat.availableBytes
        if (available >= MIN_FREE_STORAGE_BYTES) return
        val freeMb = available / (1024L * 1024L)
        items += PrecheckItem(
            kind = PrecheckKind.LOW_STORAGE,
            level = PrecheckLevel.Warning,
            title = contextString(R.string.pe_precheck_storage_title),
            detail = contextString(R.string.pe_precheck_storage_detail, freeMb),
            suggestion = contextString(R.string.pe_precheck_storage_suggestion)
        )
    }

    /**
     * 检查内存分配是否合理：
     - 分配内存超过设备总内存时报告 [PrecheckKind.MEMORY_TOO_HIGH] 错误
       （建议值取系统允许的最大内存）；
     - 分配内存低于 [MIN_RAM_MB]（512 MB）时报告
       [PrecheckKind.MEMORY_TOO_LOW] 警告。
     *
     * Checks whether the memory allocation is reasonable:
     * - Reports a [PrecheckKind.MEMORY_TOO_HIGH] error when the allocated
     *   memory exceeds the device total memory (the suggestion uses the
     *   system-allowed maximum memory);
     * - Reports a [PrecheckKind.MEMORY_TOO_LOW] warning when the allocation
     *   is below [MIN_RAM_MB] (512 MB).
     */
    private fun checkMemory(context: Context, version: Version, items: MutableList<PrecheckItem>) {
        val allocated = version.getRamAllocation(context)
        val total = runCatching { getTotalMemory(context) / (1024L * 1024L) }.getOrDefault(0L)
        val maxAllowed = runCatching { getMaxMemoryForSettings(context) }.getOrDefault(0)
        if (total > 0 && allocated > total) {
            items += PrecheckItem(
                kind = PrecheckKind.MEMORY_TOO_HIGH,
                level = PrecheckLevel.Error,
                title = contextString(R.string.pe_precheck_memory_high_title),
                detail = contextString(R.string.pe_precheck_memory_high_detail, allocated, total),
                suggestion = contextString(R.string.pe_precheck_memory_high_suggestion, maxAllowed)
            )
        } else if (allocated < MIN_RAM_MB) {
            items += PrecheckItem(
                kind = PrecheckKind.MEMORY_TOO_LOW,
                level = PrecheckLevel.Warning,
                title = contextString(R.string.pe_precheck_memory_low_title),
                detail = contextString(R.string.pe_precheck_memory_low_detail, allocated),
                suggestion = contextString(R.string.pe_precheck_memory_low_suggestion)
            )
        }
    }

    /**
     * 根据 MC 版本号计算所需的最低 Java 主版本：
     - 1.21+ 需要 Java 21；
     - 1.18+ 需要 Java 17；
     - 1.17+ 需要 Java 16；
     - 其余（含无法解析的版本号）默认 Java 8。
     *
     * Computes the minimum required Java major version from the MC version:
     * - 1.21+ requires Java 21;
     * - 1.18+ requires Java 17;
     * - 1.17+ requires Java 16;
     * - Otherwise (including unparseable version strings) defaults to
     *   Java 8.
     */
    private fun requiredJavaMajor(mcVersion: String): Int? {
        val parts = mcVersion.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size < 2) return null
        val major = parts[0]
        val minor = parts[1]
        if (major >= 1 && minor >= 21) return 21
        if (major == 1 && minor >= 18) return 17
        if (major == 1 && minor >= 17) return 16
        return 8
    }

    /**
     * 从运行时名称中解析 Java 主版本：
     - 用正则提取名称中所有数字段；
     - 取第一个落在 8..30 合理区间内的数字作为 Java 主版本；
     - 无法解析时返回 null。
     *
     * Parses the Java major version from a runtime name:
     * - Extracts all numeric segments from the name via regex;
     * - Takes the first number within the reasonable 8..30 range as the Java
     *   major version;
     * - Returns null when it cannot be parsed.
     */
    private fun javaMajorFromName(name: String): Int? {
        val digits = Regex("(\\d+)").findAll(name).mapNotNull { it.value.toIntOrNull() }.toList()
        if (digits.isEmpty()) return null
        val candidate = digits.firstOrNull { it in 8..30 }
        return candidate
    }

    /**
     * 通过全局 Context 获取本地化字符串（支持带参数与不带参数两种形式）。
     *
     * Gets a localized string via the global Context (supports both with and
     * without arguments).
     */
    private fun contextString(resId: Int, vararg args: Any): String {
        val context = com.cmc.launcher.context.GlobalContext
        return if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
    }
}
