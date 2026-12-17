package com.cmc.launcher.game.version.mod.update

import java.time.Instant

internal fun isCompatibleModUpdate(
    minecraft: String,
    loader: String,
    gameVersions: Array<String>,
    loaders: List<String>,
    published: Instant,
    installed: Instant,
): Boolean =
    minecraft in gameVersions && loader.isNotBlank() && loaders.any { it.equals(loader, true) } && published > installed
