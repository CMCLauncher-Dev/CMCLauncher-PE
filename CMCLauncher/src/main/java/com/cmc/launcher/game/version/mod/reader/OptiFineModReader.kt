package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader

object OptiFineModReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        if (!archive.contains("optifine/Installer.class")) return null
        if (!archive.contains("optifine/OptiFineTweaker.class")) return null
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = "optifine",
            loader = ModLoader.OPTIFINE,
            name = "OptiFine",
            version = archive.tryGetOptiFineVersion(),
            authors = listOf("sp614x"),
            checkRemote = false
        )
    }
}
