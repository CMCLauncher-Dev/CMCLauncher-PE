package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.game.download.addon.platform.PlatformVersion

data class ModManifest(
    val data: ModData,
    val new: PlatformVersion,
)
