package com.cmc.launcher.game

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.download.game.LibraryDownloadPlan
import com.cmc.launcher.game.version.download.DownloadTask
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModIssue
import com.cmc.launcher.game.version.mod.ModIssueChecker
import com.cmc.launcher.game.version.mod.ModIssueType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

class PlanningBenchmarkTest {
    private val urls = listOf("https://example.invalid/library")

    private fun <T> compare(label: String, baseline: () -> T, indexed: () -> T) {
        fun measure(operation: () -> T): Pair<T, Long> {
            val start = System.nanoTime()
            val result = operation()
            return result to (System.nanoTime() - start)
        }

        repeat(2) { assertEquals(baseline(), indexed()) }
        repeat(10) { round ->
            val oldFirst = round % 2 == 0
            val first = measure(if (oldFirst) baseline else indexed)
            val second = measure(if (oldFirst) indexed else baseline)
            assertEquals(first.first, second.first)
            val oldNs = if (oldFirst) first.second else second.second
            val newNs = if (oldFirst) second.second else first.second
            println("planning $label round=$round old_ns=$oldNs new_ns=$newNs")
        }
    }

    @Test
    fun fiveThousandDistinctTargets() {
        val targets = List(5000) { File("libraries/artifact-$it.jar").absoluteFile }
        val expected = LibraryDownloadPlan()
        for (file in targets) expected.add(urls, null, file, 1L)
        assertEquals(targets, expected.start().map { it.targetFile })
        compare(
            label = "libraries5000",
            baseline = {
                val queue = ConcurrentLinkedQueue<DownloadTask>()
                for (file in targets) {
                    if (queue.any { it.targetFile.absolutePath == file.absolutePath }) continue
                    queue.add(DownloadTask(urls, true, file, null, 1L))
                }
                queue.toList().map { it.targetFile }
            },
            indexed = {
                val plan = LibraryDownloadPlan()
                for (file in targets) plan.add(urls, null, file, 1L)
                plan.start().map { it.targetFile }
            }
        )
    }

    @Test
    fun oneThousandModsMissingTheSameDependency() {
        val mods = List(1000) {
            LocalMod(
                modFile = File("mods/addon-$it.jar").absoluteFile,
                fileSize = 1L,
                id = "addon$it",
                loader = ModLoader.FABRIC,
                name = "Addon $it",
                authors = emptyList(),
                dependencies = mapOf("core" to ">=1")
            )
        }
        compare(
            label = "shared1000",
            baseline = { mergeMissingBySplittingNames(mods) },
            indexed = { ModIssueChecker.check(mods) }
        )
    }

    private fun mergeMissingBySplittingNames(mods: List<LocalMod>): List<ModIssue> {
        val issues = mutableListOf<ModIssue>()
        for (mod in mods) {
            for ((dependency, version) in mod.dependencies) {
                val existing = issues.firstOrNull {
                    it.type == ModIssueType.MISSING_DEPENDENCY && it.detail == dependency
                }
                if (existing == null) {
                    issues += ModIssue(
                        ModIssueType.MISSING_DEPENDENCY,
                        mod.name,
                        dependency,
                        version,
                        mod.file.absolutePath
                    )
                    continue
                }
                val names = existing.modName.split(", ").map { it.trim() } + mod.name
                issues[issues.indexOf(existing)] = existing.copy(
                    modName = names.distinct().joinToString(", "),
                    versions = listOf(existing.versions, version)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" | ")
                )
            }
        }
        return issues
    }
}
