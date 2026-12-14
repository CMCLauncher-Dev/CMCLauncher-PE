package com.cmc.launcher.game.version.mod

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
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

class ModScanCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val mods get() = folder.newFolder("mods")
    private fun writeMod(directory: File, name: String, id: String): File {
        val file = File(directory, name)
        val json = """{"id":"$id","name":"$id","version":"1.0","depends":{"api":"[1,)"}}"""
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write(json.toByteArray())
            zip.closeEntry()
        }
        return file
    }

    private fun findCacheDirectory(directory: File): File =
        directory.parentFile!!.listFiles()!!.single {
            it.isDirectory && it.name.startsWith(MOD_SCAN_CACHE_DIRECTORY_PREFIX)
        }

    @Test
    fun cacheSurvivesNewScannerAndReusesMetadata() = runBlocking {
        val directory = mods
        writeMod(directory, "example.jar", "example")

        val first = LaunchModScan().precheck(directory).single()
        val secondScan = LaunchModScan()
        val second = secondScan.precheck(directory).single()

        assertEquals("example", second.id)
        assertNotSame(first, second)
        assertEquals(1, secondScan.reusedCount)
    }

    @Test
    fun cacheReuseKeepsDependencyFieldsAndDisabledState() = runBlocking {
        val directory = mods
        val file = writeMod(directory, "example.jar.disabled", "example")
        val first = LaunchModScan().precheck(directory).single()
        val second = LaunchModScan().precheck(directory).single()

        assertEquals(first.id, second.id)
        assertEquals(first.dependencies, second.dependencies)
        assertTrue(second.file.isDisabled())
        assertEquals(file.absolutePath, second.file.absolutePath)
    }

    @Test
    fun changedFileKeyInvalidatesPersistentEntry() = runBlocking {
        val directory = mods
        val original = writeMod(directory, "example.jar", "original")
        LaunchModScan().precheck(directory)
        val replacement = File(directory, "replacement.jar")
        writeMod(directory, replacement.name, "replacement")
        Files.move(
            replacement.toPath(),
            original.toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )

        val scan = LaunchModScan()
        val result = scan.precheck(directory).single()

        assertEquals("replacement", result.id)
        assertEquals(0, scan.reusedCount)
    }

    @Test
    fun malformedCacheIsIgnoredAndReplaced() = runBlocking {
        val directory = mods
        writeMod(directory, "example.jar", "example")
        LaunchModScan().precheck(directory)
        val cacheDirectory = findCacheDirectory(directory)
        val cacheFile = cacheDirectory.listFiles()!!.single { it.name == "metadata.json" }
        val marker = cacheDirectory.listFiles()!!.single { it.name == "metadata.cache" }
        cacheFile.writeText("not-json")
        marker.writeText("1:1")

        val scan = LaunchModScan()
        assertEquals("example", scan.precheck(directory).single().id)
        assertEquals(0, scan.reusedCount)
        assertTrue(cacheFile.readText().contains("cacheVersion"))
    }

    @Test
    fun parserVersionChangeInvalidatesExistingDocument() = runBlocking {
        val directory = mods
        writeMod(directory, "example.jar", "example")
        LaunchModScan().precheck(directory)
        val cacheDirectory = findCacheDirectory(directory)
        val cacheFile = cacheDirectory.listFiles()!!.single { it.name == "metadata.json" }
        val marker = cacheDirectory.listFiles()!!.single { it.name == "metadata.cache" }
        cacheFile.writeText(cacheFile.readText().replace("\"parserVersion\": 1", "\"parserVersion\": 2"))
        marker.writeText("1:1")

        val scan = LaunchModScan()
        assertEquals("example", scan.precheck(directory).single().id)
        assertEquals(0, scan.reusedCount)
    }

    @Test
    fun sameFileObjectIsStillReusedBetweenPrecheckAndConsume() = runBlocking {
        val directory = mods
        writeMod(directory, "example.jar", "example")
        val scan = LaunchModScan()
        val first = scan.precheck(directory).single()
        val second = scan.consume(directory).single()

        assertSame(first, second)
        assertEquals(1, scan.reusedCount)
    }
}
