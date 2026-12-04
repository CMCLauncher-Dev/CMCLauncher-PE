package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.addons.modloader.ModLoader

private fun ModLoader.asFamily(): ModLoader = when (this) {
    ModLoader.FABRIC, ModLoader.FABRIC_API,
    ModLoader.LEGACY_FABRIC, ModLoader.LEGACY_FABRIC_API,
    ModLoader.BABRIC, ModLoader.BABRIC_API,
    ModLoader.QUILT, ModLoader.QUILT_API -> ModLoader.FABRIC
    ModLoader.FORGE, ModLoader.NEOFORGE -> ModLoader.FORGE
    ModLoader.LITE_LOADER -> ModLoader.LITE_LOADER
    else -> ModLoader.UNKNOWN
}

enum class ModIssueType {
    MISSING_DEPENDENCY,
    VERSION_MISMATCH,
    DUPLICATE_ID,
    LOADER_MISMATCH
}

data class ModIssue(
    val type: ModIssueType,
    val modName: String,
    val detail: String,
    val versions: String = "",
    val filePath: String = ""
)

object ModIssueChecker {

    private val platformIds = setOf(
        "minecraft",
        "java",
        "forge",
        "neoforge",
        "fabricloader",
        "quilt_loader",
        "quilt_base"
    )

    fun check(mods: List<LocalMod>): List<ModIssue> {
        val enabled = mods.filter { !it.notMod && it.id.isNotBlank() && it.file.isEnabled() }
        val byId = enabled.groupBy { it.id }
        val issues = mutableListOf<ModIssue>()
        val loaderGroups = enabled
            .groupBy { it.loader.asFamily() }
            .filterKeys { it != ModLoader.UNKNOWN }
        if (loaderGroups.size > 1) {
            loaderGroups.forEach { (family, group) ->
                issues += ModIssue(
                    type = ModIssueType.LOADER_MISMATCH,
                    modName = group.first().name,
                    detail = family.displayName,
                    versions = loaderGroups.keys.mapNotNull { key -> key.takeIf { it != family } }
                        .joinToString(" / ") { it.displayName },
                    filePath = group.first().file.absolutePath
                )
            }
        }
        byId.forEach { (id, group) ->
            if (group.size > 1) {
                issues += ModIssue(
                    type = ModIssueType.DUPLICATE_ID,
                    modName = group.first().name,
                    detail = id,
                    versions = group.mapNotNull { it.version }.distinct().joinToString(" / "),
                    filePath = group.first().file.absolutePath
                )
            }
        }

        enabled.forEach { mod ->
            mod.dependencies.forEach { (dependency, version) ->
                if (dependency in platformIds) return@forEach
                if (mod.unlessDependencies[dependency]?.let { byId.containsKey(it) } == true) return@forEach
                val installed = byId[dependency]?.firstOrNull()
                if (installed == null) {
                    val existing = issues.firstOrNull {
                        it.type == ModIssueType.MISSING_DEPENDENCY && it.detail == dependency
                    }
                    if (existing != null) {
                        val merged = (existing.modName.split(", ").map { it.trim() } + mod.name)
                            .distinct()
                            .joinToString(", ")
                        issues[issues.indexOf(existing)] = existing.copy(
                            modName = merged,
                            versions = listOf(existing.versions, version)
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString(" | ")
                        )
                    } else {
                        issues += ModIssue(
                            type = ModIssueType.MISSING_DEPENDENCY,
                            modName = mod.name,
                            detail = dependency,
                            versions = version,
                            filePath = mod.file.absolutePath
                        )
                    }
                } else if (version.isNotBlank() && !ModVersionRange.matches(installed.version, version)) {
                    issues += ModIssue(
                        type = ModIssueType.VERSION_MISMATCH,
                        modName = mod.name,
                        detail = dependency,
                        versions = (installed.version ?: "?") + " / " + version,
                        filePath = mod.file.absolutePath
                    )
                }
            }
        }

        return issues
    }
}