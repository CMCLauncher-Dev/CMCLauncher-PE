package com.cmc.launcher.game.launch

import com.cmc.launcher.game.versioninfo.models.GameManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LaunchManifestTest {
    private fun manifest(entry: String, parent: String? = null) = GameManifest().apply {
        mainClass = entry
        inheritsFrom = parent
    }

    @Test
    fun standaloneRoundTripSkipsDisk() {
        val source = manifest("example.Main")
        val prepared = LaunchManifest.resolve(source, null) { it }
        val json = prepared.encode()
        assertFalse(json.contains('\n'))
        val restored = LaunchManifest.restore(json, prepared.clientParent) {
            error("Unexpected disk load")
        }
        assertEquals("example.Main", restored.manifest.mainClass)
        assertNull(restored.clientParent)
    }

    @Test
    fun twoMergesKeepDirectParentForClientJar() {
        val source = manifest("example.Child", "loader")
        val intermediate = manifest("example.Child", "base")
        val resolved = manifest("example.Child")
        val prepared = LaunchManifest.resolve(source, null) {
            when (it) {
                source -> intermediate
                intermediate -> resolved
                else -> error("Unexpected extra merge")
            }
        }
        assertSame(resolved, prepared.manifest)
        val restored = LaunchManifest.restore(prepared.encode(), prepared.clientParent) {
            error("Unexpected disk load")
        }
        assertNull(restored.manifest.inheritsFrom)
        assertEquals("loader", restored.clientParent)
    }

    @Test
    fun patchIsProcessedOnceAndKeepsOriginalParent() {
        val source = manifest("example.Original", "base")
        val patch = manifest("example.Patched")
        var merges = 0
        val result = LaunchManifest.resolve(source, patch) {
            assertSame(patch, it)
            merges++
            it
        }
        assertEquals(1, merges)
        assertEquals("base", result.clientParent)
        assertEquals("example.Patched", result.manifest.mainClass)
    }

    @Test
    fun invalidPayloadReloadsBothManifestAndParent() {
        val disk = LaunchManifest(manifest("example.Disk"), "disk-parent")
        val inputs = listOf(null, "", "null", "{", "{}", "[]")
        var reloads = 0
        for (json in inputs) {
            val result = LaunchManifest.restore(json, "stale-parent") {
                reloads++
                disk
            }
            assertSame(disk, result)
        }
        assertEquals(inputs.size, reloads)
    }
}
