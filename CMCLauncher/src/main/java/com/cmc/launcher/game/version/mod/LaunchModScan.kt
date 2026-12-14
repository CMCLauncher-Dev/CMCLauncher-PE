package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.download.engine.forEachFileIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

class LaunchModScan {
    internal var reusedCount = 0
        private set
    internal var precheckMs = 0L
        private set

    private data class Entry(
        val mod: LocalMod,
        val key: Any,
        val size: Long,
        val modified: FileTime
    ) {
        fun matches(file: File, attributes: BasicFileAttributes): Boolean {
            return mod.file == file && key == attributes.fileKey() &&
                size == attributes.size() && modified == attributes.lastModifiedTime()
        }
    }

    private var entries: Map<File, Entry> = emptyMap()
    private var persistentDirectory: String? = null
    private var persistentCache: ModScanCache? = null
    private var persistentEntries: Map<String, ModScanCacheEntry> = emptyMap()

    internal suspend fun precheck(directory: File): List<LocalMod> = withContext(Dispatchers.IO) {
        val normalizedDirectory = directory.absoluteFile
        val diskEntries = loadPersistent(normalizedDirectory)
        val start = System.nanoTime()
        entries = emptyMap()
        reusedCount = 0
        val files = normalizedDirectory.listFiles() ?: return@withContext emptyList()
        val reader = AllModReader(normalizedDirectory)
        val results = arrayOfNulls<LocalMod>(files.size)
        val snapshots = arrayOfNulls<Entry>(files.size)
        val cacheResults = arrayOfNulls<ModScanCacheEntry>(files.size)
        val reused = BooleanArray(files.size)
        forEachFileIndex(files.size, READER_PARALLELISM) { index ->
            val file = files[index]
            val attrs = attributes(file)
            if (attrs?.isRegularFile ?: file.isFile) {
                val diskEntry = diskEntries[file.absolutePath]
                val mod = if (diskEntry != null && attrs != null && diskEntry.matches(file, attrs)) {
                    reused[index] = true
                    diskEntry.toLocalMod(file)
                } else {
                    reader.readFile(file, includeIcons = false)
                }
                results[index] = mod
                if (attrs != null) {
                    cacheResults[index] = mod.toModScanCacheEntry(file, attrs)
                    attrs.fileKey()?.let { key ->
                        snapshots[index] = Entry(mod, key, attrs.size(), attrs.lastModifiedTime())
                    }
                }
            }
        }
        entries = snapshots.filterNotNull().associateBy { it.mod.file.absoluteFile }
        reusedCount = reused.count { it }
        persist(normalizedDirectory, cacheResults)
        precheckMs = (System.nanoTime() - start) / 1_000_000L
        results.filterNotNull()
    }

    internal suspend fun consume(directory: File): List<LocalMod> = withContext(Dispatchers.IO) {
        val normalizedDirectory = directory.absoluteFile
        val previous = entries
        val diskEntries = loadPersistent(normalizedDirectory)
        reusedCount = 0
        entries = emptyMap()
        val files = normalizedDirectory.listFiles() ?: return@withContext emptyList()
        val reader = AllModReader(normalizedDirectory)
        val results = arrayOfNulls<LocalMod>(files.size)
        val cacheResults = arrayOfNulls<ModScanCacheEntry>(files.size)
        val reused = BooleanArray(files.size)
        forEachFileIndex(files.size, READER_PARALLELISM) { index ->
            val file = files[index]
            val memoryEntry = previous[file.absoluteFile]
            val diskEntry = diskEntries[file.absolutePath]
            val attrs = attributes(file)
            if (attrs?.isRegularFile ?: file.isFile) {
                val mod = when {
                    memoryEntry != null && attrs != null && memoryEntry.matches(file, attrs) -> {
                        reused[index] = true
                        memoryEntry.mod
                    }
                    diskEntry != null && attrs != null && diskEntry.matches(file, attrs) -> {
                        reused[index] = true
                        diskEntry.toLocalMod(file)
                    }
                    else -> reader.readFile(file, includeIcons = false)
                }
                results[index] = mod
                if (attrs != null) {
                    cacheResults[index] = mod.toModScanCacheEntry(file, attrs)
                }
            }
        }
        val mods = results.filterNotNull()
        reusedCount = reused.count { it }
        persist(normalizedDirectory, cacheResults)
        mods
    }

    private fun loadPersistent(directory: File): Map<String, ModScanCacheEntry> {
        val path = directory.absolutePath
        if (persistentDirectory != path) {
            persistentDirectory = path
            persistentCache = ModScanCache(directory)
            persistentEntries = persistentCache?.load().orEmpty()
        }
        return persistentEntries
    }

    private fun persist(directory: File, values: Array<ModScanCacheEntry?>) {
        val updated = values.filterNotNull().associateBy { it.path }
        if (updated != persistentEntries) {
            persistentCache?.save(updated.values)
        }
        persistentEntries = updated
        persistentDirectory = directory.absolutePath
    }

    private fun attributes(file: File): BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }
}