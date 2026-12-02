package com.cmc.launcher.game.launch

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.annotation.Keep
import com.cmc.launcher.R
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionFolders
import com.cmc.launcher.game.version.mod.AllModReader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModIssueChecker
import com.cmc.launcher.game.version.mod.ModIssueType
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.platform.getMaxMemoryForSettings
import com.cmc.launcher.utils.platform.getTotalMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "LaunchPrecheck"

@Keep
enum class PrecheckLevel { Info, Warning, Error }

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

@Keep
data class PrecheckItem(
    val kind: PrecheckKind,
    val level: PrecheckLevel,
    val title: String,
    val detail: String,
    val suggestion: String
)

object LaunchPrecheck {

    private const val MIN_FREE_STORAGE_BYTES = 512L * 1024 * 1024
    private const val MIN_RAM_MB = 512

    suspend fun check(context: Context, version: Version): List<PrecheckItem> =
        withContext(Dispatchers.IO) {
            val items = mutableListOf<PrecheckItem>()
            runCatching {
                checkClientJar(version, items)
                checkLibrariesAndAssets(version, items)
                checkJavaVersion(version, items)
                checkMods(version, items)
                checkStorage(items)
                checkMemory(context, version, items)
            }.onFailure {
                Logger.warning(TAG, "Launch precheck failed", it)
            }
            items
        }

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

    private suspend fun checkMods(version: Version, items: MutableList<PrecheckItem>) {
        val modsDir = VersionFolders.MOD.getDir(version.getGameDir())
        if (!modsDir.isDirectory) return
        val mods: List<LocalMod> = runCatching {
            AllModReader(modsDir).readAllLocals()
        }.getOrElse { emptyList() }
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

    private fun javaMajorFromName(name: String): Int? {
        val digits = Regex("(\\d+)").findAll(name).mapNotNull { it.value.toIntOrNull() }.toList()
        if (digits.isEmpty()) return null
        val candidate = digits.firstOrNull { it in 8..30 }
        return candidate
    }

    private fun contextString(resId: Int, vararg args: Any): String {
        val context = com.cmc.launcher.context.GlobalContext
        return if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
    }
}