package com.cmc.launcher.game.plugin.host

import android.content.Context
import android.view.View
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.logging.Logger
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.util.zip.ZipInputStream

private const val TAG = "PluginHost"

class InstalledPlugin(
    val manifest: PluginManifest,
    val directory: File,
    val iconPath: File?,
    val loader: ClassLoader?,
    val instance: Any?
) {

    fun createView(context: Context): View? {
        val target = instance ?: return null
        return runCatching {
            target.javaClass.getMethod("createView", Context::class.java)
                .invoke(target, context) as? View
        }.onFailure { Logger.warning(TAG, "createView failed for ${manifest.id}", it) }.getOrNull()
    }
    val iconBytes: ByteArray?
        get() = iconPath?.takeIf { it.exists() }?.let { file ->
            runCatching { file.readBytes() }.getOrNull()
        }

    val usable: Boolean
        get() = instance != null
}

object PluginHost {

    private val plugins = mutableListOf<InstalledPlugin>()
    private var loaded = false

    fun plugins(): List<InstalledPlugin> = plugins

    fun rootDir(): File = File(PathManager.DIR_FILES_EXTERNAL, "plugins").apply { mkdirs() }

    fun find(id: String): InstalledPlugin? = plugins.find { it.manifest.id == id }

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        plugins.clear()
        val dir = rootDir()
        val children = dir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        for (child in children) {
            val manifestFile = File(child, "manifest.json")
            if (!manifestFile.exists()) continue
            val manifest = readManifest(manifestFile) ?: continue
            plugins.add(buildPlugin(context, manifest, child))
        }
        plugins.sortBy { it.manifest.name.lowercase() }
        Logger.info(TAG, "Loaded ${plugins.size} plugin(s)")
    }

    fun reload(context: Context) {
        loaded = false
        load(context)
    }

    private fun readManifest(file: File): PluginManifest? = runCatching {
        val manifest = GSON.fromJson(file.readText(), PluginManifest::class.java)
        manifest?.takeIf { it.isValid() }
    }.getOrNull()

    private fun buildPlugin(
        context: Context,
        manifest: PluginManifest,
        directory: File
    ): InstalledPlugin {
        val iconFile = manifest.icon?.let { File(directory, it) }?.takeIf { it.exists() }
        val sourceDex = File(directory, "plugin.dex")
        if (!sourceDex.exists()) {
            Logger.warning(TAG, "Plugin ${manifest.id} has no plugin.dex")
            return InstalledPlugin(manifest, directory, iconFile, null, null)
        }
        val dexFile = sourceDex
        val loader = runCatching {
            val bytes = dexFile.readBytes()
            val buffer = java.nio.ByteBuffer.allocateDirect(bytes.size)
            buffer.put(bytes)
            buffer.position(0)
            InMemoryDexClassLoader(buffer, context.classLoader)
        }.onFailure { Logger.warning(TAG, "Unable to create loader for ${manifest.id}", it) }
            .getOrNull()
        val instance = loader?.let {
            runCatching {
                val clazz = it.loadClass(manifest.entryClass)
                val created = clazz.getDeclaredConstructor().newInstance()
                created.javaClass.getMethod("createView", Context::class.java)
                created
            }.onFailure { error ->
                Logger.warning(TAG, "Unable to instantiate ${manifest.entryClass}", error)
            }.getOrNull()
        }
        return InstalledPlugin(manifest, directory, iconFile, loader, instance)
    }

    fun install(context: Context, archive: File): Result<PluginManifest> {
        val tempDir = File(context.cacheDir, "plugin-import").apply {
            deleteRecursively()
            mkdirs()
        }
        val unpacked = runCatching { unpack(archive, tempDir) }
            .getOrElse { error ->
                tempDir.deleteRecursively()
                return Result.failure(error)
            }
        val manifestFile = File(unpacked, "manifest.json")
        if (!manifestFile.exists()) {
            tempDir.deleteRecursively()
            return Result.failure(IllegalArgumentException("压缩包缺少 manifest.json"))
        }
        val manifest = readManifest(manifestFile)
        if (manifest == null) {
            tempDir.deleteRecursively()
            return Result.failure(IllegalArgumentException("manifest.json 内容无效"))
        }
        val target = File(rootDir(), manifest.id)
        target.deleteRecursively()
        target.mkdirs()
        val copied = runCatching { unpacked.copyRecursively(target, overwrite = true) }
            .getOrElse { error ->
                tempDir.deleteRecursively()
                return Result.failure(error)
            }
        tempDir.deleteRecursively()
        if (!copied) {
            return Result.failure(IllegalStateException("插件文件写入失败"))
        }
        reload(context)
        return Result.success(manifest)
    }

    fun uninstall(context: Context, id: String): Boolean {
        val target = File(rootDir(), id)
        val removed = target.deleteRecursively()
        reload(context)
        return removed
    }

    private fun unpack(archive: File, target: File): File {
        val buffer = ByteArray(8192)
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("__MACOSX") || name.startsWith(".")) continue
                if (name.contains("..")) continue
                val destination = File(target, name)
                if (entry.isDirectory) {
                    destination.mkdirs()
                    continue
                }
                destination.parentFile?.mkdirs()
                destination.outputStream().buffered().use { output ->
                    while (true) {
                        val read = zip.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
        val entries = target.listFiles() ?: emptyArray()
        val single = entries.singleOrNull()
        if (entries.size == 1 && single != null && single.isDirectory &&
            File(single, "manifest.json").exists()
        ) {
            return single
        }
        return target
    }
}