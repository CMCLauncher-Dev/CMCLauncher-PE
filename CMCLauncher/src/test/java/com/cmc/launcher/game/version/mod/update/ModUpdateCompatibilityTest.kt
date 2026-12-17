package com.cmc.launcher.game.version.mod.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ModUpdateCompatibilityTest {
    private val old = Instant.parse("2025-01-01T00:00:00Z")
    private val recent = old.plusSeconds(1)

    @Test
    fun acceptsOnlyAnExplicitlyCompatibleNewerVersion() {
        val game = arrayOf("1.20.1")
        assertTrue(isCompatibleModUpdate("1.20.1", "Fabric", game, listOf("fabric"), recent, old))
        assertFalse(isCompatibleModUpdate("1.20.2", "Fabric", game, listOf("Fabric"), recent, old))
        assertFalse(isCompatibleModUpdate("1.20.1", "Fabric", game, listOf("Forge"), recent, old))
        assertFalse(isCompatibleModUpdate("1.20.1", "Forge", game, listOf("NeoForge"), recent, old))
        assertFalse(isCompatibleModUpdate("1.20.1", "Forge", game, emptyList(), recent, old))
        assertFalse(isCompatibleModUpdate("1.20.1", "Fabric", game, listOf("Fabric"), old, old))
    }
}
