package com.cmc.launcher.game.version.installed

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal object VersionDirectoryOperations {
    private val payloadExtensions = listOf("json", "jar")

    fun destination(source: File, name: String): File {
        require(name.isNotBlank() && name != "." && name != ".." &&
            '/' !in name && '\\' !in name && '\u0000' !in name) {
            "Invalid version name: $name"
        }
        return File(checkNotNull(source.parentFile), name)
    }

    fun rename(source: File, name: String) {
        val target = destination(source, name)
        if (source == target) return

        val sourcePath = source.toPath()
        val targetPath = target.toPath()
        require(Files.isDirectory(sourcePath, NOFOLLOW_LINKS)) {
            "Version folder does not exist or is not a directory: $source"
        }
        val files = payloadToRename(sourcePath, source.name, name)
        Files.move(sourcePath, targetPath)
        try {
            movePayload(targetPath, files)
        } catch (error: Exception) {
            runCatching { Files.move(targetPath, sourcePath) }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    fun renamePayload(folder: File, originalName: String, name: String) {
        if (originalName == name) return
        val path = folder.toPath()
        movePayload(path, payloadToRename(path, originalName, name))
    }

    fun isOccupied(folder: File): Boolean = Files.exists(folder.toPath(), NOFOLLOW_LINKS)

    private fun payloadToRename(folder: Path, originalName: String, name: String): List<Pair<String, String>> =
        payloadExtensions.mapNotNull { extension ->
            val original = "$originalName.$extension"
            if (!Files.exists(folder.resolve(original), NOFOLLOW_LINKS)) return@mapNotNull null
            check(Files.isRegularFile(folder.resolve(original), NOFOLLOW_LINKS)) {
                "Version payload is not a regular file: $original"
            }
            val replacement = "$name.$extension"
            check(!Files.exists(folder.resolve(replacement), NOFOLLOW_LINKS)) {
                "A version file with the destination name already exists: $replacement"
            }
            original to replacement
        }

    private fun movePayload(folder: Path, files: List<Pair<String, String>>) {
        val moved = mutableListOf<Pair<String, String>>()
        try {
            for ((original, replacement) in files) {
                Files.move(folder.resolve(original), folder.resolve(replacement))
                moved.add(original to replacement)
            }
        } catch (error: Exception) {
            for ((original, replacement) in moved.asReversed()) {
                runCatching {
                    Files.move(folder.resolve(replacement), folder.resolve(original))
                }.exceptionOrNull()?.let(error::addSuppressed)
            }
            throw error
        }
    }
}
