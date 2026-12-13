package com.cmc.launcher.components.jre

import androidx.annotation.Keep
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.device.Architecture
import com.cmc.launcher.utils.logging.Logger
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val TAG = "JreRemote"
private const val MANIFEST_ASSET = "runtimes/jre-remote.json"

@Keep
data class RemoteJreFile(
    val name: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    val url: String = ""
)

@Keep
data class RemoteJrePack(
    val version: String = "",
    val files: List<RemoteJreFile> = emptyList()
)

object JreRemote {

    fun load(assets: android.content.res.AssetManager): Map<String, RemoteJrePack> {
        return runCatching {
            val text = assets.open(MANIFEST_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
            val type = object : com.google.gson.reflect.TypeToken<Map<String, RemoteJrePack>>() {}.type
            val parsed: Map<String, RemoteJrePack>? = GSON.fromJson(text, type)
            parsed ?: emptyMap()
        }.onFailure {
            Logger.warning(TAG, "Unable to read $MANIFEST_ASSET", it)
        }.getOrDefault(emptyMap())
    }

    fun packFor(packs: Map<String, RemoteJrePack>, jreName: String, arch: String): RemoteJrePack? {
        // 清单按资源目录命名，兼容旧的内部名称。
        // Manifest keys use asset directories. Also accept legacy internal names.
        val pack = packs[jreName] ?: packs[jreName.replaceFirst("Internal-", "jre-")] ?: return null
        val universal = pack.files.firstOrNull { it.name == "universal.tar.xz" } ?: return null
        val bins = pack.files.firstOrNull { it.name == "bin-$arch.tar.xz" } ?: return null
        return pack.copy(files = listOf(universal, bins))
    }

    fun download(
        file: RemoteJreFile,
        target: File,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ) {
        if (target.isFile && target.length() == file.size && file.sha256.isNotBlank()) {
            if (sha256Hex(target) == file.sha256) return
            target.delete()
        }
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, target.name + ".part")
        temporary.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(file.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CMCLauncher")
            }
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code for ${file.url}")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: file.size
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input: InputStream ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var downloaded = 0L
                    var lastReportAt = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.nanoTime()
                        val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
                        if (percent != lastPercent && percent < 100 && now - lastReportAt >= 200_000_000L) {
                            lastPercent = percent
                            lastReportAt = now
                            onProgress(downloaded, total)
                        }
                    }
                    onProgress(downloaded, total)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (file.sha256.isNotBlank() && actual != file.sha256) {
                error("Checksum mismatch for ${file.name}")
            }
            if (file.size > 0 && temporary.length() != file.size) {
                error("Unexpected size for ${file.name}")
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        } finally {
            temporary.delete()
            connection?.disconnect()
        }
    }

    fun architectureName(): String = Architecture.archAsString(
        com.cmc.launcher.ZLApplication.DEVICE_ARCHITECTURE
    )

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}