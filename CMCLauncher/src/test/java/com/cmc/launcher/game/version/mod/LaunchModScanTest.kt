package com.cmc.launcher.game.version.mod

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LaunchModScanTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scan = LaunchModScan()
    private val mods get() = folder.root

    private fun writeMod(name: String, id: String, directory: File = mods): File {
        val file = File(directory, name)
        val json = """{"id":"$id","name":"Example","version":"1.0","icon":"icon.png"}"""
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write(json.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("icon.png"))
            zip.write(byteArrayOf(1, 2, 3))
            zip.closeEntry()
        }
        return file
    }

    @Test
    fun unchangedModsAreReusedOnlyOnceWithoutIcons() = runBlocking {
        writeMod("example.jar", "example")
        val first = scan.precheck(mods).single()
        assertNull(first.icon)
        assertSame(first, scan.consume(mods).single())
        assertNotSame(first, scan.consume(mods).single())
        assertEquals(3, AllModReader(mods).readAllLocals().single().icon?.size)
    }

    @Test
    fun onlyOneOf128FilesNeedsNewMetadataAfterAnEdit() = runBlocking {
        repeat(128) { writeMod("mod$it.jar", "mod$it") }
        val before = scan.precheck(mods).associateBy { it.file }
        writeMod("mod23.jar", "changed_mod_23_with_a_different_length")
        val after = scan.consume(mods)
        assertEquals(128, after.size)
        assertEquals(127, after.count { before[it.file] === it })
        assertEquals(127, scan.reusedCount)
        assertEquals("changed_mod_23_with_a_different_length", after.single { it.file.name == "mod23.jar" }.id)
    }

    @Test
    fun changedTimestampInvalidatesUnchangedSize() = runBlocking {
        val jar = writeMod("example.jar", "example")
        val first = scan.precheck(mods).single()
        val modified = jar.lastModified()
        assertTrue(jar.setLastModified(modified - 10_000L))
        assertTrue(jar.lastModified() != modified)
        assertNotSame(first, scan.consume(mods).single())
        assertEquals(0, scan.reusedCount)
    }

    @Test
    fun replacementWithSameSizeAndTimeInvalidatesFileKey() = runBlocking {
        val original = writeMod("same.jar", "same")
        val first = scan.precheck(mods).single()
        val copy = File(mods, "temp").toPath()
        Files.copy(original.toPath(), copy, StandardCopyOption.COPY_ATTRIBUTES)
        Files.move(copy, original.toPath(), StandardCopyOption.REPLACE_EXISTING)
        assertNotSame(first, scan.consume(mods).single())
    }

    @Test
    fun additionsRemovalsAndDisableRenameAreReflected() = runBlocking {
        val removed = writeMod("old.jar", "old")
        val active = writeMod("active.jar", "active")
        scan.precheck(mods)
        assertTrue(removed.delete())
        assertTrue(active.renameTo(File(mods, "active.jar.disabled")))
        writeMod("new.jar", "newmod")
        val current = scan.consume(mods).associateBy { it.id }
        assertEquals(setOf("newmod", "active"), current.keys)
        assertTrue(current.getValue("active").file.isDisabled())
    }

    @Test
    fun anotherDirectoryAndSkippedPrecheckReadFreshFiles() = runBlocking {
        val other = folder.newFolder("other")
        writeMod("same.jar", "first")
        writeMod("same.jar", "second", other)
        scan.precheck(mods)
        assertEquals("second", scan.consume(other).single().id)
        assertEquals("first", LaunchModScan().consume(mods).single().id)
    }
}