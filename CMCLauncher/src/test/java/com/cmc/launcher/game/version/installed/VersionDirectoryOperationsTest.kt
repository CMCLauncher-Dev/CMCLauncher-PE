package com.cmc.launcher.game.version.installed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.FileAlreadyExistsException

class VersionDirectoryOperationsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun sameNameLeavesInstanceUntouched() {
        val source = instance()
        VersionDirectoryOperations.rename(source, "old")
        assertEquals("json", File(source, "old.json").readText())
        assertEquals("jar", File(source, "old.jar").readText())
    }

    @Test
    fun existingDestinationPreservesBothInstances() {
        val source = instance()
        val target = temp.newFolder("new")
        File(target, "new.json").writeText("other")
        assertThrows(FileAlreadyExistsException::class.java) {
            VersionDirectoryOperations.rename(source, "new")
        }
        assertEquals("other", File(target, "new.json").readText())
        assertEquals("json", File(source, "old.json").readText())
        assertEquals("jar", File(source, "old.jar").readText())
    }

    @Test
    fun dropsNeitherSourceNorConflictingPayload() {
        val source = instance()
        File(source, "new.jar").writeText("other")
        assertThrows(IllegalStateException::class.java) {
            VersionDirectoryOperations.rename(source, "new")
        }
        assertFalse(File(temp.root, "new").exists())
        assertEquals("other", File(source, "new.jar").readText())
        assertEquals("jar", File(source, "old.jar").readText())
    }

    @Test
    fun renamedInstanceKeepsWorldAndRenamesGameFiles() {
        val source = instance()
        File(source, "saves").mkdir()
        File(source, "saves/world").writeText("world")
        VersionDirectoryOperations.rename(source, "new")
        val target = File(temp.root, "new")
        assertFalse(source.exists())
        assertFalse(File(target, "old.json").exists())
        assertFalse(File(target, "old.jar").exists())
        assertEquals("json", File(target, "new.json").readText())
        assertEquals("jar", File(target, "new.jar").readText())
        assertEquals("world", File(target, "saves/world").readText())
    }

    @Test
    fun refusesNamesThatEscapeVersionsDirectory() {
        val source = instance()
        for (name in listOf("..", ".", "", " ", "../out", "/out", "folder\\out", "in\u0000valid")) {
            assertThrows(IllegalArgumentException::class.java) {
                VersionDirectoryOperations.rename(source, name)
            }
        }
        assertTrue(File(source, "old.json").exists())
    }

    private fun instance(): File = temp.newFolder("old").apply {
        File(this, "old.json").writeText("json")
        File(this, "old.jar").writeText("jar")
    }
}
