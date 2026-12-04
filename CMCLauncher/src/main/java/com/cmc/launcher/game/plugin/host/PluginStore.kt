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

data class StorePlugin(
    val slug: String,
    val name: String,
    val summary: String,
    val author: String,
    val versionName: String,
    val versionCode: Int,
    val fileSize: Long,
    val downloadCount: Int
)

object PluginStore {

    fun url(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URL, "")
            .orEmpty()
            .trim()

    fun setUrl(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URL, value.trim())
            .apply()
    }

    private fun normalize(base: String): String = base.trimEnd('/')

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

    suspend fun install(context: Context, slug: String): Result<PluginManifest> {
        val archive = download(context, slug).getOrElse { return Result.failure(it) }
        val result = PluginHost.install(context, archive)
        runCatching { archive.delete() }
        return result
    }
}