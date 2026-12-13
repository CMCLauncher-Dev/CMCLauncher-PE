package com.cmc.launcher.game.multirt

import android.system.Os
import com.cmc.launcher.R
import com.cmc.launcher.components.jre.Jre
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.file.child
import com.cmc.launcher.utils.file.ensureDirectory
import com.cmc.launcher.utils.file.ensureParentDirectory
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.math.findNearestPositive
import com.cmc.launcher.utils.string.compareVersion
import com.cmc.launcher.utils.string.extractUntilCharacter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.io.FileUtils
import org.apache.commons.io.IOUtils
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "RuntimesManager"

object RuntimesManager {
    private val cache = ConcurrentHashMap<String, Runtime>()

    private val RUNTIME_FOLDER = PathManager.DIR_MULTIRT
    private const val JAVA_VERSION_STR: String = "JAVA_VERSION=\""
    private const val OS_ARCH_STR: String = "OS_ARCH=\""

    fun getRuntimes(forceLoad: Boolean = false): List<Runtime> {
        if (!RUNTIME_FOLDER.exists()) {
            Logger.warning(TAG, "Runtime directory not found: ${RUNTIME_FOLDER.absolutePath}")
            return emptyList()
        }

        File(RUNTIME_FOLDER, RuntimeInstall.WORK).listFiles()?.forEach {
            RuntimeInstall.recover(File(RUNTIME_FOLDER, it.name))
        }
        return RUNTIME_FOLDER.listFiles()
            ?.filter { it.isDirectory && it.name != RuntimeInstall.WORK }
            ?.mapNotNull { loadRuntime(it.name, forceLoad = forceLoad) }
            ?.sortedWith { o1, o2 ->
                val thisVer = o1.versionString ?: o1.name
                -thisVer.compareVersion(o2.versionString ?: o2.name)
            }
            ?: throw IllegalStateException("Failed to access runtime directory")
    }

    fun getExactJreName(majorVersion: Int): String? {
        return getRuntimes().firstOrNull { it.javaVersion == majorVersion }?.name
    }

    fun getNearestJreName(majorVersion: Int): String? {
        return findNearestPositive(majorVersion, getRuntimes()) { it.javaVersion }?.value?.name
    }

    fun forceReload(name: String): Runtime {
        cache.remove(name)
        return loadRuntime(name)
    }

    fun loadRuntime(name: String, forceLoad: Boolean = false): Runtime {
        return cache[name]?.takeIf { !forceLoad } ?: run {
            val runtimeDir = File(RUNTIME_FOLDER, name)
            val releaseFile = File(runtimeDir, "release")

            if (!releaseFile.exists()) return Runtime(name).also { cache[name] = it }

            runCatching {
                val content = releaseFile.readText()
                val javaVersion = content.extractUntilCharacter(JAVA_VERSION_STR, '"')
                val osArch = content.extractUntilCharacter(OS_ARCH_STR, '"')

                if (javaVersion != null && osArch != null) {
                    val versionParts = javaVersion.split('.')
                    val majorVersion = if (versionParts.first() == "1") {
                        versionParts.getOrNull(1)?.toIntOrNull() ?: 0
                    } else {
                        versionParts.first().toIntOrNull() ?: 0
                    }

                    Runtime(
                        name = name,
                        versionString = javaVersion,
                        arch = osArch,
                        javaVersion = majorVersion,
                        isProvidedByLauncher = Jre.entries.any { it.jreName == name },
                        isJDK8 = isJDK8(runtimeDir.absolutePath)
                    )
                } else {
                    Runtime(name)
                }
            }.onFailure { e ->
                Logger.error(TAG, "Failed to load runtime $name", e)
            }.getOrElse {
                Runtime(name)
            }.also { cache[name] = it }
        }
    }

    @Throws(IOException::class)
    suspend fun installRuntime(
        nativeLibDir: String,
        inputStream: InputStream,
        name: String,
        updateProgress: (Int, Array<Any>) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val dest = RUNTIME_FOLDER.child(name)
        RuntimeInstall.replace(dest) { staging ->
            uncompressTarXZ(inputStream, staging, updateProgress)
            unpack200(nativeLibDir, staging.absolutePath)
            prepareStaged(staging)
        }
        forceReload(name)
    }

    private fun prepareStaged(staging: File) {
        val release = File(staging, "release").readText()
        val arch = requireNotNull(release.extractUntilCharacter(OS_ARCH_STR, '"'))
        require(!release.extractUntilCharacter(JAVA_VERSION_STR, '"').isNullOrBlank())
        prepareLibraries(staging, arch)
    }

    @Throws(IOException::class)
    suspend fun postPrepare(name: String) = withContext(Dispatchers.IO) {
        val dest = RUNTIME_FOLDER.child(name)
        if (!dest.exists()) return@withContext
        val runtime = loadRuntime(name)
        postPrepare(runtime)
    }

    @Throws(IOException::class)
    suspend fun postPrepare(runtime: Runtime) = withContext(Dispatchers.IO) {
        val dest = RUNTIME_FOLDER.child(runtime.name)
        if (!dest.exists()) return@withContext
        prepareLibraries(dest, runtime.arch)
    }

