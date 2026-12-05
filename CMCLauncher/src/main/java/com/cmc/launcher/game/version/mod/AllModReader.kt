package com.cmc.launcher.game.version.mod

import android.util.Log
import com.cmc.launcher.game.version.mod.reader.FabricModMetadataReader
import com.cmc.launcher.game.version.mod.reader.ForgeNewModMetadataReader
import com.cmc.launcher.game.version.mod.reader.ForgeOldModMetadataReader
import com.cmc.launcher.game.version.mod.reader.OptiFineModReader
import com.cmc.launcher.game.version.mod.reader.PackMcMetadataReader
import com.cmc.launcher.game.version.mod.reader.QuiltModMetadataReader
import com.cmc.launcher.utils.file.UnpackZipException
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "AllModReader"

val READER_PARALLELISM: Int = (Runtime.getRuntime().availableProcessors() * 2).coerceIn(8, 16)

class AllModReader(val modsDir: File) {
    val resultsMutex = Mutex()

    private fun <T> scanFiles(
        pack: (LocalMod) -> T
    ): List<ReadTask<T>> {
        val files = modsDir.listFiles()?.filter { !it.isDirectory } ?: return emptyList()
        return files.map { file ->
            ReadTask(file, pack)
        }
    }

    suspend fun readAllForRemote(): List<RemoteMod> = withContext(Dispatchers.IO) {

        val results = readAllMods { RemoteMod(localMod = it) }
        return@withContext results.sortedWith(
            compareBy(
                { mod: RemoteMod -> mod.localMod.file.name.lowercase(Locale.ROOT) },
                { mod: RemoteMod -> mod.localMod.file.name }
            )
        )
    }

    suspend fun readAllLocals(): List<LocalMod> = withContext(Dispatchers.IO) {
        readAllMods { it }
    }

    private suspend fun <T> readAllMods(
        pack: (LocalMod) -> T
    ): List<T> = withContext(Dispatchers.IO) {

        val tasks = scanFiles(pack)

        buildList {
            val taskChannel = Channel<ReadTask<T>>(Channel.UNLIMITED)
            val buckets = List(READER_PARALLELISM) { mutableListOf<T>() }

            val workers = List(READER_PARALLELISM) { index ->
                launch(Dispatchers.IO) {
                    val bucket = buckets[index]
                    for (task in taskChannel) {
                        bucket.add(task.execute())
                    }
                }
            }
            tasks.forEach { taskChannel.send(it) }
            taskChannel.close()
            workers.joinAll()
            buckets.forEach { addAll(it) }
        }
    }


    private class ReadTask<T>(
        private val file: File,
        private val pack: (LocalMod) -> T
    ) {
        suspend fun execute(): T {
            try {
                currentCoroutineContext().ensureActive()

                val extension = if (file.isDisabled()) {
                    File(file.nameWithoutExtension).extension
                } else {
                    file.extension
                }

                val readers = MOD_READERS[extension]
                    ?: throw IllegalArgumentException("No matching reader for extension: $extension")
                val candidates = if (extension == "jar" || extension == "zip") {
                    matchReaders(file, readers)
                } else {
                    readers.toList()
                }
                return candidates.firstNotNullOfOrNull { reader ->
                    runCatching {
                        pack(reader.fromLocal(file))
                    }.onFailure { e ->
                        if (e !is UnpackZipException) Log.d(TAG, "Exception encountered while parsing the mod", e)
                    }.getOrNull()
                } ?: throw IllegalArgumentException("No matching reader for extension: $extension")
            } catch (e: Exception) {
                when (e) {
                    is CancellationException -> throw e
                    else -> {
                        Logger.warning(TAG, "Failed to read mod: $file", e)
                        return pack(
                            createNotMod(file)
                        )
                    }
                }
            }
        }
    }
}

private fun matchReaders(file: File, readers: Array<ModMetadataReader>): List<ModMetadataReader> {
    val names = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            zip.entries().asSequence().map { it.name }.toHashSet()
        }
    }.getOrNull() ?: return readers.toList()
    val matched = ArrayList<ModMetadataReader>(2)
    readers.forEach { reader ->
        val hit = when (reader) {
            FabricModMetadataReader -> names.contains("fabric.mod.json")
            QuiltModMetadataReader -> names.contains("quilt.mod.json")
            ForgeNewModMetadataReader ->
                names.contains("META-INF/mods.toml") ||
                    names.contains("META-INF/neoforge.mods.toml") ||
                    names.contains("META-INF/jarjar/metadata.json")
            ForgeOldModMetadataReader -> names.contains("mcmod.info")
            PackMcMetadataReader -> names.contains("pack.mcmeta")
            OptiFineModReader -> names.any { it.startsWith("optifine/") }
            else -> true
        }
        if (hit) matched.add(reader)
    }
    return if (matched.isEmpty()) readers.toList() else matched
}
