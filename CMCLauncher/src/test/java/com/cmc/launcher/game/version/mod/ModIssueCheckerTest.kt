package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.addons.modloader.ModLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModIssueCheckerTest {
    private fun mod(
        id: String,
        name: String = id,
        version: String = "1.0",
        loader: ModLoader = ModLoader.FABRIC,
        dependencies: Map<String, String> = emptyMap(),
        unless: Map<String, String> = emptyMap(),
        filename: String = "$id.jar",
        notMod: Boolean = false
    ) = LocalMod(
        modFile = File(filename),
        fileSize = 1L,
        id = id,
        loader = loader,
        name = name,
        version = version,
        authors = emptyList(),
        notMod = notMod,
        dependencies = dependencies,
        unlessDependencies = unless
    )

    @Test
    fun keepsWholeNamesAndDistinctNonBlankRequirements() {
        val mods = listOf(
            mod("one", "A, B", dependencies = mapOf("core" to ">=1")),
            mod("two", "B", dependencies = mapOf("core" to "2 || 3")),
            mod("three", "A, B", dependencies = mapOf("core" to ">=1")),
            mod("four", "C", dependencies = mapOf("core" to "  "))
        )
        val issue = ModIssueChecker.check(mods).single()
        assertEquals(ModIssueType.MISSING_DEPENDENCY, issue.type)
        assertEquals("A, B, B, C", issue.modName)
        assertEquals(">=1 | 2 || 3", issue.versions)
        assertEquals(mods.first().file.absolutePath, issue.filePath)
    }

    @Test
    fun aggregatesAThousandDependentsInEncounterOrder() {
        val mods = List(1000) {
            val requirement = if (it % 2 == 0) "1" else "2"
            mod("addon$it", dependencies = mapOf("core" to requirement))
        }
        val issue = ModIssueChecker.check(mods).single()
        assertEquals("core", issue.detail)
        assertEquals(mods.joinToString(", ") { it.name }, issue.modName)
        assertEquals("1 | 2", issue.versions)
    }

    @Test
    fun respectsPlatformIdsAlternativesAndDisabledFiles() {
        val dependencies = mapOf(
            "minecraft" to "1",
            "java" to "1",
            "forge" to "1",
            "neoforge" to "1",
            "fabricloader" to "1",
            "quilt_loader" to "1",
            "quilt_base" to "1",
            "primary" to "*"
        )
        val addon = mod("addon", dependencies = dependencies, unless = mapOf("primary" to "alt"))
        val ignored = mapOf("unrelated" to "1")
        val mods = listOf(
            addon,
            mod("alt", filename = "alt.jar.DISABLED", dependencies = ignored),
            mod("primary", notMod = true, dependencies = ignored),
            mod(" ", dependencies = ignored)
        )
        assertEquals("primary", ModIssueChecker.check(mods).single().detail)
        assertTrue(ModIssueChecker.check(mods + mod("alt")).isEmpty())
    }

    @Test
    fun preservesMixedIssueOrderAndUsesFirstInstalledVersion() {
        val deps = linkedMapOf("z" to "1", "core" to ">=2", "a" to "*")
        val mods = listOf(
            mod("one", loader = ModLoader.QUILT, dependencies = deps),
            mod("core", loader = ModLoader.NEOFORGE),
            mod("core", version = "2.0", loader = ModLoader.FORGE),
            mod("two", dependencies = mapOf("z" to "2", "core" to ">=1")),
            mod("unknown", loader = ModLoader.UNKNOWN)
        )
        val issues = ModIssueChecker.check(mods)
        val types = listOf(
            ModIssueType.LOADER_MISMATCH,
            ModIssueType.LOADER_MISMATCH,
            ModIssueType.DUPLICATE_ID,
            ModIssueType.MISSING_DEPENDENCY,
            ModIssueType.VERSION_MISMATCH,
            ModIssueType.MISSING_DEPENDENCY
        )
        assertEquals(types, issues.map { it.type })
        assertEquals(listOf("Fabric", "Forge", "core", "z", "core", "a"), issues.map { it.detail })
        assertEquals("1.0 / 2.0", issues[2].versions)
        assertEquals("one, two", issues[3].modName)
        assertEquals("1.0 / >=2", issues[4].versions)
    }
}
