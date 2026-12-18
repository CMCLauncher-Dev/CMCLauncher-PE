package com.cmc.launcher.game.version.installed.utils

import com.cmc.launcher.game.addons.modloader.ModLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VersionInfoScanTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun readerKeepsBomUnicodeQuickPlayAndClassifierSemantics() {
        val file = files.newFile().apply {
            writeText("\uFEFF" + """{"id":"资料库","type":"release","libraries":[{"name":"org.example:utility"},{"name":"net.minecraftforge:forge:1.20.4-49.1.0:classifier"}],"arguments":{"game":[{"rules":[{"features":{"has_quick_plays_support":true,"is_quick_play_singleplayer":true}}]}]}}""")
        }
        val info = requireNotNull(parseJsonToVersionInfo(file))
        assertEquals("资料库", info.minecraftVersion)
        assertEquals("49.1.0", info.getLoader(ModLoader.FORGE)?.version)
        assertEquals(true, info.quickPlay.hasQuickPlaysSupport)
        assertEquals(true, info.quickPlay.isQuickPlaySingleplayer)
    }

    @Test
    fun malformedCoordinateOrTrailingJsonStillRejectsManifest() {
        val file = files.newFile()
        file.writeText("""{"id":"x","libraries":[{"name":"malformed"}]}""")
        assertNull(parseJsonToVersionInfo(file))
        file.writeText("""{"id":"x"} {}""")
        assertNull(parseJsonToVersionInfo(file))
    }
}
