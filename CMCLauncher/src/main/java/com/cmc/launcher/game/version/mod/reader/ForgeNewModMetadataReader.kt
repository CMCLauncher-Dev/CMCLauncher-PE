package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.ForgeNewModMetadata
import com.cmc.launcher.utils.GSON
import com.google.gson.JsonObject
import com.moandjiezana.toml.Toml
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.InputStream
import java.util.jar.Attributes
import java.util.jar.Manifest
import java.util.zip.ZipInputStream

private const val FORGE = "META-INF/mods.toml"
private const val NEOFORGE = "META-INF/neoforge.mods.toml"
private const val MANIFEST = "META-INF/MANIFEST.MF"
private const val JARJAR = "META-INF/jarjar/metadata.json"
private const val VERSION_TOKEN = "\${file.jarVersion}"

object ForgeNewModMetadataReader : ModMetadataReader {
    private const val ACC_FORGE = 0x01
    private const val ACC_NEO_FORGED = 0x02

    override fun read(archive: ModArchive): LocalMod? {
        readRoot(archive, FORGE)?.let { return it }
        readRoot(archive, NEOFORGE)?.let { return it }
        val index = archive.open(JARJAR)?.bufferedReader()?.use { it.readText() } ?: return null
        for (path in nestedJarPaths(index)) {
            try {
                readNested(archive, path)?.let { return it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    private fun readRoot(archive: ModArchive, path: String): LocalMod? {
        return try {
            val text = archive.open(path)?.bufferedReader()?.use { it.readText() } ?: return null
            parseToml(archive, text, path == NEOFORGE, nested = false,
                version = { archive.open(MANIFEST)?.use { versionOf(it) } },
                icon = archive::icon
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun versionOf(input: InputStream): String? = try {
        Manifest(input).mainAttributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION)
    } catch (_: IOException) {
        null
    }

    private fun readNested(archive: ModArchive, path: String): LocalMod? {
        var forge: String? = null
        var neo: String? = null
        var version: String? = null
        val input = archive.open(path) ?: return null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when (entry.name) {
                    FORGE -> forge = zip.readBytes().toString(Charsets.UTF_8)
                    NEOFORGE -> neo = zip.readBytes().toString(Charsets.UTF_8)
                    MANIFEST -> version = versionOf(zip)
                }
            }
        }
        val text = neo ?: forge ?: return null
        return parseToml(archive, text, neo != null, nested = true,
            version = { version },
            icon = { name -> readNestedIcon(archive, path, name) }
        )
    }

    private fun readNestedIcon(archive: ModArchive, path: String, name: String?): ByteArray? {
        if (!archive.includeIcons || name.isNullOrBlank()) return null
        val input = archive.open(path) ?: return null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == name) return zip.readBytes()
            }
        }
        return null
    }

    private fun parseToml(
        archive: ModArchive,
        text: String,
        neo: Boolean,
        nested: Boolean,
        version: () -> String?,
        icon: (String?) -> ByteArray?
    ): LocalMod? {
        val toml = Toml().read(text)
        val values = toml.toMap() as MutableMap<String, Any?>
        fixAuthorsField(values)
        val metadata = GSON.fromJson(GSON.toJsonTree(values), ForgeNewModMetadata::class.java)
        val mod = metadata.mods.firstOrNull() ?: return null
        val defaultLoader = if (neo) ModLoader.NEOFORGE else ModLoader.FORGE
        val accepted = if (neo) ACC_NEO_FORGED else ACC_FORGE or ACC_NEO_FORGED
        val loader = try {
            analyzeLoader(toml, mod.modId, accepted, defaultLoader)
        } catch (e: Exception) {
            if (!nested || e is CancellationException) throw e
            defaultLoader
        }
        val resolved = if (VERSION_TOKEN in mod.version) {
            mod.version.replace(VERSION_TOKEN, version().orEmpty())
        } else mod.version
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = mod.modId,
            loader = loader,
            name = mod.displayName,
            description = mod.description,
            version = resolved,
            authors = mod.authors.orEmpty(),
            icon = icon(mod.logoFile ?: metadata.logoFile),
            dependencies = parseDependencies(text)
        )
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

    private val dependencyBlock = Regex("""\[\[dependencies\.[^\]]+]]\s*([\s\S]*?)(?=\[\[|\z)""")
    private val dependencyId = Regex("""modId\s*=\s*"([^"]+)"""")
    private val mandatoryFlag = Regex("""mandatory\s*=\s*(true|false)""")
    private val dependencyType = Regex("""type\s*=\s*"([^"]+)"""")
    private val dependencySide = Regex("""side\s*=\s*"([^"]+)"""")
    private val versionRange = Regex("""versionRange\s*=\s*"([^"]*)"""")

    private fun parseDependencies(tomlText: String): Map<String, String> {
        val blocks = dependencyBlock.findAll(tomlText)
        val result = linkedMapOf<String, String>()
        blocks.forEach { match ->
            val body = match.groupValues[1]
            val id = dependencyId.find(body)?.groupValues?.get(1) ?: return@forEach
            val mandatory = mandatoryFlag.find(body)?.groupValues?.get(1) != "false"
            if (!mandatory) return@forEach
            val type = dependencyType.find(body)?.groupValues?.get(1)
            if (type != null && !type.equals("required", ignoreCase = true)) return@forEach
            val side = dependencySide.find(body)?.groupValues?.get(1)
            if (side.equals("SERVER", ignoreCase = true)) return@forEach
            val version = versionRange.find(body)?.groupValues?.get(1).orEmpty()
            result[id] = version
        }
        return result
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
