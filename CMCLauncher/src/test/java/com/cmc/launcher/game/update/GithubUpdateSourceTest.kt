package com.cmc.launcher.game.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.security.MessageDigest

class GithubUpdateSourceTest {
    @get:Rule
    val folder = TemporaryFolder()
    private var server: HttpServer? = null

    @After
    fun tearDown() {
        server?.stop(0)
    }

    private fun candidate(key: String, speed: Long? = null, latency: Long? = null, error: String? = null) =
        GithubSourceResult(
            source = GithubMirror(key, key, "https://$key/"),
            speedBytesPerSec = speed,
            latencyMs = latency,
            error = error
        )

    @Test
    fun ranksUsableSourcesBySpeedThenLatencyThenKey() {
        val ranking = GithubSourceRankingPolicy.rank(
            listOf(
                candidate("slow", speed = 10, latency = 5),
                candidate("fast", speed = 900, latency = 50),
                candidate("tie-b", speed = 100, latency = 5),
                candidate("tie-a", speed = 100, latency = 5),
                candidate("quick", speed = 100, latency = 1),
                candidate("forbidden", error = "HTTP 403"),
                candidate("html", error = "HTTP 200 (text/html)")
            )
        )
        assertEquals(
            listOf("fast", "quick", "tie-a", "tie-b", "slow"),
            ranking.usable.map { it.source.key }
        )
        assertEquals(listOf("forbidden", "html"), ranking.rejected.map { it.source.key })
        assertEquals(listOf("fast", "tie-a"), ranking.remaining(setOf("quick", "tie-b", "slow")).map { it.key })
    }

    @Test
    fun allRejectedLeavesOnlyFallbackCandidates() {
        val ranking = GithubSourceRankingPolicy.rank(
            listOf(candidate("timeout", error = "Timeout"), candidate("missing", error = "HTTP 404"))
        )
        assertFalse(ranking.usable.isNotEmpty())
        assertTrue(ranking.remaining(emptySet()).isEmpty())
        val fallback = listOf(
            GithubMirror("official", "GitHub", null),
            GithubMirror("timeout", "timeout", "https://timeout/")
        )
        assertEquals(
            listOf("official", "timeout"),
            GithubSourceRankingPolicy.ordered(ranking, fallback).map { it.key }
        )
    }

    @Test
    fun usableSourcesStayFirstAndRejectedSourcesRemainFallbacks() {
        val ranking = GithubSourceRankingPolicy.rank(
            listOf(
                candidate("fast", speed = 900, latency = 50),
                candidate("slow", speed = 10, latency = 5),
                candidate("blocked", error = "HTTP 403")
            )
        )
        val fallback = listOf(
            GithubMirror("official", "GitHub", null),
            GithubMirror("blocked", "blocked", "https://blocked/"),
            GithubMirror("fast", "fast", "https://fast/"),
            GithubMirror("slow", "slow", "https://slow/")
        )
        assertEquals(
            listOf("fast", "slow", "official", "blocked"),
            GithubSourceRankingPolicy.ordered(ranking, fallback).map { it.key }
        )
    }

    @Test
    fun mirrorAndOfficialRewriteUrlsConsistently() {
        val api = "https://api.github.com/repos/CMCLauncher-Dev/CMCLauncher-PE/releases?per_page=30"
        val release = "https://github.com/CMCLauncher-Dev/CMCLauncher-PE/releases/download/v1.0.6-beta18/app.apk"
        assertEquals(api, GithubMirrors.official.rewrite(api))
        assertEquals(release, GithubMirrors.official.rewrite(release))
        val mirror = GithubMirrors.byKey("gh-proxy.com")!!
        assertEquals("https://gh-proxy.com/$release", mirror.rewrite(release))
        assertFalse(GithubMirrors.canAccelerate(api))
        assertTrue(GithubMirrors.canAccelerate(release))
        assertFalse(GithubMirrors.mirrors.any { it.prefix.isNullOrBlank() })
        assertEquals(GithubMirrors.all.size, GithubMirrors.all.map { it.key }.toSet().size)
    }

