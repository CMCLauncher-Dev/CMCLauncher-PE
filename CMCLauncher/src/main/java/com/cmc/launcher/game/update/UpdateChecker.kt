package com.cmc.launcher.game.update
import com.cmc.launcher.setting.enums.UpdateChannel
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * 一次 GitHub Release 的更新信息。
 *
 * Update information for a single GitHub release.
 *
 * @property version 语义化版本号（如 1.2.3）
 * @property name 发布名称
 * @property pageUrl 发布页面链接
 * @property apkUrl APK 下载地址（可能为空）
 * @property apkSize APK 文件大小（字节）
 * @property prerelease 是否为预发布版本
 * @property publishedAt 发布时间（Unix 毫秒时间戳）
 */
data class UpdateRelease(
    val version: String,
    val name: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSize: Long,
    val prerelease: Boolean,
    val publishedAt: Long,
    val apkSha256: String? = null
)

/**
 * 启动器更新检查器。
 *
 * 通过 GitHub Releases API 查询最新版本，并按更新渠道
 * （稳定版 / 预发布）与版本偏好（Lite / 完整版）筛选出最佳候选。
 *
 * Launcher update checker.
 *
 * Queries the latest version via the GitHub Releases API and selects the
 * best candidate based on the update channel (stable / prerelease) and
 * version preference (Lite / full).
 */
object UpdateChecker {

    // GitHub Releases API 地址（取最近 30 条）
    // GitHub Releases API URL (fetches the latest 30 releases)
    private const val RELEASES_URL =
        "https://api.github.com/repos/CMCLauncher-Dev/CMCLauncher-PE/releases?per_page=30"

    // 语义化版本号匹配正则（x.y.z，可带 - 预发布后缀，如 1.0.6-beta15）
    // Semantic version (x.y.z, optionally with a -prerelease suffix, e.g. 1.0.6-beta15) matching regex
    private val VERSION_PATTERN = Regex("""(?<!\d)(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z]+))?(?!\d)""")

    // 后缀末尾的序号匹配正则（beta15 -> 15，rc2 -> 2）
    // Trailing sequence number of a version suffix (beta15 -> 15, rc2 -> 2)
    private val SUFFIX_NUMBER_PATTERN = Regex("""\d+$""")

