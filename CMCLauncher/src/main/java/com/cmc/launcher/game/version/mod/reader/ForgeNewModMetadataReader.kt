package com.cmc.launcher.game.version.mod.reader

import com.moandjiezana.toml.Toml
import com.google.gson.JsonObject
import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.ForgeNewModMetadata
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.file.UnpackZipException
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.jar.Attributes
import java.util.jar.Manifest
import java.util.zip.ZipFile as JDKZipFile
import java.util.zip.ZipInputStream

private const val TAG = "ForgeNewMetadata"
private const val JARJAR_METADATA = "META-INF/jarjar/metadata.json"

object ForgeNewModMetadataReader : ModMetadataReader {
    private const val ACC_FORGE = 0x01
    private const val ACC_NEO_FORGED = 0x02

    override suspend fun fromLocal(modFile: File): LocalMod = withContext(Dispatchers.IO) {
        try {
            JDKZipFile(modFile).use { zip ->

                runCatching {
                    readFromToml(
                        zip = zip,
                        tomlPath = "META-INF/mods.toml",
                        loaderACC = ACC_FORGE or ACC_NEO_FORGED,
                        defaultLoader = ModLoader.FORGE,
                        modFile = modFile
                    )
                }.onSuccess { return@withContext it }

                runCatching {
                    readFromToml(
                        zip = zip,
                        tomlPath = "META-INF/neoforge.mods.toml",
                        loaderACC = ACC_NEO_FORGED,
                        defaultLoader = ModLoader.NEOFORGE,
                        modFile = modFile
                    )
                }.onSuccess { return@withContext it }

                runCatching {
                    readFromNestedJar(zip, modFile)
                }.onSuccess { return@withContext it }

                throw UnpackZipException("File $modFile is not a Forge 1.13+ or NeoForge mod.")
            }
        } catch (e: Exception) {
            if (e !is UnpackZipException) return@withContext readWithApacheZip(modFile)
            else throw e
        }
    }

    private fun readFromToml(
        zip: JDKZipFile,
        tomlPath: String,
        loaderACC: Int,
        defaultLoader: ModLoader,
        modFile: File
    ): LocalMod {
        val tomlEntry = zip.getEntry(tomlPath) ?: throw IOException("TOML file $tomlPath not found")
        zip.getInputStream(tomlEntry).bufferedReader().use { reader ->
            val tomlText = reader.readText()
            val toml = Toml().read(tomlText)
            val tomlMap = toml.toMap() as MutableMap<String, Any?>

            fixAuthorsField(tomlMap)

            val json = GSON.toJsonTree(tomlMap)
            val metadata = GSON.fromJson(json, ForgeNewModMetadata::class.java)
                ?: throw IOException("Failed to parse TOML metadata, file = $modFile")

            if (metadata.mods.isEmpty()) {
                throw IOException("Mod $modFile `$tomlPath` is malformed")
            }

            val mod = metadata.mods[0]
            val jarVersion = readVersion(zip, modFile)
            val resolvedVersion = mod.version.replace("\${file.jarVersion}", jarVersion ?: "")
            val loaderType = analyzeLoader(toml, mod.modId, loaderACC, defaultLoader)
            val icon = zip.tryGetIcon(mod.logoFile ?: metadata.logoFile)
            return LocalMod(
                modFile = modFile,
                fileSize = FileUtils.sizeOf(modFile),
                id = mod.modId,
                loader = loaderType,
                name = mod.displayName,
                description = mod.description,
                version = resolvedVersion,
                authors = mod.authors ?: emptyList(),
                icon = icon,
                dependencies = parseDependencies(tomlText)
            )
        }
    }

    private fun readFromNestedJar(zip: JDKZipFile, modFile: File): LocalMod {
        val metadataEntry = zip.getEntry(JARJAR_METADATA)
            ?: throw IOException("Jar-in-jar metadata not found")
        val metadataText = zip.getInputStream(metadataEntry).bufferedReader().use { it.readText() }
        for (path in nestedJarPaths(metadataText)) {
            val entry = zip.getEntry(path) ?: continue
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            parseNestedJar(bytes, modFile)?.let { return it }
        }
        throw IOException("No nested Forge mod found")
    }

    private fun readFromNestedJarApache(zip: ZipFile, modFile: File): LocalMod {
        val metadataEntry = zip.getEntry(JARJAR_METADATA)
            ?: throw IOException("Jar-in-jar metadata not found")
        val metadataText = zip.getInputStream(metadataEntry).bufferedReader().use { it.readText() }
        for (path in nestedJarPaths(metadataText)) {
            val entry = zip.getEntry(path) ?: continue
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            parseNestedJar(bytes, modFile)?.let { return it }
        }
        throw IOException("No nested Forge mod found")
    }