    private fun prepareLibraries(dest: File, arch: String?) {
        var libFolder = if (isJDK8(dest.absolutePath)) "jre/lib" else "lib"
        if (arch != null && dest.child(libFolder, arch).isDirectory) {
            libFolder += "/$arch"
        }

        val ftIn = dest.child(libFolder, "libfreetype.so.6")
        val ftOut = dest.child(libFolder, "libfreetype.so")
        if (ftIn.exists() && (!ftOut.exists() || ftIn.length() != ftOut.length())) {
            if (!ftIn.renameTo(ftOut)) throw IOException("Failed to rename freetype")
        }

        val localXawtLib = File(PathManager.DIR_NATIVE_LIB, "libawt_xawt.so")
        val targetXawtLib = dest.child(libFolder, "libawt_xawt.so")
        if (targetXawtLib.exists()) targetXawtLib.delete()
        FileUtils.copyFile(localXawtLib, targetXawtLib)

        val localJsoundLib = File(PathManager.DIR_NATIVE_LIB, "libjsound.so")
        if (localJsoundLib.exists()) {
            val targetJsoundLib = dest.child(libFolder, "libjsound.so")
            if (targetJsoundLib.exists()) targetJsoundLib.delete()
            FileUtils.copyFile(localJsoundLib, targetJsoundLib)
        }
    }

    @Throws(IOException::class)
    suspend fun installRuntimeBinPack(
        universalFileInputStream: InputStream,
        platformBinsInputStream: InputStream,
        name: String,
        binPackVersion: String,
        updateProgress: (Int, Array<Any>) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val dest = RUNTIME_FOLDER.child(name)
        universalFileInputStream.use { universal ->
            platformBinsInputStream.use { binaries ->
                RuntimeInstall.replace(dest) { staging ->
                    uncompressTarXZ(universal, staging, updateProgress)
                    uncompressTarXZ(binaries, staging, updateProgress)
                    unpack200(PathManager.DIR_NATIVE_LIB, staging.absolutePath)
                    prepareStaged(staging)
                    // 后处理成功后才写入版本标记，随后一起提交。
                    // Commit the version marker only with fully prepared libraries.
                    File(staging, "version").writeText(binPackVersion)
                }
            }
        }
        forceReload(name)
        binPackVersion
    }

    fun loadInternalRuntimeVersion(name: String): String? {
        RuntimeInstall.recover(RUNTIME_FOLDER.child(name))
        val versionFile = RUNTIME_FOLDER.child(name, "version")
        try {
            return if (versionFile.exists()) {
                versionFile.readText()
            } else {
                null
            }
        } catch (_: IOException) {
            return null
        }
    }

    @Throws(IOException::class)
    fun removeRuntime(name: String) {
        val dest: File = RUNTIME_FOLDER.child(name).takeIf { it.exists() } ?: return
        FileUtils.deleteDirectory(dest)
        cache.remove(name)
    }

    fun getRuntimeHome(name: String): File {
        val dest = RUNTIME_FOLDER.child(name)
        if (!dest.exists() || forceReload(name).versionString == null) {
            throw RuntimeException("Selected runtime is broken!")
        }

        return dest
    }

    private suspend fun unpack200(
        nativeLibraryDir: String,
        runtimePath: String
    ) = withContext(Dispatchers.Default) {
        val basePath = File(runtimePath)
        val files: Collection<File> = FileUtils.listFiles(basePath, arrayOf("pack"), true)

        val workDir = File(nativeLibraryDir)
        val processBuilder = ProcessBuilder().directory(workDir)

        files.forEach { jarFile ->
            ensureActive()
            val destPath = jarFile.absolutePath.removeSuffix(".pack")
            val process = processBuilder.command(
                "./libunpack200.so", "-r", jarFile.absolutePath, destPath
            ).start()
            if (process.waitFor() != 0) throw IOException("Failed to unpack $jarFile")
        }
    }

    @Throws(IOException::class)
    private suspend fun uncompressTarXZ(
        inputStream: InputStream,
        dest: File,
        updateProgress: (Int, Array<Any>) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        dest.ensureDirectory()
        val buffer = ByteArray(8192)

        TarArchiveInputStream(XZCompressorInputStream(inputStream)).use { tarIn ->
            generateSequence { tarIn.nextEntry }.forEach { tarEntry ->
                ensureActive()
                val tarEntryName = tarEntry.name
                updateProgress(R.string.generic_unpacking, arrayOf(tarEntryName))

                val destPath = File(dest, tarEntryName).ensureParentDirectory()

                when {
                    tarEntry.isSymbolicLink -> try {
                        if (destPath.exists()) destPath.delete()
                        Os.symlink(tarEntry.linkName, destPath.absolutePath)
                    } catch (e: Throwable) {
                        Logger.warning(TAG, "Failed to create symbolic link: ${destPath.absolutePath} -> ${tarEntry.linkName} (${e.message})")
                    }

                    tarEntry.isDirectory -> destPath.ensureDirectory()
                    !destPath.exists() || destPath.length() != tarEntry.size ->
                        FileOutputStream(destPath).use { os ->
                            IOUtils.copyLarge(tarIn, os, buffer)
                        }
                }
            }
        }
    }

    fun isJDK8(runtimeDir: String): Boolean {
        return File(runtimeDir, "jre").exists() && File(runtimeDir, "bin/javac").exists()
    }
}
