package com.cmc.launcher.game.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

internal data class ProbeSample(
    val speedBytesPerSec: Long? = null,
    val latencyMs: Long? = null,
    val error: String? = null
)

object GithubMirrorProbe {
    internal const val PROBE_URL =
        "https://github.com/CMCLauncher-Dev/CMCLauncher-PE/raw/main/gradle/wrapper/gradle-wrapper.jar"
    internal const val PROBE_TIMEOUT_MS = 3000
    internal const val MAX_PROBE_BYTES = 128 * 1024
    internal const val MIN_PROBE_BYTES = 1024
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private val mutex = Mutex()

    private data class CachedRanking(
        val createdAt: Long,
        val ranking: GithubSourceRanking
    )

    @Volatile
    private var cachedRanking: CachedRanking? = null

    suspend fun ranked(force: Boolean = false): GithubSourceRanking = mutex.withLock {
        val now = System.currentTimeMillis()
        val cached = cachedRanking
        if (!force && cached != null && now - cached.createdAt < CACHE_TTL_MS) {
            cached.ranking
        } else {
            val samples = probeUrls(GithubMirrors.all.associate { it.key to it.rewrite(PROBE_URL) })
            val results = GithubMirrors.all.map { source ->
                val sample = samples[source.key] ?: ProbeSample(error = "NO_RESULT")
                GithubSourceResult(
                    source = source,
                    speedBytesPerSec = sample.speedBytesPerSec,
                    latencyMs = sample.latencyMs,
                    error = sample.error
                )
            }
            val ranking = GithubSourceRankingPolicy.rank(results)
            cachedRanking = CachedRanking(now, ranking)
            ranking
        }
    }

    fun invalidate() {
        cachedRanking = null
    }

    internal suspend fun probeUrls(
        urls: Map<String, String>,
        timeoutMs: Int = PROBE_TIMEOUT_MS,
        maxBytes: Int = MAX_PROBE_BYTES
    ): Map<String, ProbeSample> = withContext(Dispatchers.IO) {
        coroutineScope {
            urls.entries.map { (key, url) ->
                async {
                    key to probeOne(url, timeoutMs, maxBytes)
                }
            }.awaitAll().toMap()
        }
    }

    private fun probeOne(url: String, timeoutMs: Int, maxBytes: Int): ProbeSample {
        val startNs = System.nanoTime()
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = true
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "CMCLauncher")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", "bytes=0-${maxBytes - 1}")
                val code = connection.responseCode
                val contentType = connection.contentType.orEmpty()
                if (code != HttpURLConnection.HTTP_PARTIAL) {
                    return ProbeSample(
                        error = if (code == HttpURLConnection.HTTP_OK) {
                            "HTTP 200 (no Range support)"
                        } else {
                            "HTTP $code"
                        }
                    )
                }
                if (contentType.startsWith("text/", ignoreCase = true)) {
                    return ProbeSample(error = "HTTP $code ($contentType)")
                }
                var total = 0L
                val header = ByteArray(2)
                var headerBytes = 0
                val buffer = ByteArray(16 * 1024)
                connection.inputStream.use { input ->
                    while (total < maxBytes) {
                        val remaining = minOf(buffer.size.toLong(), maxBytes - total).toInt()
                        val read = input.read(buffer, 0, remaining)
                        if (read <= 0) break
                        if (headerBytes < header.size) {
                            val copied = minOf(read, header.size - headerBytes)
                            for (index in 0 until copied) {
                                header[headerBytes + index] = buffer[index]
                            }
                            headerBytes += copied
                            if (headerBytes == header.size &&
                                (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte())
                            ) {
                                return ProbeSample(error = "Unexpected content")
                            }
                        }
                        total += read
                    }
                }
                if (total < MIN_PROBE_BYTES) {
                    return ProbeSample(error = "EMPTY_BODY")
                }
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                ProbeSample(
                    speedBytesPerSec = total * 1000L / elapsedMs,
                    latencyMs = elapsedMs,
                    error = null
                )
            } finally {
                runCatching { connection.disconnect() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ProbeSample(error = error.javaClass.simpleName)
        }
    }
}