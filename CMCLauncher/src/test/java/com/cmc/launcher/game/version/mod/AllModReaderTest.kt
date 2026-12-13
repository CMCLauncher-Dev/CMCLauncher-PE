package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.reader.FabricModMetadataReader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AllModReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val icon = byteArrayOf(4, 8, 15, 16)
    private val fabric = """
        {
            "id":"testmod", "name":"Test", "version":"1.0",
            "icon":"assets/logo.png", "authors":["Alex"],
            "depends":{"api":["1.0","2.0"]}
        }
    """.trimIndent()

    private fun ZipOutputStream.entry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private fun ZipOutputStream.text(name: String, value: String) = entry(name, value.toByteArray())

    private fun jar(name: String, content: ZipOutputStream.() -> Unit): File {
        val file = folder.newFile(name)
        ZipOutputStream(file.outputStream()).use { it.content() }
        return file
    }

    private fun scan(includeIcons: Boolean = false): List<LocalMod> = runBlocking {
        AllModReader(folder.root).readAllLocals(includeIcons)
    }

    @Test
    fun launchKeepsMetadataAndManagementKeepsIcon() {
        val file = jar("example.JAR.disabled") {
            text("fabric.mod.json", fabric)
            entry("assets/logo.png", icon)
            text("optifine/Installer.class", "only one marker")
            text("pack.mcmeta", "{}")
        }
        val mod = scan().single()
        assertEquals(file, mod.file)
        assertTrue(mod.file.isDisabled())
        assertEquals(ModLoader.FABRIC, mod.loader)
        assertEquals(listOf("Alex"), mod.authors)
        assertEquals("1.0,2.0", mod.dependencies["api"])
        assertNull(mod.icon)
        val full = runBlocking { AllModReader(folder.root).readAllForRemote().single().localMod }
        assertArrayEquals(icon, full.icon)
        assertEquals(mod.id, full.id)
        assertEquals(mod.dependencies, full.dependencies)
    }

    @Test
    fun apacheReaderHonorsSameIconPolicy() {
        val file = jar("apache.jar") {
            text("fabric.mod.json", fabric)
            entry("assets/logo.png", icon)
        }
        ModArchive.openApache(file, false).use { archive ->
            val mod = requireNotNull(FabricModMetadataReader.read(archive))
            assertEquals("testmod", mod.id)
            assertNull(mod.icon)
        }
        ModArchive.openApache(file, true).use { archive ->
            assertArrayEquals(icon, FabricModMetadataReader.read(archive)?.icon)
        }
    }

    @Test
    fun bothOptiFineMarkersTakePriorityOverFabric() {
        jar("combined.jar") {
            text("fabric.mod.json", fabric)
            text("optifine/Installer.class", "")
            text("optifine/OptiFineTweaker.class", "")
            text("Config.class", "OptiFine_1.20_HD_U")
        }
        val mod = scan().single()
        assertEquals(ModLoader.OPTIFINE, mod.loader)
        assertEquals("HD U", mod.version)
    }

    @Test
    fun oldForgeAcceptsBothLayouts() {
        jar("list.jar") {
            text("mcmod.info", """[{"modid":"first","name":"First"}]""")
        }
        jar("wrapped.jar") {
            text("mcmod.info", """{"modList":[{"modid":"second","name":"Second"}]}""")
        }
        assertEquals(setOf("first", "second"), scan().map { it.id }.toSet())
    }

    @Test
    fun quiltPreservesRequiredAndUnlessDependencies() {
        jar("quilt.jar") {
            text("quilt.mod.json", """
                {"schema_version":1,"quilt_loader":{
                    "id":"quilt","version":"1","metadata":{"name":"Quilt","description":""},
                    "depends":[{"id":"api","unless":{"id":"replacement"}},{"id":"opt","optional":true}]
                }}
            """.trimIndent())
        }
        val mod = scan().single()
        assertEquals(ModLoader.QUILT, mod.loader)
        assertEquals(setOf("api"), mod.dependencies.keys)
        assertEquals("replacement", mod.unlessDependencies["api"])
    }

    @Test
    fun nestedJarFindsEarlyIconAndLateManifest() {
        val nested = ByteArrayOutputStream()
        ZipOutputStream(nested).use { zip ->
            zip.entry("icon.png", icon)
            zip.entry("data/unused.bin", ByteArray(1024 * 1024))
            zip.text("META-INF/neoforge.mods.toml", """
                [[mods]]
                modId="nested"
                displayName="Nested"
                version="${'$'}{file.jarVersion}"
                logoFile="icon.png"
            """.trimIndent())
            zip.text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nImplementation-Version: 2.4\r\n\r\n")
        }
        jar("outer.jar") {
            text("META-INF/jarjar/metadata.json", """{"jars":[{"path":"lib.jar"}]}""")
            entry("lib.jar", nested.toByteArray())
        }
        val mod = scan().single()
        assertEquals("nested", mod.id)
        assertEquals(ModLoader.NEOFORGE, mod.loader)
        assertEquals("2.4", mod.version)
        assertNull(mod.icon)
        assertArrayEquals(icon, scan(includeIcons = true).single().icon)
    }

    @Test
    fun missingAndUnknownMetadataDoNotHideOtherFiles() {
        folder.newFolder("not-a-mod.jar")
        jar("unknown.jar") { text("other.txt", "data") }
        jar("resource.zip.disabled") {
            text("pack.mcmeta", """{"pack":{"pack_format":1,"description":"Resources"}}""")
        }
        jar("legacy.litemod") {
            text("litemod.json", """{"name":"Lite","version":"1","mcversion":"1.12","author":"A; B"}""")
        }
        val mods = scan()
        assertEquals(3, mods.size)
        assertTrue(mods.single { it.file.name == "unknown.jar" }.notMod)
        assertEquals("resource.zip", mods.single { it.loader == ModLoader.PACK }.name)
        assertEquals(listOf("A", "B"), mods.single { it.loader == ModLoader.LITE_LOADER }.authors)
    }

    @Test
    fun forgeKeepsDependenciesAndTakesPriorityOverFabric() {
        jar("multi.jar") {
            text("fabric.mod.json", fabric)
            text("META-INF/mods.toml", """
                [[mods]]
                modId="sample"
                displayName="Sample"
                version="1"
                [[dependencies.sample]]
                modId="required"
                versionRange="[3,)"
                mandatory=true
            """.trimIndent())
        }
        val mod = scan().single()
        assertEquals(ModLoader.FORGE, mod.loader)
        assertEquals("[3,)", mod.dependencies["required"])
    }
}
