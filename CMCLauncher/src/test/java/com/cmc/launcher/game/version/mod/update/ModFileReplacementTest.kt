package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.utils.file.calculateFileSha1
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ModFileReplacementTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun movesNewVersionAndPreservesDisabledState() = runBlocking {
        val mods = temporary.newFolder("mods")
        val installed = File(mods, "old.jar.disabled").apply { writeText("original") }
        val staged = stagedFile(mods)
        replaceModFile(mods, installed, staged, "new.jar", calculateFileSha1(installed), calculateFileSha1(staged))
        assertFalse(installed.exists())
        assertFalse(File(mods, "new.jar").exists())
        assertEquals("replacement", File(mods, "new.jar.disabled").readText())
    }

    @Test
    fun atomicallyReplacesSameName() = runBlocking {
        val mods = temporary.newFolder("mods")
        val installed = File(mods, "mod.jar").apply { writeText("original") }
        val staged = stagedFile(mods)
        replaceModFile(mods, installed, staged, installed.name, calculateFileSha1(installed), calculateFileSha1(staged))
        assertEquals("replacement", installed.readText())
        assertFalse(staged.exists())
    }

    @Test
    fun keepsExistingFilesOnCollision() = runBlocking {
        val mods = temporary.newFolder("mods")
        val installed = File(mods, "mod.jar").apply { writeText("original") }
        val collision = File(mods, "new.jar").apply { writeText("keep") }
        val staged = stagedFile(mods)
        val failure = runCatching {
            replaceModFile(mods, installed, staged, collision.name, calculateFileSha1(installed), calculateFileSha1(staged))
        }
        assertNotNull(failure.exceptionOrNull())
        assertEquals("original", installed.readText())
        assertEquals("keep", collision.readText())
    }

    @Test
    fun refusesChangedSourceAndMismatchedDownload() = runBlocking {
        val mods = temporary.newFolder("mods")
        val installed = File(mods, "mod.jar").apply { writeText("original") }
        val staged = stagedFile(mods)
        val oldHash = calculateFileSha1(installed)
        val newHash = calculateFileSha1(staged)
        installed.writeText("edited")
        assertTrue(runCatching { replaceModFile(mods, installed, staged, "new.jar", oldHash, newHash) }.isFailure)
        installed.writeText("original")
        staged.writeText("corrupt")
        assertTrue(runCatching { replaceModFile(mods, installed, staged, "new.jar", oldHash, newHash) }.isFailure)
        assertEquals("original", installed.readText())
        assertFalse(File(mods, "new.jar").exists())
    }

    @Test
    fun rejectsUnsafeOrUnsupportedFileNames() {
        for (name in listOf("../new.jar", "sub/new.jar", "sub\\new.jar", ".hidden.jar", "new.jar.disabled", "new.apk", "C:new.jar", "new\n.jar")) {
            assertFalse(name, name.isModUpdateFileName())
        }
        assertTrue("allowed.JAR".isModUpdateFileName())
    }

    private fun stagedFile(mods: File): File =
        File(Files.createTempDirectory(mods.toPath(), ".update-").toFile(), "new.jar").apply {
            writeText("replacement")
        }
}
