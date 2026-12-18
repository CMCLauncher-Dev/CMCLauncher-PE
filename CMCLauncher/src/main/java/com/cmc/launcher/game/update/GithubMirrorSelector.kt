package com.cmc.launcher.game.update

import com.cmc.launcher.setting.AllSettings

object GithubMirrorSelector {
    suspend fun sourcesFor(
        originalUrl: String,
        allowSpeedTest: Boolean = true
    ): List<GithubMirror> {
        if (!GithubMirrors.canAccelerate(originalUrl)) {
            return listOf(GithubMirrors.official)
        }
        val configured = AllSettings.githubDownloadSource.getValue()
        if (configured == GithubMirrors.OFFICIAL_KEY) {
            return listOf(GithubMirrors.official)
        }
        if (configured != GithubMirrors.AUTO_KEY) {
            val chosen = GithubMirrors.byKey(configured) ?: return GithubMirrors.defaultOrder()
            return listOf(chosen) + GithubMirrors.defaultOrder().filterNot { it.key == chosen.key }
        }
        if (allowSpeedTest && AllSettings.githubAutoSpeedTest.getValue()) {
            val ranking = GithubMirrorProbe.ranked()
            if (ranking.usable.isNotEmpty()) {
                return GithubSourceRankingPolicy.ordered(ranking, GithubMirrors.defaultOrder())
            }
        }
        return GithubMirrors.defaultOrder()
    }

    suspend fun urlsFor(
        originalUrl: String,
        allowSpeedTest: Boolean = true
    ): List<String> = sourcesFor(originalUrl, allowSpeedTest).map { it.rewrite(originalUrl) }
}