    private fun nestedJarPaths(metadataText: String): List<String> {
        val root = runCatching { GSON.fromJson(metadataText, JsonObject::class.java) }
            .getOrNull() ?: return emptyList()
        val jars = root.get("jars")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return jars.mapNotNull { element ->
            runCatching {
                val path = element.asJsonObject.get("path") ?: return@runCatching null
                if (!path.isJsonPrimitive) null else path.asString
            }.getOrNull()
        }
    }

    private fun parseNestedJar(bytes: ByteArray, modFile: File): LocalMod? {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { stream ->
            while (true) {
                val entry = stream.nextEntry ?: break
                if (!entry.isDirectory) entries[entry.name] = stream.readBytes()
            }
        }
        val neoForgeToml = entries["META-INF/neoforge.mods.toml"]
        val forgeToml = entries["META-INF/mods.toml"]
        val tomlText = (neoForgeToml ?: forgeToml)?.toString(Charsets.UTF_8) ?: return null
        val loaderACC = if (neoForgeToml != null) ACC_NEO_FORGED else ACC_FORGE or ACC_NEO_FORGED
        val defaultLoader = if (neoForgeToml != null) ModLoader.NEOFORGE else ModLoader.FORGE
        val toml = Toml().read(tomlText)
        val tomlMap = toml.toMap() as MutableMap<String, Any?>
        fixAuthorsField(tomlMap)
        val metadata = GSON.fromJson(GSON.toJsonTree(tomlMap), ForgeNewModMetadata::class.java)
            ?: return null
        if (metadata.mods.isEmpty()) return null
        val mod = metadata.mods.first()
        val jarVersion = entries["META-INF/MANIFEST.MF"]?.let { manifestVersion(it) }
        val resolvedVersion = mod.version.replace("\${file.jarVersion}", jarVersion ?: "")
        val iconName = mod.logoFile ?: metadata.logoFile
        return LocalMod(
            modFile = modFile,
            fileSize = FileUtils.sizeOf(modFile),
            id = mod.modId,
            loader = runCatching {
                analyzeLoader(toml, mod.modId, loaderACC, defaultLoader)
            }.getOrDefault(defaultLoader),
            name = mod.displayName,
            description = mod.description,
            version = resolvedVersion,
            authors = mod.authors ?: emptyList(),
            icon = iconName?.let { entries[it] },
            dependencies = parseDependencies(tomlText)
        )
    }

    private fun manifestVersion(bytes: ByteArray): String? = runCatching {
        Manifest(ByteArrayInputStream(bytes)).mainAttributes
            .getValue(Attributes.Name.IMPLEMENTATION_VERSION)
    }.getOrNull()

