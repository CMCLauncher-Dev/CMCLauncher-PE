package com.cmc.launcher.game.launch

import androidx.annotation.Keep
import com.cmc.launcher.R
import com.cmc.launcher.context.GlobalContext
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.CrashReporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "CrashInsight"
private const val MAX_LOG_BYTES = 4L * 1024 * 1024

@Keep
data class CrashInsight(
    val summary: String,
    val suggestion: String,
    val matchedRule: String
)

object CrashInsightAnalyzer {

    private data class Rule(
        val id: String,
        val patterns: List<String>,
        val summaryRes: Int,
        val suggestionRes: Int
    )

    private val rules = listOf(
        Rule(
            id = "oom",
            patterns = listOf(
                "java.lang.OutOfMemoryError",
                "OutOfMemoryError: Java heap space",
                "GC overhead limit exceeded",
                "Failed to allocate a "
            ),
            summaryRes = R.string.pe_insight_oom_summary,
            suggestionRes = R.string.pe_insight_oom_suggestion
        ),
        Rule(
            id = "class_version",
            patterns = listOf(
                "UnsupportedClassVersionError",
                "has been compiled by a more recent version of the Java Runtime"
            ),
            summaryRes = R.string.pe_insight_class_version_summary,
            suggestionRes = R.string.pe_insight_class_version_suggestion
        ),
        Rule(
            id = "loader_mix",
            patterns = listOf(
                "ModResolutionException",
                "net.fabricmc.loader.impl.FormattedException",
                "Missing or unsupported mandatory dependencies",
                "java.lang.NoClassDefFoundError: net/minecraftforge",
                "java.lang.NoClassDefFoundError: net/fabricmc"
            ),
            summaryRes = R.string.pe_insight_loader_summary,
            suggestionRes = R.string.pe_insight_loader_suggestion
        ),
        Rule(
            id = "missing_dependency",
            patterns = listOf(
                "Missing or unsupported mandatory dependencies",
                "requires any version of",
                "Mod '",
                "is missing"
            ),
            summaryRes = R.string.pe_insight_dependency_summary,
            suggestionRes = R.string.pe_insight_dependency_suggestion
        ),
        Rule(
            id = "duplicate_mod",
            patterns = listOf(
                "Duplicate mod",
                "duplicate modid",
                "DuplicateModsFoundException"
            ),
            summaryRes = R.string.pe_insight_duplicate_summary,
            suggestionRes = R.string.pe_insight_duplicate_suggestion
        ),
        Rule(
            id = "gl",
            patterns = listOf(
                "org.lwjgl.LWJGLException",
                "Failed to create window",
                "EGL_BAD_",
                "Could not initialize EGL",
                "GLFW error",
                "Pixel format not accelerated",
                "OpenGL",
                "Vulkan",
                "vkCreateInstance"
            ),
            summaryRes = R.string.pe_insight_graphics_summary,
            suggestionRes = R.string.pe_insight_graphics_suggestion
        ),
        Rule(
            id = "java_version",
            patterns = listOf(
                "java.lang.UnsupportedClassVersionError",
                "JVMCFG",
                "no such JVM",
                "Unrecognized VM option"
            ),
            summaryRes = R.string.pe_insight_java_summary,
            suggestionRes = R.string.pe_insight_java_suggestion
        ),
        Rule(
            id = "access_denied",
            patterns = listOf(
                "java.io.FileNotFoundException",
                "EACCES (Permission denied)",
                "java.lang.SecurityException"
            ),
            summaryRes = R.string.pe_insight_permission_summary,
            suggestionRes = R.string.pe_insight_permission_suggestion
        )
    )

    suspend fun analyze(version: Version?): CrashInsight? = withContext(Dispatchers.IO) {
        val sources = collectSources(version)
        for (file in sources) {
            val text = runCatching { readTail(file) }.getOrNull() ?: continue
            if (text.isBlank()) continue
            rules.forEach { rule ->
                if (rule.patterns.any { text.contains(it, ignoreCase = true) }) {
                    return@withContext CrashInsight(
                        summary = string(rule.summaryRes),
                        suggestion = string(rule.suggestionRes),
                        matchedRule = rule.id
                    )
                }
            }
        }
        null
    }

    private fun collectSources(version: Version?): List<File> {
        val list = mutableListOf<File>()
        version?.let { ver ->
            runCatching {
                val logs = File(ver.getGameDir(), "logs")
                list += File(logs, "latest.log")
                list += File(logs, "debug.log")
            }
            runCatching {
                val crashDir = File(ver.getGameDir(), "crash-reports")
                crashDir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".txt") }
                    ?.sortedByDescending { it.lastModified() }
                    ?.take(2)
                    ?.let { list += it }
            }
            runCatching {
                list += ver.getLatestLog()
            }
        }
        runCatching {
            list += File(PathManager.DIR_LAUNCHER_LOGS, "latest_game.log")
        }
        runCatching {
            val reports = CrashReporter.directory(GlobalContext).listFiles()
                ?.filter { it.isFile }
                ?.sortedByDescending { it.lastModified() }
                ?.take(1)
                .orEmpty()
            list += reports
        }
        return list.filter { it.isFile }
    }

    private fun readTail(file: File): String {
        val length = file.length()
        if (length <= 0L) return ""
        return file.inputStream().use { input ->
            val start = (length - MAX_LOG_BYTES).coerceAtLeast(0L)
            if (start > 0L) input.skip(start)
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    private fun string(resId: Int): String = GlobalContext.getString(resId)
}