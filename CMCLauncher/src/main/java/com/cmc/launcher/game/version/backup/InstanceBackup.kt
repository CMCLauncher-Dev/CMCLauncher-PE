package com.cmc.launcher.game.version.backup

import android.content.Context
import android.net.Uri
import androidx.annotation.Keep
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.game.path.getVersionsHome
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionFolders
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TAG = "InstanceBackup"
private const val MANIFEST_NAME = "cmc-backup.json"

private val includeFolders = listOf(
    VersionFolders.MOD.folderName,
    VersionFolders.SAVES.folderName,
    VersionFolders.RESOURCE_PACK.folderName,
    VersionFolders.SHADERS.folderName,
    "config",
    "defaultconfigs",
    "scripts",
    "datapacks",
    "kubejs",
    "journeymap",
    "XaeroWaypoints",
    "XaeroWorldMap",
    "screenshots"
)

private val includeFiles = listOf(
    "options.txt",
    "optionsof.txt",
    "optionsshaders.txt",
    "servers.dat",
    "servers.dat_old",
    "realms_persistence.json"
)

@Keep
data class BackupManifest(
    val versionName: String = "",
    val minecraftVersion: String = "",
    val loader: String = "",
    val createdAt: Long = 0L,
    val appVersion: String = "",
    val hasClientJar: Boolean = false
)

@Keep
data class BackupProgress(
    val files: Int = 0,
    val bytes: Long = 0L
)

data class RestoreResult(
    val success: Boolean,
    val missingClientJar: Boolean = false
)
object InstanceBackup {

    suspend fun export(
        context: Context,
        version: Version,
        target: Uri,
        onProgress: (BackupProgress) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(target)
                ?: error("Unable to open the target file for writing.")
            stream.use { writeArchive(version, it, onProgress) }
            true
        }.onFailure {
            Logger.error(TAG, "Failed to export instance ${version.getVersionName()}", it)
        }.getOrDefault(false)
    }

    private suspend fun writeArchive(
        version: Version,
        output: OutputStream,
        onProgress: (BackupProgress) -> Unit
    ) {
        val versionDir = version.getVersionPath()
        val gameDir = version.getGameDir()
        var files = 0
        var bytes = 0L
        ZipOutputStream(output.buffered()).use { zip ->
            val manifest = BackupManifest(
                versionName = version.getVersionName(),
                minecraftVersion = version.getVersionInfo()?.minecraftVersion.orEmpty(),
                loader = version.versionType.name,
                createdAt = System.currentTimeMillis(),
                appVersion = BuildConfig.VERSION_NAME,
                hasClientJar = File(versionDir, "${version.getVersionName()}.jar").isFile
            )
            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(GSON.toJson(manifest).toByteArray())
            zip.closeEntry()

            fun add(file: File, entryName: String) {
                if (!file.isFile || file.length() <= 0L) return
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
                files++
                bytes += file.length()
                onProgress(BackupProgress(files, bytes))
            }

            currentCoroutineContext().ensureActive()
            File(versionDir, BuildKeys.LAUNCHER_IDENTIFIER).takeIf { it.isDirectory }?.let { dir ->
                dir.walkTopDown().filter { it.isFile }.forEach { file ->
                    add(file, "version/" + file.relativeTo(versionDir).path.replace('\\', '/'))
                }
            }
            File(versionDir, "${version.getVersionName()}.json").let { file ->
                add(file, "version/${file.name}")
            }

            if (gameDir.absolutePath != versionDir.absolutePath) {
                includeFolders.forEach { name ->
                    currentCoroutineContext().ensureActive()
                    val dir = File(gameDir, name)
                    if (!dir.isDirectory) return@forEach
                    dir.walkTopDown().filter { it.isFile }.forEach { file ->
                        add(file, "game/" + file.relativeTo(gameDir).path.replace('\\', '/'))
                    }
                }
                includeFiles.forEach { name ->
                    val file = File(gameDir, name)
                    if (file.isFile) add(file, "game/$name")
                }
            }
        }
    }

    suspend fun inspect(context: Context, source: Uri): BackupManifest? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(source)?.use { readManifest(it) }
        }.onFailure {
            Logger.error(TAG, "Failed to read the backup manifest", it)
        }.getOrNull()
    }

    private fun readManifest(stream: InputStream): BackupManifest? {
        ZipInputStream(stream.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == MANIFEST_NAME) {
                    val text = zip.readBytes().toString(Charsets.UTF_8)
                    return GSON.fromJson(text, BackupManifest::class.java)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return null
    }

    suspend fun restore(
        context: Context,
        source: Uri,
        targetName: String,
        onProgress: (BackupProgress) -> Unit = {}
    ): RestoreResult = withContext(Dispatchers.IO) {
        runCatching {
            val versionsHome = File(getVersionsHome())
            val targetDir = File(versionsHome, targetName)
            if (targetDir.exists()) error("The target instance already exists.")
            targetDir.mkdirs()
            var files = 0
            var bytes = 0L
            var originalName = ""
            var hasClientJar = true
            val stream = context.contentResolver.openInputStream(source)
                ?: error("Unable to open the backup file.")
            stream.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        if (!entry.isDirectory) {
                            val name = entry.name
                            if (name == MANIFEST_NAME) {
                                val parsed = runCatching {
                                    GSON.fromJson(
                                        zip.readBytes().toString(Charsets.UTF_8),
                                        BackupManifest::class.java
                                    )
                                }.getOrNull()
                                originalName = parsed?.versionName.orEmpty()
                                hasClientJar = parsed?.hasClientJar == true
                            } else {
                                val relative = when {
                                    name.startsWith("version/") -> name.removePrefix("version/")
                                    name.startsWith("game/") -> name.removePrefix("game/")
                                    else -> name
                                }.replace('/', File.separatorChar)
                                if (relative.isNotEmpty() && !relative.contains("..")) {
                                    val file = File(targetDir, relative)
                                    file.parentFile?.mkdirs()
                                    file.outputStream().buffered().use { zip.copyTo(it) }
                                    files++
                                    bytes += entry.size.coerceAtLeast(0)
                                    onProgress(BackupProgress(files, bytes))
                                }
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            if (originalName.isNotEmpty() && originalName != targetName) {
                File(targetDir, "$originalName.json").takeIf { it.isFile }?.let { file ->
                    file.renameTo(File(targetDir, "$targetName.json"))
                }
                File(targetDir, "$originalName.jar").takeIf { it.isFile }?.let { file ->
                    file.renameTo(File(targetDir, "$targetName.jar"))
                }
            }
            RestoreResult(success = true, missingClientJar = !hasClientJar)
        }.onFailure {
            Logger.error(TAG, "Failed to restore instance to $targetName", it)
        }.getOrDefault(RestoreResult(success = false))
    }
}