    private fun parseDependencies(tomlText: String): Map<String, String> {
        val blocks = Regex("""\[\[dependencies\.[^\]]+]]\s*([\s\S]*?)(?=\[\[|\z)""").findAll(tomlText)
        val result = linkedMapOf<String, String>()
        blocks.forEach { match ->
            val body = match.groupValues[1]
            val id = Regex("""modId\s*=\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: return@forEach
            val mandatory = Regex("""mandatory\s*=\s*(true|false)""").find(body)?.groupValues?.get(1) != "false"
            if (!mandatory) return@forEach
            val type = Regex("""type\s*=\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
            if (type != null && !type.equals("required", ignoreCase = true)) return@forEach
            val side = Regex("""side\s*=\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
            if (side.equals("SERVER", ignoreCase = true)) return@forEach
            val version = Regex("""versionRange\s*=\s*"([^"]*)"""").find(body)?.groupValues?.get(1).orEmpty()
            result[id] = version
        }
        return result
    }

    private fun readVersion(zip: JDKZipFile, modFile: File): String? {
        val manifestEntry = zip.getEntry("META-INF/MANIFEST.MF") ?: return null

        return try {
            zip.getInputStream(manifestEntry).use { stream ->
                Manifest(stream).mainAttributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION)
            }
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to parse MANIFEST.MF in file $modFile", e)
            null
        }
    }

    private fun readWithApacheZip(modFile: File): LocalMod {
        val zipFile = ZipFile.builder()
            .setFile(modFile)
            .get()

        zipFile.use { zip ->
            runCatching {
                readFromTomlApache(
                    zip,
                    "META-INF/mods.toml",
                    ACC_FORGE or ACC_NEO_FORGED,
                    ModLoader.FORGE,
                    modFile
                )
            }.onSuccess { return it }

            runCatching {
                readFromTomlApache(
                    zip,
                    "META-INF/neoforge.mods.toml",
                    ACC_NEO_FORGED,
                    ModLoader.NEOFORGE,
                    modFile
                )
            }.onSuccess { return it }

            runCatching {
                readFromNestedJarApache(zip, modFile)
            }.onSuccess { return it }

            throw IOException("File $modFile is not a Forge 1.13+ or NeoForge mod.")
        }
    }

    private fun readFromTomlApache(
        zip: ZipFile,
        tomlPath: String,
        loaderACC: Int,
        defaultLoader: ModLoader,
        modFile: File
    ): LocalMod {
        val tomlEntry = zip.getEntry(tomlPath) ?: throw IOException("TOML file $tomlPath not found")
        zip.getInputStream(tomlEntry).bufferedReader().use { reader ->
            val tomlText = reader.readText()
            val toml = Toml().read(tomlText)
            val tomlMap = toml.toMap() as MutableMap<String, Any?>

            fixAuthorsField(tomlMap)

            val json = GSON.toJsonTree(tomlMap)
            val metadata = GSON.fromJson(json, ForgeNewModMetadata::class.java)
                ?: throw IOException("Failed to parse TOML metadata, file = $modFile")

            if (metadata.mods.isEmpty()) {
                throw IOException("Mod $modFile `$tomlPath` is malformed")
            }

            val mod = metadata.mods[0]
            val jarVersion = readVersionApache(zip, modFile)
            val resolvedVersion = mod.version.replace("\${file.jarVersion}", jarVersion ?: "")
            val loaderType = analyzeLoader(toml, mod.modId, loaderACC, defaultLoader)
            val icon = zip.tryGetIcon(mod.logoFile ?: metadata.logoFile)
            return LocalMod(
                modFile = modFile,
                fileSize = FileUtils.sizeOf(modFile),
                id = mod.modId,
                loader = loaderType,
                name = mod.displayName,
                description = mod.description,
                version = resolvedVersion,
                authors = mod.authors ?: emptyList(),
                icon = icon,
                dependencies = parseDependencies(tomlText)
            )
        }
    }

    private fun readVersionApache(zip: ZipFile, modFile: File): String? {
        val manifestEntry = zip.getEntry("META-INF/MANIFEST.MF") ?: return null

        return try {
            zip.getInputStream(manifestEntry).use { stream ->
                Manifest(stream).mainAttributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION)
            }
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to parse MANIFEST.MF in file $modFile", e)
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun fixAuthorsField(map: MutableMap<String, Any?>) {
        val mods = map["mods"] as? List<Map<String, Any?>> ?: return
        for (mod in mods) {
            val authors = mod["authors"]
            when (authors) {
                is String -> (mod as? MutableMap<String, Any?>)?.set("authors", parseAuthors(authors))
                is List<*> -> Unit
                else -> (mod as? MutableMap<String, Any?>)?.set("authors", emptyList<String>())
            }
        }
    }

    private fun parseAuthors(authors: String?): List<String> {
        return authors?.split(',', ';', '&')?.map {
            it.trim()
        }?.filter {
            it.isNotBlank()
        } ?: emptyList()
    }

    private fun analyzeLoader(
        toml: Toml,
        modID: String,
        loaderACC: Int,
        defaultLoader: ModLoader
    ): ModLoader {
        val depsArray = runCatching {
            toml.getTables("dependencies")
        }.getOrNull()

        val dependencies: List<Map<String, Any>>? = when (depsArray) {
            null -> {
                val depsTable = toml.getTable("dependencies")
                val modDepsArray = depsTable?.getTables(modID)
                modDepsArray?.map { it.toMap() as Map<String, Any> }
            }

            else -> {
                depsArray.map { it.toMap() as Map<String, Any> }
            }
        }

        fun checkLoaderACC(current: Int, target: Int, res: ModLoader): ModLoader {
            return if (target and current != 0) res else throw IOException("Mismatched loader")
        }

        dependencies?.forEach { dependency ->
            when (dependency["modId"] as? String) {
                "forge" -> return checkLoaderACC(loaderACC, ACC_FORGE, ModLoader.FORGE)
                "neoforge" -> return checkLoaderACC(loaderACC, ACC_NEO_FORGED, ModLoader.NEOFORGE)
            }
        }

        return defaultLoader
    }
}