    @Test
    fun probeAcceptsValidSmallFileAndRejectsFakeSuccessResponses() = runBlocking {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val valid = ByteArray(4096) {
            when (it) {
                0 -> 0x50.toByte()
                1 -> 0x4B.toByte()
                else -> it.toByte()
            }
        }
        val html = "<html><body>mirror error</body></html>".toByteArray()
        val notZip = ByteArray(4096) { 1.toByte() }
        http.createContext("/valid") { exchange ->
            exchange.responseHeaders.set("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(206, valid.size.toLong())
            exchange.responseBody.use { it.write(valid) }
        }
        http.createContext("/html") { exchange ->
            exchange.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(206, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        http.createContext("/not-zip") { exchange ->
            exchange.responseHeaders.set("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(206, notZip.size.toLong())
            exchange.responseBody.use { it.write(notZip) }
        }
        http.createContext("/no-range") { exchange ->
            exchange.responseHeaders.set("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, valid.size.toLong())
            exchange.responseBody.use { it.write(valid) }
        }
        http.createContext("/forbidden") { exchange ->
            exchange.sendResponseHeaders(403, 0)
            exchange.close()
        }
        http.start()
        server = http
        val base = "http://127.0.0.1:${http.address.port}"
        val results = GithubMirrorProbe.probeUrls(
            mapOf(
                "valid" to "$base/valid",
                "html" to "$base/html",
                "not_zip" to "$base/not-zip",
                "no_range" to "$base/no-range",
                "forbidden" to "$base/forbidden"
            ),
            timeoutMs = 3_000,
            maxBytes = 8192
        )
        val ok = results.getValue("valid")
        assertTrue(ok.error == null)
        assertTrue((ok.speedBytesPerSec ?: 0L) > 0L)
        assertTrue(results.getValue("html").error.orEmpty().contains("text/html"))
        assertTrue(results.getValue("no_range").error.orEmpty().contains("Range support"))
        assertEquals("HTTP 403", results.getValue("forbidden").error)
        assertEquals("Unexpected content", results.getValue("not_zip").error)
    }

    @Test
    fun parsesOnlyValidSha256AssetDigests() {
        val digest = "a".repeat(64)
        assertEquals(digest, UpdateChecker.parseAssetSha256("sha256:$digest"))
        assertEquals(digest, UpdateChecker.parseAssetSha256("SHA256:${digest.uppercase()}"))
        assertNull(UpdateChecker.parseAssetSha256(null))
        assertNull(UpdateChecker.parseAssetSha256("md5:$digest"))
        assertNull(UpdateChecker.parseAssetSha256("sha256:1234"))
        assertNull(UpdateChecker.parseAssetSha256("sha256:${"a".repeat(64)}0"))
    }

    @Test
    fun downloadedUpdateMustMatchApkHeaderSizeAndDigest() {
        val file = folder.newFile("update.apk")
        val content = byteArrayOf(0x50, 0x4B, 3, 4, 5, 6)
        file.writeBytes(content)
        val digest = MessageDigest.getInstance("SHA-256").digest(content)
            .joinToString("") { "%02x".format(it) }
        val release = UpdateRelease(
            version = "1.0.6-beta18",
            name = "beta18",
            pageUrl = "https://example.invalid/release",
            apkUrl = "https://example.invalid/app.apk",
            apkSize = content.size.toLong(),
            prerelease = true,
            publishedAt = 0L,
            apkSha256 = digest
        )
        verifyUpdateArtifact(file, release)
        assertTrue(runCatching {
            verifyUpdateArtifact(file, release.copy(apkSha256 = "0".repeat(64)))
        }.isFailure)
        assertTrue(runCatching {
            verifyUpdateArtifact(file, release.copy(apkSize = content.size + 1L))
        }.isFailure)
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        assertTrue(runCatching {
            verifyUpdateArtifact(file, release.copy(apkSize = 0L, apkSha256 = null))
        }.isFailure)
    }
}