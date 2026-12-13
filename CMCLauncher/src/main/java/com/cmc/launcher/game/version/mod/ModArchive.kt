package com.cmc.launcher.game.version.mod

import kotlinx.coroutines.CancellationException
import org.apache.commons.compress.archivers.zip.ZipFile as ApacheZip
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

class ModArchive private constructor(
    val file: File,
    val includeIcons: Boolean,
    private val archive: Closeable,
    private val lookup: (String) -> InputStream?,
    private val containsEntry: (String) -> Boolean
) : Closeable {
    fun contains(name: String): Boolean = containsEntry(name)

    fun open(name: String): InputStream? = lookup(name)

    fun icon(path: String?): ByteArray? {
        if (!includeIcons || path.isNullOrBlank()) return null
        return try {
            open(path)?.use { it.readBytes() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override fun close() = archive.close()

    companion object {
        fun open(file: File, includeIcons: Boolean): ModArchive {
            val zip = try {
                ZipFile(file)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return openApache(file, includeIcons)
            }
            return ModArchive(
                file, includeIcons, zip,
                lookup = { name -> zip.getEntry(name)?.let { zip.getInputStream(it) } },
                containsEntry = { name -> zip.getEntry(name) != null }
            )
        }

        internal fun openApache(file: File, includeIcons: Boolean): ModArchive {
            val zip = ApacheZip.builder().setFile(file).get()
            return ModArchive(
                file, includeIcons, zip,
                lookup = { name -> zip.getEntry(name)?.let { zip.getInputStream(it) } },
                containsEntry = { name -> zip.getEntry(name) != null }
            )
        }
    }
}
