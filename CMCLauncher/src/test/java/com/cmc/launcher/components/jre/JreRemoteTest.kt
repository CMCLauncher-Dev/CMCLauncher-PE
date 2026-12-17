package com.cmc.launcher.components.jre

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JreRemoteTest {
    @Test
    fun bundledManifestUsesAssetDirectoryNames() {
        val universal = RemoteJreFile(name = "universal.tar.xz")
        val arm64 = RemoteJreFile(name = "bin-arm64.tar.xz")
        val x86 = RemoteJreFile(name = "bin-x86_64.tar.xz")
        val packs = listOf("jre-8", "jre-17", "jre-21", "jre-25").associateWith {
            RemoteJrePack(version = "release", files = listOf(x86, universal, arm64))
        }

        for (jre in Jre.entries) {
            assertEquals(RemoteJrePack("release", listOf(universal, arm64)), JreRemote.packFor(packs, jre, "arm64"))
            assertEquals(RemoteJrePack("release", listOf(universal, x86)), JreRemote.packFor(packs, jre, "x86_64"))
            assertNull(JreRemote.packFor(packs, jre, "unsupported"))
        }
    }

    @Test
    fun bothRuntimeArchivesMustExist() {
        val onlyUniversal = RemoteJrePack(files = listOf(RemoteJreFile("universal.tar.xz")))
        val onlyBins = RemoteJrePack(files = listOf(RemoteJreFile("bin-arm64.tar.xz")))

        assertNull(JreRemote.packFor(mapOf("jre-21" to onlyUniversal), Jre.JRE_21, "arm64"))
        assertNull(JreRemote.packFor(mapOf("jre-21" to onlyBins), Jre.JRE_21, "arm64"))
        assertNull(JreRemote.packFor(mapOf("jre-25" to onlyBins), Jre.JRE_21, "arm64"))
    }
}
