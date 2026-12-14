package com.cmc.launcher.game.version.mod

import androidx.annotation.Keep
import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

private const val TAG = "ModScanCache"
private const val CACHE_VERSION = 1
private const val PARSER_VERSION = 1
internal const val MOD_SCAN_CACHE_DIRECTORY_PREFIX = ".cmc-mod-scan-"
private const val MOD_SCAN_CACHE_FILE_NAME = "metadata.json"
private const val MOD_SCAN_CACHE_MARKER = "metadata.cache"
private const val MOD_SCAN_CACHE_FORMAT = "$CACHE_VERSION:$PARSER_VERSION"

@Keep
private data class CacheDocument(
    val cacheVersion: Int? = null,
    val parserVersion: Int? = null,
    val entries: List<CacheEntry>? = null
)

@Keep
private data class CacheEntry(
    val path: String? = null,
    val size: Long? = null,
    val modified: Long? = null,
    val created: Long? = null,
    val fileKey: String? = null,
    val id: String? = null,
    val loader: ModLoader? = null,
    val name: String? = null,
    val description: String? = null,
    val version: String? = null,
    val authors: List<String>? = null,
    val notMod: Boolean? = null,
    val checkRemote: Boolean? = null,
    val dependencies: Map<String, String>? = null,
    val unlessDependencies: Map<String, String>? = null
) {
    fun materialize(): ModScanCacheEntry? {
        val path = path ?: return null
        val size = size ?: return null
        val modified = modified ?: return null
        val created = created ?: return null
        val id = id ?: return null
        val loader = loader ?: return null
        val name = name ?: return null
        val notMod = notMod ?: return null
        val checkRemote = checkRemote ?: return null
        return ModScanCacheEntry(
            path = path,
            size = size,
            modified = modified,
            created = created,
            fileKey = fileKey,
            id = id,
            loader = loader,
            name = name,
            description = description,
            version = version,
            authors = authors.orEmpty(),
            notMod = notMod,
            checkRemote = checkRemote,
            dependencies = dependencies.orEmpty(),
            unlessDependencies = unlessDependencies.orEmpty()
        )
    }
}

internal data class ModScanCacheEntry(
    val path: String,
    val size: Long,
    val modified: Long,
    val created: Long,
    val fileKey: String?,
    val id: String,
    val loader: ModLoader,
    val name: String,
    val description: String?,
    val version: String?,
    val authors: List<String>,
    val notMod: Boolean,
    val checkRemote: Boolean,
    val dependencies: Map<String, String>,
    val unlessDependencies: Map<String, String>
) {
    fun matches(file: File, attributes: BasicFileAttributes): Boolean {
        if (path != file.absolutePath || size != attributes.size() ||
            modified != attributes.lastModifiedTime().toMillis() ||
            created != attributes.creationTime().toMillis()
        ) return false
        val cachedKey = fileKey ?: return false
        val currentKey = attributes.fileKey() ?: return false
        return cachedKey == currentKey.toString()
    }

    fun toLocalMod(file: File): LocalMod = LocalMod(
        modFile = file,
        fileSize = size,
        id = id,
        loader = loader,
        name = name,
        description = description,
        version = version,
        authors = authors,
        icon = null,
        notMod = notMod,
        checkRemote = checkRemote,
        dependencies = dependencies,
        unlessDependencies = unlessDependencies
    )
}
private fun directoryToken(directory: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(directory.absoluteFile.path.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }.take(24)
}

private fun ModScanCacheEntry.toCacheEntry(): CacheEntry = CacheEntry(
    path = path,
    size = size,
    modified = modified,
    created = created,
    fileKey = fileKey,
    id = id,
    loader = loader,
    name = name,
    description = description,
    version = version,
    authors = authors,
    notMod = notMod,
    checkRemote = checkRemote,
    dependencies = dependencies,
    unlessDependencies = unlessDependencies
)

internal fun LocalMod.toModScanCacheEntry(
    file: File,
    attributes: BasicFileAttributes
): ModScanCacheEntry = ModScanCacheEntry(
    path = file.absolutePath,
    size = attributes.size(),
    modified = attributes.lastModifiedTime().toMillis(),
    created = attributes.creationTime().toMillis(),
    fileKey = attributes.fileKey()?.toString(),
    id = id,
    loader = loader,
    name = name,
    description = description,
    version = version,
    authors = authors,
    notMod = notMod,
    checkRemote = checkRemote,
    dependencies = dependencies,
    unlessDependencies = unlessDependencies
)

internal class ModScanCache(private val modsDir: File) {
    private val cacheRoot = modsDir.absoluteFile.parentFile ?: modsDir
    private val cacheDirectory: File = File(
        cacheRoot,
        MOD_SCAN_CACHE_DIRECTORY_PREFIX + directoryToken(modsDir)
    )
    private val cacheFile: File = File(cacheDirectory, MOD_SCAN_CACHE_FILE_NAME)
    private val cacheMarker: File = File(cacheDirectory, MOD_SCAN_CACHE_MARKER)

    fun load(): Map<String, ModScanCacheEntry> {
        val file = cacheFile
        if (!file.isFile) return emptyMap()
        return try {
            if (!cacheMarker.isFile || cacheMarker.readText() != MOD_SCAN_CACHE_FORMAT) {
                emptyMap()
            } else {
                val document = file.inputStream().bufferedReader().use {
                    GSON.fromJson(it, CacheDocument::class.java)
                }
                if (document == null || document.cacheVersion != CACHE_VERSION || document.parserVersion != PARSER_VERSION) {
                    emptyMap()
                } else {
                    document.entries.orEmpty().mapNotNull { it.materialize() }.associateBy { it.path }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to load mod scan cache: ${file.absolutePath}", e)
            emptyMap()
        }
    }

    fun save(entries: Collection<ModScanCacheEntry>) {
        val target = cacheFile
        val parent = target.parentFile ?: return
        try {
            if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) return
            val temporary = File.createTempFile(".cmc-mod-scan-", ".tmp", parent)
            try {
                temporary.writeText(
                    GSON.toJson(
                        CacheDocument(
                            cacheVersion = CACHE_VERSION,
                            parserVersion = PARSER_VERSION,
                            entries = entries.map { it.toCacheEntry() }
                        )
                    )
                )
                try {
                    Files.move(
                        temporary.toPath(),
                        target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: Exception) {
                    Files.move(
                        temporary.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
                cacheMarker.writeText(MOD_SCAN_CACHE_FORMAT)
            } finally {
                if (temporary.exists()) temporary.delete()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to save mod scan cache: ${target.absolutePath}", e)
        }
    }
}
