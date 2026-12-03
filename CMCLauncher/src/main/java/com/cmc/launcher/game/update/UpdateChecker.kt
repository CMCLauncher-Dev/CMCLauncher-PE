package com.cmc.launcher.game.update

import com.cmc.launcher.setting.enums.UpdateChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class UpdateRelease(
    val version: String,
    val name: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSize: Long,
    val prerelease: Boolean,
    val publishedAt: Long
)

object UpdateChecker {

    private const val RELEASES_URL =
        "https://api.github.com/repos/CMCLauncher-Dev/CMCLauncher-PE/releases?per_page=30"

    private val VERSION_PATTERN = Regex("""(?<!\d)(\d+)\.(\d+)\.(\d+)(?!\d)""")

    suspend fun latest(channel: UpdateChannel, preferLite: Boolean): UpdateRelease? =
        withContext(Dispatchers.IO) {
            val connection = URL(RELEASES_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "CMCLauncher")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                var best: UpdateRelease? = null
                for (index in 0 until releases.length()) {
                    val release = releases.getJSONObject(index)
                    if (release.optBoolean("draft")) continue
                    val prerelease = release.optBoolean("prerelease")
                    if (channel == UpdateChannel.STABLE && prerelease) continue
                    val parsed = parse(release, prerelease, preferLite) ?: continue
                    if (best == null || compareVersions(parsed.version, best.version) > 0) {
                        best = parsed
                    }
                }
                best
            } finally {
                connection.disconnect()
            }
        }

    fun isNewer(installed: String?, candidate: String): Boolean {
        if (installed.isNullOrBlank()) return true
        return compareVersions(candidate, installed) > 0
    }

    private fun parse(
        release: JSONObject,
        prerelease: Boolean,
        preferLite: Boolean
    ): UpdateRelease? {
        val name = release.optString("name").ifBlank { release.optString("tag_name") }
        val version = extractVersion(release.optString("tag_name")) ?: extractVersion(name) ?: return null
        val asset = pickAsset(release.optJSONArray("assets") ?: JSONArray(), preferLite) ?: return null
        return UpdateRelease(
            version = version,
            name = name,
            pageUrl = release.optString("html_url"),
            apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() },
            apkSize = asset.optLong("size", 0L),
            prerelease = prerelease,
            publishedAt = runCatching {
                Instant.parse(release.optString("published_at")).toEpochMilli()
            }.getOrDefault(0L)
        )
    }

    private fun pickAsset(assets: JSONArray, preferLite: Boolean): JSONObject? {
        var lite: JSONObject? = null
        var full: JSONObject? = null
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            val assetName = asset.optString("name")
            if (!assetName.endsWith(".apk", ignoreCase = true)) continue
            if (assetName.contains("lite", ignoreCase = true)) {
                if (lite == null) lite = asset
            } else {
                if (full == null) full = asset
            }
        }
        return if (preferLite) lite ?: full else full ?: lite
    }

    private fun extractVersion(text: String): String? {
        val match = VERSION_PATTERN.find(text) ?: return null
        return match.value
    }

    private fun suffixRank(suffix: String): Int {
        if (suffix.isBlank()) return 4
        return when {
            suffix.startsWith("rc") || suffix.startsWith("RC") -> 3
            suffix.startsWith("beta") || suffix.startsWith("b") -> 2
            suffix.startsWith("alpha") || suffix.startsWith("a") -> 1
            else -> 0
        }
    }

    private fun numericParts(version: String): List<Int> =
        version.substringBefore('-')
            .split('.')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    private fun compareVersions(left: String, right: String): Int {
        val leftParts = numericParts(left)
        val rightParts = numericParts(right)
        for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
            val leftValue = leftParts.getOrElse(index) { 0 }
            val rightValue = rightParts.getOrElse(index) { 0 }
            if (leftValue != rightValue) return leftValue - rightValue
        }
        return suffixRank(left.substringAfter('-', "")) - suffixRank(right.substringAfter('-', ""))
    }
}