    /**
     * 查询指定渠道下的最新可用版本。
     *
     * 在 IO 线程执行网络请求；[channel] 为 STABLE 时忽略预发布版本，
     * [preferLite] 为 true 时优先选择 Lite 版 APK。
     *
     * Queries the latest available version for the given channel.
     *
     * Runs the network request on the IO dispatcher; prerelease versions
     * are ignored when [channel] is STABLE, and the Lite APK is preferred
     * when [preferLite] is true.
     */
    suspend fun latest(channel: UpdateChannel, preferLite: Boolean): UpdateRelease? =
        withContext(Dispatchers.IO) {
            val sources = GithubMirrorSelector.sourcesFor(RELEASES_URL)
            var firstError: Throwable? = null
            for (source in sources) {
                val connection = try {
                    URL(source.rewrite(RELEASES_URL)).openConnection() as HttpURLConnection
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    firstError = firstError ?: error
                    continue
                }
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "CMCLauncher")
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        firstError = firstError ?: IllegalStateException("HTTP ${connection.responseCode}")
                        continue
                    }
                    val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                    var best: UpdateRelease? = null
                    for (index in 0 until releases.length()) {
                        val release = releases.getJSONObject(index)
                        if (release.optBoolean("draft")) continue
                        val prerelease = release.optBoolean("prerelease")
                        if (channel == UpdateChannel.STABLE && prerelease) continue
                        val parsed = parse(release, prerelease, preferLite) ?: continue
                        if (best == null || isBetterCandidate(parsed, best, channel)) {
                            best = parsed
                        }
                    }
                    return@withContext best
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    firstError = firstError ?: error
                    Logger.debug("UpdateChecker", "Update source ${source.key} failed", error)
                } finally {
                    connection.disconnect()
                }
            }
            firstError?.let { Logger.warning("UpdateChecker", "All GitHub update sources failed", it) }
            null
        }

    /**
     * 判断候选版本是否比已安装版本更新。
     * 已安装版本为空时视为需要更新。
     *
     * Checks whether the candidate version is newer than the installed one.
     * Returns true when the installed version is blank.
     */
    fun isNewer(installed: String?, candidate: String): Boolean {
        if (installed.isNullOrBlank()) return true
        val base = compareVersions(installed.substringBefore('-'), candidate.substringBefore('-'))
        if (base != 0) return base < 0
        if (installed.contains('-') && !candidate.contains('-')) return false
        return compareVersions(candidate, installed) > 0
    }

    /**
     * 解析单条 Release JSON 为 [UpdateRelease]；
     * 无法提取版本号或找不到 APK 资源时返回 null。
     *
     * Parses a single release JSON into [UpdateRelease];
     * returns null when no version can be extracted or no APK asset is found.
     */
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
            }.getOrDefault(0L),
            apkSha256 = parseAssetSha256(asset.optString("digest"))
        )
    }

    fun parseAssetSha256(digest: String?): String? {
        val value = digest?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (!value.startsWith("sha256:", ignoreCase = true)) return null
        val hex = value.substring("sha256:".length).trim()
        val valid = hex.length == 64 && hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return if (valid) hex.lowercase() else null
    }

    /**
     * 从资源列表中挑选 APK 资源。
     * 区分 Lite 版与完整版，按 [preferLite] 偏好返回，
     * 首选类型缺失时回退到另一类型。
     *
     * Picks an APK asset from the asset list.
     * Distinguishes Lite from full builds and returns according to
     * [preferLite], falling back to the other type when the preferred one
     * is missing.
     */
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

    /**
     * 从文本中提取完整语义化版本号（x.y.z，可带 - 预发布后缀，如 1.0.6-beta15），
     * 未匹配到返回 null。
     *
     * Extracts a full semantic version (x.y.z, optionally with a -prerelease
     * suffix, e.g. 1.0.6-beta15) from the text; returns null when no match
     * is found.
     */
    private fun extractVersion(text: String): String? {
        val match = VERSION_PATTERN.find(text) ?: return null
        return match.value
    }

    /**
     * 返回版本后缀的优先级排名（用于同数字版本比较）：
     * 正式版(4) > rc(3) > beta(2) > alpha(1) > 其他(0)。
     *
     * Returns the priority rank of a version suffix (used when the numeric
     * parts are equal):
     * release(4) > rc(3) > beta(2) > alpha(1) > other(0).
     */
    private fun suffixRank(suffix: String): Int {
        if (suffix.isBlank()) return 4
        return when {
            suffix.startsWith("rc") || suffix.startsWith("RC") -> 3
            suffix.startsWith("beta") || suffix.startsWith("b") -> 2
            suffix.startsWith("alpha") || suffix.startsWith("a") -> 1
            else -> 0
        }
    }

    /**
     * 返回版本后缀末尾的序号（如 beta15 -> 15），无数字序号返回 0。
     *
     * Returns the trailing number of a version suffix (e.g. beta15 -> 15),
     * or 0 when the suffix has no trailing number.
     */
    private fun suffixNumber(suffix: String): Int =
        SUFFIX_NUMBER_PATTERN.find(suffix)?.value?.toIntOrNull() ?: 0

    /**
     * 将版本号拆分为数字段列表（忽略 '-' 之后的后缀部分）。
     *
     * Splits a version into a list of numeric parts (ignoring the suffix
     * after '-').
     */
    private fun numericParts(version: String): List<Int> =
        version.substringBefore('-')
            .split('.')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    /**
     * 比较两个版本号：先逐段比较数字部分，
     * 数字部分相同时再按后缀优先级比较，
     * 后缀类型也相同时再按后缀序号比较（如 beta15 > beta14）。
     * 返回值遵循 Comparator 约定（正数表示 left 更新）。
     *
     * Compares two versions: compares numeric parts segment by segment,
     * then falls back to suffix priority when the numeric parts are equal,
     * and finally compares the suffix number when the suffix type is also
     * equal (e.g. beta15 > beta14).
     * The return value follows the Comparator convention (positive means
     * left is newer).
     */
    private fun compareVersions(left: String, right: String): Int {
        val leftParts = numericParts(left)
        val rightParts = numericParts(right)
        for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
            val leftValue = leftParts.getOrElse(index) { 0 }
            val rightValue = rightParts.getOrElse(index) { 0 }
            if (leftValue != rightValue) return leftValue - rightValue
        }
        val leftSuffix = left.substringAfter('-', "")
        val rightSuffix = right.substringAfter('-', "")
        val rankDiff = suffixRank(leftSuffix) - suffixRank(rightSuffix)
        if (rankDiff != 0) return rankDiff
        if (leftSuffix.isBlank() || rightSuffix.isBlank()) return 0
        return suffixNumber(leftSuffix) - suffixNumber(rightSuffix)
    }

    /**
     * 渠道感知的候选选择：STABLE 渠道下 Pure 版本号比较即可；
     * BETA 渠道下，当数字部分相同且候选是预发布版时，
     * 优先候选（保证 beta15 能压过同数字的正式版，从而持续推送 beta 线）。
     *
     * Channel-aware candidate selection: for the STABLE channel the plain
     * version comparison is enough; for the BETA channel, when the numeric
     * parts are equal and the candidate is a prerelease, the candidate wins
     * (so beta15 can beat a stable release with the same numeric part and
     * beta-line updates keep flowing).
     */
    private fun isBetterCandidate(
        candidate: UpdateRelease,
        current: UpdateRelease,
        channel: UpdateChannel
    ): Boolean {
        if (candidate.version.substringBefore('-') != current.version.substringBefore('-')) {
            return compareVersions(candidate.version, current.version) > 0
        }
        if (channel == UpdateChannel.BETA && candidate.prerelease != current.prerelease) {
            return candidate.prerelease
        }
        return compareVersions(candidate.version, current.version) > 0
    }
}