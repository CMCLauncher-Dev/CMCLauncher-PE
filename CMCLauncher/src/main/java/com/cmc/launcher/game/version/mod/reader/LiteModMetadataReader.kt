package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.LiteModMetadata
import com.cmc.launcher.utils.GSON

object LiteModMetadataReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        val metadata = archive.open("litemod.json")?.bufferedReader()?.use {
            GSON.fromJson(it, LiteModMetadata::class.java)
        } ?: return null
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = metadata.name,
            loader = ModLoader.LITE_LOADER,
            name = metadata.name,
            description = metadata.description,
            version = metadata.version,
            authors = metadata.author.orEmpty().split(',', ';', '&').map { it.trim() }.filter { it.isNotBlank() }
        )
    }
}
