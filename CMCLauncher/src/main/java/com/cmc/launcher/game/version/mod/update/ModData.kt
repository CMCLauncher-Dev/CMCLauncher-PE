package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.game.version.mod.ModProject
import org.jackhuang.hmcl.addon.AddonProjectInfo
import java.io.File

data class ModData(
    val file: File,
    val project: ModProject,
    val mcMod: AddonProjectInfo?,
    val currentVersion: String,
    val installedSha1: String,
)
