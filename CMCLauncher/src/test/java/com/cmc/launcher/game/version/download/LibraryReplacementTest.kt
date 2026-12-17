package com.cmc.launcher.game.version.download

import com.cmc.launcher.game.versioninfo.models.GameManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryReplacementTest {
    @Test
    fun replacementRulesPreserveLegacyVersionParsing() {
        val expected = mapOf(
            "net.java.dev.jna:jna:5.12.1:compat" to "net.java.dev.jna:jna:5.13.0",
            "com.github.oshi:oshi-core:6.2.custom" to "com.github.oshi:oshi-core:6.3.0",
            "org.ow2.asm:asm-all:" to "org.ow2.asm:asm-all:5.0.4"
        )
        expected.forEach { (original, name) ->
            assertEquals(name, getLibraryReplacement(original)?.newName)
        }
        listOf("net.java.dev.jna:jna:5.13.0", "net.java.dev.jna:jna", "org.ow2.asm:asm:4.2", "example:oshi-core:6.2.1").forEach {
            assertNull(getLibraryReplacement(it))
        }
    }

    @Test
    fun manifestOnlyMutatesLibrariesMatchingReplacementRules() {
        val original = GameManifest.Library().apply { name = "example:library:1.2.3" }
        val replaced = GameManifest.Library().apply { name = "net.java.dev.jna:jna:5.12.1" }
        processLibraries { listOf(original, replaced) }
        assertEquals("example:library:1.2.3", original.name)
        assertNull(original.downloads)
        assertEquals("net.java.dev.jna:jna:5.13.0", replaced.name)
        assertEquals("net/java/dev/jna/jna/5.13.0/jna-5.13.0.jar", replaced.downloads.artifact.path)
    }

    @Test
    fun malformedUnfilteredLibraryStopsManifestProcessing() {
        val first = GameManifest.Library().apply { name = "net.java.dev.jna:jna:5.12.1" }
        val malformed = GameManifest.Library().apply { name = "broken:coordinate" }
        val after = GameManifest.Library().apply { name = "com.github.oshi:oshi-core:6.2.0" }
        processLibraries { listOf(first, malformed, after) }
        assertEquals("net.java.dev.jna:jna:5.13.0", first.name)
        assertEquals("com.github.oshi:oshi-core:6.2.0", after.name)
        assertNull(after.downloads)
    }
}
