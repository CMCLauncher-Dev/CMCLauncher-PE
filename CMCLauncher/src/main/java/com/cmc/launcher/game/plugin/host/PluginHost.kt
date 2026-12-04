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

/**
 * A plugin that has been installed on disk and (optionally) loaded into memory.
 *
 * 已安装到磁盘并（可选地）加载到内存中的插件。
 */
class InstalledPlugin(
    /** Plugin manifest. 插件清单。 */
    val manifest: PluginManifest,
    /** Installation directory. 安装目录。 */
    val directory: File,
    /** Icon file, if present. 图标文件（若存在）。 */
    val iconPath: File?,
    /** Class loader for the plugin dex, if created. 插件 dex 的类加载器（若已创建）。 */
    val loader: ClassLoader?,
    /** Instantiated entry object, if loading succeeded. 入口对象实例（若加载成功）。 */
    val instance: Any?
) {

    /**
     * Invokes the plugin's `createView` via reflection.
     *
     * 通过反射调用插件的 `createView`。
     */
    fun createView(context: Context): View? {
        val target = instance ?: return null
        return runCatching {
            target.javaClass.getMethod("createView", Context::class.java)
                .invoke(target, context) as? View
        }.onFailure { Logger.warning(TAG, "createView failed for ${manifest.id}", it) }.getOrNull()
    }

    /** Raw icon bytes, or null if the icon is missing/unreadable. 图标原始字节；图标缺失或不可读时为 null。 */
    val iconBytes: ByteArray?
        get() = iconPath?.takeIf { it.exists() }?.let { file ->
            runCatching { file.readBytes() }.getOrNull()
        }

    /** Whether the plugin entry was instantiated successfully. 插件入口是否成功实例化。 */
    val usable: Boolean
        get() = instance != null
}

/**
 * Host that discovers, loads, installs and unloads plugins.
 *
 * 负责发现、加载、安装与卸载插件的宿主。
 */
object PluginHost {

    private val plugins = mutableListOf<InstalledPlugin>()
    private var loaded = false

    /** Currently loaded plugins. 当前已加载的插件列表。 */
    fun plugins(): List<InstalledPlugin> = plugins

    /** Root directory where plugins are installed. 插件安装根目录。 */
    fun rootDir(): File = File(PathManager.DIR_FILES_EXTERNAL, "plugins").apply { mkdirs() }

    /** Finds a loaded plugin by id. 按 id 查找已加载的插件。 */
    fun find(id: String): InstalledPlugin? = plugins.find { it.manifest.id == id }

    /**
     * Scans the plugin directory and loads every valid plugin (once).
     *
     * 扫描插件目录并加载所有有效插件（仅执行一次）。
     */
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

    /** Forces a re-scan and reload of all plugins. 强制重新扫描并加载所有插件。 */
    fun reload(context: Context) {
        loaded = false
        load(context)
    }

    /** Reads and validates a manifest file. 读取并校验清单文件。 */
    private fun readManifest(file: File): PluginManifest? = runCatching {
        val manifest = GSON.fromJson(file.readText(), PluginManifest::class.java)
        manifest?.takeIf { it.isValid() }
    }.getOrNull()

    /**
     * Builds an [InstalledPlugin] by creating an in-memory dex loader and
     * instantiating the entry class.
     *
     * 通过创建内存 dex 加载器并实例化入口类来构建 [InstalledPlugin]。
     */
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

    /**
     * Installs a plugin from a zip archive: unpacks to a temp dir, validates the
     * manifest, copies into the plugin root and reloads.
     *
     * 从 zip 压缩包安装插件：解压到临时目录、校验清单、复制到插件根目录并重新加载。
     */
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

    /** Uninstalls a plugin by id and reloads. 按 id 卸载插件并重新加载。 */
    fun uninstall(context: Context, id: String): Boolean {
        val target = File(rootDir(), id)
        val removed = target.deleteRecursively()
        reload(context)
        return removed
    }

    /**
     * Unzips [archive] into [target], skipping junk entries and path traversal.
     * If the archive wraps everything in a single folder, that folder is returned.
     *
     * 将 [archive] 解压到 [target]，跳过垃圾条目与路径穿越。
     * 若压缩包将所有内容包裹在单一文件夹中，则返回该文件夹。
     */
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
