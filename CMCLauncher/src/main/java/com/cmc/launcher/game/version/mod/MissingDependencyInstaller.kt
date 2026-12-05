package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.download.addon.downloadSingleForVersions
import com.cmc.launcher.game.download.addon.platform.Platform
import com.cmc.launcher.game.download.addon.platform.PlatformClasses
import com.cmc.launcher.game.download.addon.platform.PlatformSearchFilter
import com.cmc.launcher.game.download.addon.platform.PlatformVersion
import com.cmc.launcher.game.download.addon.platform.getVersions
import com.cmc.launcher.game.download.addon.platform.searchAddons
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.utils.logging.Logger

private const val TAG = "MissingDependency"

/**
 * 缺失依赖安装器：
 * 针对 Mod 依赖检查中发现的缺失依赖（MISSING_DEPENDENCY），
 * 自动在 CurseForge 上搜索并下载对应的 Mod 到 mods 目录。
 *
 * Missing Dependency Installer:
 * For missing dependencies (MISSING_DEPENDENCY) found by the mod dependency check,
 * automatically searches and downloads the corresponding mod from CurseForge into the mods folder.
 */
object MissingDependencyInstaller {

    /**
     * 安装所有缺失的依赖 Mod。
     *
     * 遍历 [issues] 中类型为 MISSING_DEPENDENCY 的问题，
     * 依次解析并下载对应的 Mod 文件。
     *
     * @param version 目标游戏版本
     * @param issues 依赖检查发现的问题列表
     * @param onStatus 安装状态回调，参数为当前正在安装的依赖名称
     * @param onFinished 安装完成回调，参数为成功数量和失败列表
     *
     * Installs all missing dependency mods.
     *
     * Iterates over issues of type MISSING_DEPENDENCY,
     * resolving and downloading the corresponding mod files one by one.
     *
     * @param version The target game version
     * @param issues List of issues found by the dependency check
     * @param onStatus Status callback, parameter is the name of the dependency currently being installed
     * @param onFinished Completion callback, parameters are the success count and the failure list
     */
    suspend fun install(
        version: Version,
        issues: List<ModIssue>,
        onStatus: (String) -> Unit = {},
        onFinished: (Int, List<String>) -> Unit = { _, _ -> }
    ) {
        // 筛选出缺失依赖类型的问题
        // Filter out issues of the missing dependency type
        val missing = issues.filter { it.type == ModIssueType.MISSING_DEPENDENCY }
        if (missing.isEmpty()) {
            onFinished(0, emptyList())
            return
        }
        // 提取 Minecraft 版本号（去掉 -snapshot 等后缀）
        // Extract the Minecraft version number (stripping -snapshot and similar suffixes)
        val mcVersion = version.getVersionName().substringBefore('-').trim()
        var installed = 0
        val failed = mutableListOf<String>()
        missing.forEach { issue ->
            val dependency = issue.detail.trim()
            if (dependency.isEmpty()) return@forEach
            onStatus(dependency)
            // 在 CurseForge 上解析依赖对应的 Mod 版本
            // Resolve the mod version corresponding to the dependency on CurseForge
            val resolved = runCatching { resolve(dependency, mcVersion) }
                .onFailure { Logger.warning(TAG, "Unable to resolve $dependency", it) }
                .getOrNull()
            if (resolved == null) {
                failed += dependency
                return@forEach
            }
            // 下载并安装 Mod 到 mods 目录
            // Download and install the mod into the mods folder
            val copied = runCatching {
                downloadSingleForVersions(
                    version = resolved,
                    versions = listOf(version),
                    folder = "mods",
                    submitError = { error ->
                        Logger.warning(TAG, "Download failed for $dependency: ${error.message}")
                    }
                )
            }.onFailure {
                Logger.warning(TAG, "Unable to install $dependency", it)
            }.isSuccess
            if (copied) installed++ else failed += dependency
        }
        onFinished(installed, failed)
    }

    /**
     * 在 CurseForge 上搜索并解析依赖对应的 Mod 版本。
     *
     * 优先选择与当前 Minecraft 版本匹配的 Mod 版本，
     * 若无匹配则回退到第一个可用版本。
     *
     * @param dependency 依赖名称（Mod ID 或名称）
     * @param mcVersion Minecraft 版本号
     * @return 解析到的 Mod 版本，未找到时返回 null
     *
     * Searches and resolves the mod version corresponding to a dependency on CurseForge.
     *
     * Prefers a mod version matching the current Minecraft version,
     * falling back to the first available version if no match is found.
     *
     * @param dependency The dependency name (mod ID or name)
     * @param mcVersion The Minecraft version number
     * @return The resolved mod version, or null if not found
     */
    private suspend fun resolve(dependency: String, mcVersion: String): PlatformVersion? {
        var projectId: String? = null
        // 构建搜索过滤器：按名称搜索，限定游戏版本，最多返回 10 条
        // Build the search filter: search by name, restrict to game version, return at most 10 results
        val filter = PlatformSearchFilter(
            searchName = dependency,
            gameVersion = mcVersion,
            limit = 10
        )
        searchAddons(
            searchPlatform = Platform.CURSEFORGE,
            searchFilter = filter,
            platformClasses = PlatformClasses.MOD,
            onSuccess = { result ->
                val page = result.getAddonPage(PlatformClasses.MOD)
                // 取搜索结果中第一个 Mod 的平台 ID
                // Take the platform ID of the first mod in the search results
                projectId = page.data.firstOrNull()?.first?.platformId()
            },
            onError = { error ->
                Logger.warning(TAG, "Search failed for $dependency: ${error.message}")
            }
        )
        val id = projectId ?: return null
        // 获取该 Mod 的所有版本列表
        // Get the full version list for this mod
        val versions = runCatching { getVersions(id, Platform.CURSEFORGE) }
            .getOrNull()
            ?: return null
        val candidates = versions.filterIsInstance<PlatformVersion>()
        if (candidates.isEmpty()) return null
        // 优先选择与当前 MC 版本匹配的，否则取第一个
        // Prefer a version matching the current MC version, otherwise take the first one
        return candidates.firstOrNull { candidate ->
            candidate.platformGameVersion().any { it.equals(mcVersion, ignoreCase = true) }
        } ?: candidates.firstOrNull()
    }
}
