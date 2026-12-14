package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.download.engine.forEachFileIndex
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "AllModReader"

val READER_PARALLELISM: Int = (Runtime.getRuntime().availableProcessors() * 2).coerceIn(8, 16)

class AllModReader(val modsDir: File) {
    suspend fun readAllForRemote(): List<RemoteMod> = withContext(Dispatchers.IO) {
        readAllLocals().map { RemoteMod(localMod = it) }.sortedWith(
            compareBy(
                { mod: RemoteMod -> mod.localMod.file.name.lowercase(Locale.ROOT) },
                { mod: RemoteMod -> mod.localMod.file.name }
            )
        )
    }

    suspend fun readAllLocals(includeIcons: Boolean = true): List<LocalMod> = withContext(Dispatchers.IO) {
        val files = modsDir.listFiles() ?: return@withContext emptyList()
        val results = arrayOfNulls<LocalMod>(files.size)
        forEachFileIndex(files.size, READER_PARALLELISM) { index ->
            val file = files[index]
            if (file.isFile) results[index] = readFile(file, includeIcons)
        }
        results.filterNotNull()
    }

    internal fun readFile(file: File, includeIcons: Boolean): LocalMod {
        val extension = enabledMod(file).extension.lowercase(Locale.ROOT)
        val readers = MOD_READERS[extension] ?: return createNotMod(file)
        try {
            ModArchive.open(file, includeIcons).use { archive ->
                for (reader in readers) {
                    try {
                        reader.read(archive)?.let { return it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.warning(TAG, "Failed to parse ${file.name} with ${reader.javaClass.simpleName}", e)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to open mod: $file", e)
        }
        return createNotMod(file)
    }
}
