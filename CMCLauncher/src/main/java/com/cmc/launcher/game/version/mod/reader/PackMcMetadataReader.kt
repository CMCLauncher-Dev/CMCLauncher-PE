package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.enabledMod
import com.cmc.launcher.game.version.mod.meta.PackMcMeta
import com.cmc.launcher.utils.GSON

object PackMcMetadataReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        val metadata = archive.open("pack.mcmeta")?.bufferedReader()?.use {
            GSON.fromJson(it, PackMcMeta::class.java)
        } ?: return null
        val name = enabledMod(archive.file).name
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = name,
            loader = ModLoader.PACK,
            name = name,
            description = metadata.pack.description.toPlainText(),
            version = "",
            authors = emptyList()
        )
    }
}
