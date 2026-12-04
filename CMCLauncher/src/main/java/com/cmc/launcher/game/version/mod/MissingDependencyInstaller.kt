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

object MissingDependencyInstaller {

    suspend fun install(
        version: Version,
        issues: List<ModIssue>,
        onStatus: (String) -> Unit = {},
        onFinished: (Int, List<String>) -> Unit = { _, _ -> }
    ) {
        val missing = issues.filter { it.type == ModIssueType.MISSING_DEPENDENCY }
        if (missing.isEmpty()) {
            onFinished(0, emptyList())
            return
        }
        val mcVersion = version.getVersionName().substringBefore('-').trim()
        var installed = 0
        val failed = mutableListOf<String>()
        missing.forEach { issue ->
            val dependency = issue.detail.trim()
            if (dependency.isEmpty()) return@forEach
            onStatus(dependency)
            val resolved = runCatching { resolve(dependency, mcVersion) }
                .onFailure { Logger.warning(TAG, "Unable to resolve $dependency", it) }
                .getOrNull()
            if (resolved == null) {
                failed += dependency
                return@forEach
            }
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

    private suspend fun resolve(dependency: String, mcVersion: String): PlatformVersion? {
        var projectId: String? = null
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
                projectId = page.data.firstOrNull()?.first?.id?.toString()
            },
            onError = { error ->
                Logger.warning(TAG, "Search failed for $dependency: ${error.message}")
            }
        )
        val id = projectId ?: return null
        val versions = runCatching { getVersions(id, Platform.CURSEFORGE) }
            .getOrNull()
            ?: return null
        val candidates = versions.filterIsInstance<PlatformVersion>()
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { candidate ->
            candidate.platformGameVersion().any { it.equals(mcVersion, ignoreCase = true) }
        } ?: candidates.firstOrNull()
    }
}