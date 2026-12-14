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

    internal suspend fun precheck(directory: File): List<LocalMod> = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        entries = emptyMap()
        val files = directory.listFiles() ?: return@withContext emptyList()
        val reader = AllModReader(directory)
        val results = arrayOfNulls<LocalMod>(files.size)
        val snapshots = arrayOfNulls<Entry>(files.size)
        forEachFileIndex(files.size, READER_PARALLELISM) { index ->
            val file = files[index]
            val attrs = attributes(file)
            if (attrs?.isRegularFile ?: file.isFile) {
                val mod = reader.readFile(file, includeIcons = false)
                results[index] = mod
                if (!mod.notMod && attrs != null && mod.fileSize == attrs.size()) {
                    val key = attrs.fileKey() ?: return@forEachFileIndex
                    snapshots[index] = Entry(mod, key, attrs.size(), attrs.lastModifiedTime())
                }
            }
        }
        entries = snapshots.filterNotNull().associateBy { it.mod.file }
        precheckMs = (System.nanoTime() - start) / 1_000_000L
        results.filterNotNull()
    }

    internal suspend fun consume(directory: File): List<LocalMod> = withContext(Dispatchers.IO) {
        val previous = entries
        reusedCount = 0
        entries = emptyMap()
        val reader = AllModReader(directory)
        if (previous.isEmpty()) return@withContext reader.readAllLocals(includeIcons = false)
        val files = directory.listFiles() ?: return@withContext emptyList()
        val results = arrayOfNulls<LocalMod>(files.size)
        forEachFileIndex(files.size, READER_PARALLELISM) { index ->
            val file = files[index]
            val cached = previous[file]
            val attrs = if (cached != null) attributes(file) else null
            if (attrs?.isRegularFile ?: file.isFile) {
                results[index] = if (cached != null && attrs != null && cached.matches(file, attrs)) {
                    cached.mod
                } else {
                    reader.readFile(file, includeIcons = false)
                }
            }
        }
        val mods = results.filterNotNull()
        reusedCount = mods.count { previous[it.file]?.mod === it }
        mods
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