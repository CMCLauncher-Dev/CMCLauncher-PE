package com.cmc.launcher.game.plugin.host

import android.content.Context
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "PluginStore"
private const val PREFS = "plugin_store"
private const val KEY_URL = "store_url"
private const val DEFAULT_URL = "https://plugin.cmclauncher.org"

/**
 * A plugin entry advertised by the remote plugin store.
 *
 * 远程插件商店中列出的插件条目。
 */
data class StorePlugin(
    /** Unique slug used in store API paths. 商店 API 路径中使用的唯一标识。 */
    val slug: String,
    /** Display name. 显示名称。 */
    val name: String,
    /** Short summary. 简短摘要。 */
    val summary: String,
    /** Author. 作者。 */
    val author: String,
    /** Human-readable version. 人类可读的版本号。 */
    val versionName: String,
    /** Numeric version code. 数字版本号。 */
    val versionCode: Int,
    /** File size in bytes. 文件大小（字节）。 */
    val fileSize: Long,
    /** Download count. 下载次数。 */
    val downloadCount: Int
)

/**
 * Client for a user-configured remote plugin store (list / download / install).
 *
 * 面向用户配置的远程插件商店的客户端（列表 / 下载 / 安装）。
 */
object PluginStore {

    /** Currently configured store base URL. 当前配置的商店基础地址。 */
    fun url(context: Context): String {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URL, DEFAULT_URL)
            .orEmpty()
            .trim()
        return if (stored.contains("cmcpeplugin.dpdns.org")) DEFAULT_URL else stored
    }

    /** Persists the store base URL. 保存商店基础地址。 */
    fun setUrl(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URL, value.trim())
            .apply()
    }

    /** Strips a trailing slash from the base URL. 去除基础地址末尾的斜杠。 */
    private fun normalize(base: String): String = base.trimEnd('/')

    /**
     * Fetches the plugin list from `<base>/api/plugins`.
     *
     * 从 `<base>/api/plugins` 获取插件列表。
     */
    suspend fun list(context: Context): Result<List<StorePlugin>> = withContext(Dispatchers.IO) {
        val base = url(context)
        if (base.isBlank()) return@withContext Result.failure(IllegalStateException("请先填写商店地址"))
        runCatching {
            val connection = URL(normalize(base) + "/api/plugins").openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "CMCLauncher")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    error("商店返回 ${connection.responseCode}")
                }
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                val array = JSONObject(text).optJSONArray("plugins")
                    ?: return@runCatching emptyList()
                val result = ArrayList<StorePlugin>(array.length())
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val slug = item.optString("slug")
                    if (slug.isBlank()) continue
                    result.add(
                        StorePlugin(
                            slug = slug,
                            name = item.optString("name"),
                            summary = item.optString("summary"),
                            author = item.optString("author"),
                            versionName = item.optString("version_name"),
                            versionCode = item.optInt("version_code"),
                            fileSize = item.optLong("file_size"),
                            downloadCount = item.optInt("download_count")
                        )
                    )
                }
                result
            } finally {
                connection.disconnect()
            }
        }
    }

    /**
     * Downloads a plugin archive to the cache dir, reporting progress.
     *
     * 将插件压缩包下载到缓存目录，并报告进度。
     */
    suspend fun download(
        context: Context,
        slug: String,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        val base = url(context)
        if (base.isBlank()) return@withContext Result.failure(IllegalStateException("请先填写商店地址"))
        runCatching {
            val connection = URL(normalize(base) + "/api/plugins/$slug/download").openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("User-Agent", "CMCLauncher")
            val target = File(context.cacheDir, "store-$slug.zip")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    error("下载失败（${connection.responseCode}）")
                }
                val total = connection.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, total)
                        }
                    }
                }
                Logger.info(TAG, "Downloaded $slug ($downloaded bytes)")
                target
            } finally {
                connection.disconnect()
            }
        }
    }

    /**
     * Downloads and installs a store plugin, then deletes the archive.
     *
     * 下载并安装商店插件，随后删除压缩包。
     */
    suspend fun install(context: Context, slug: String): Result<PluginManifest> {
        val archive = download(context, slug).getOrElse { return Result.failure(it) }
        val result = PluginHost.install(context, archive)
        runCatching { archive.delete() }
        return result
    }
}
