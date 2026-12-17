package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.game.version.mod.DISABLED_MOD_SUFFIX
import com.cmc.launcher.utils.file.calculateFileSha1
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.Locale

private val modHash = Regex("[a-fA-F0-9]{40}")
private val modExtensions = setOf("jar", "zip", "litemod")

internal fun String.isModUpdateHash(): Boolean = modHash.matches(this)

internal fun String.isModUpdateFileName(): Boolean =
    !startsWith('.') &&
        none { it == '/' || it == '\\' || it == ':' || it.isISOControl() } &&
        substringAfterLast('.', "").lowercase(Locale.ROOT) in modExtensions

internal suspend fun replaceModFile(
    modsDir: File,
    installed: File,
    staged: File,
    newName: String,
    installedSha1: String,
    newSha1: String,
) = withContext(Dispatchers.IO) {
    require(newName.isModUpdateFileName())
    require(installedSha1.isModUpdateHash() && newSha1.isModUpdateHash())
    val dir = modsDir.toPath().toRealPath()
    val oldPath = installed.toPath().toAbsolutePath().normalize()
    check(oldPath.parent.toRealPath() == dir && Files.isRegularFile(oldPath, LinkOption.NOFOLLOW_LINKS)) {
        "Installed mod is no longer available: ${installed.name}"
    }
    val disabled = installed.name.endsWith(DISABLED_MOD_SUFFIX, ignoreCase = true)
    val target = dir.resolve(if (disabled) "$newName$DISABLED_MOD_SUFFIX" else newName)
    val old = dir.resolve(installed.name)
    val source = staged.toPath().toAbsolutePath().normalize()
    check(source.parent.toRealPath().parent == dir && Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
        "Downloaded mod is no longer available"
    }
    check(calculateFileSha1(staged).equals(newSha1, true)) { "Downloaded mod checksum does not match" }
    check(calculateFileSha1(installed).equals(installedSha1, true)) {
        "Installed mod changed after checking for updates: ${installed.name}"
    }
    ensureActive()
    if (target == old) {
        Files.move(source, old, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } else {
        Files.move(source, target)
        try {
            Files.delete(old)
        } catch (e: IOException) {
            try {
                Files.deleteIfExists(target)
            } catch (rollback: IOException) {
                e.addSuppressed(rollback)
            }
            throw e
        }
    }
    Unit
}
