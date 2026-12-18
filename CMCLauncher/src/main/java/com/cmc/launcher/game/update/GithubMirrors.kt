package com.cmc.launcher.game.update

import com.cmc.launcher.utils.isChinaMainland

data class GithubMirror(
    val key: String,
    val displayName: String,
    val prefix: String?
) {
    fun rewrite(url: String): String = if (prefix.isNullOrEmpty()) url else prefix + url
}

object GithubMirrors {
    const val AUTO_KEY = "auto"
    const val OFFICIAL_KEY = "official"
    val official = GithubMirror(OFFICIAL_KEY, "GitHub", null)
    val mirrors = listOf(
        GithubMirror("gh-proxy.com", "gh-proxy.com", "https://gh-proxy.com/"),
        GithubMirror("gh-proxy.org", "gh-proxy.org", "https://gh-proxy.org/"),
        GithubMirror("ghfast.top", "ghfast.top", "https://ghfast.top/"),
        GithubMirror("ghproxy.net", "ghproxy.net", "https://ghproxy.net/"),
        GithubMirror("github.moeyy.xyz", "github.moeyy.xyz", "https://github.moeyy.xyz/"),
        GithubMirror("ghfile.geekertao.top", "ghfile.geekertao.top", "https://ghfile.geekertao.top/"),
        GithubMirror("hub.gitmirror.com", "hub.gitmirror.com", "https://hub.gitmirror.com/"),
        GithubMirror("gh.h233.eu.org", "gh.h233.eu.org", "https://gh.h233.eu.org/"),
        GithubMirror("github.boki.moe", "github.boki.moe", "https://github.boki.moe/"),
        GithubMirror("gh.xx9527.cn", "gh.xx9527.cn", "https://gh.xx9527.cn/")
    )
    val all: List<GithubMirror> = listOf(official) + mirrors
    fun byKey(key: String): GithubMirror? = all.firstOrNull { it.key == key }
    fun canAccelerate(url: String): Boolean =
        url.startsWith("https://github.com/") && url.contains("/releases/download/")
    fun defaultOrder(): List<GithubMirror> =
        if (isChinaMainland()) mirrors + official else all
}

data class GithubSourceResult(
    val source: GithubMirror,
    val speedBytesPerSec: Long? = null,
    val latencyMs: Long? = null,
    val error: String? = null
) {
    val usable: Boolean get() = error == null && speedBytesPerSec != null
}

data class GithubSourceRanking(
    val usable: List<GithubSourceResult>,
    val rejected: List<GithubSourceResult>
) {
    fun remaining(failedKeys: Set<String>): List<GithubMirror> =
        usable.filterNot { it.source.key in failedKeys }.map { it.source }
}

object GithubSourceRankingPolicy {
    private val fastestFirst = compareByDescending<GithubSourceResult> { it.speedBytesPerSec ?: -1L }
        .thenBy { it.latencyMs ?: Long.MAX_VALUE }
        .thenBy { it.source.key }

    fun rank(candidates: Collection<GithubSourceResult>): GithubSourceRanking {
        val (usable, rejected) = candidates.partition { it.usable }
        return GithubSourceRanking(
            usable = usable.sortedWith(fastestFirst),
            rejected = rejected.sortedBy { it.source.key }
        )
    }
    fun ordered(ranking: GithubSourceRanking, fallback: List<GithubMirror>): List<GithubMirror> {
        val result = LinkedHashMap<String, GithubMirror>()
        ranking.usable.forEach { result[it.source.key] = it.source }
        fallback.forEach { result.putIfAbsent(it.key, it) }
        return result.values.toList()
    }
}