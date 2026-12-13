package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.ForgeOldModMetadata
import com.cmc.launcher.game.version.mod.meta.ForgeOldModMetadataList
import com.cmc.launcher.utils.GSON
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

object ForgeOldModMetadataReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        val metadata = archive.open("mcmod.info")?.bufferedReader()?.use { input ->
            val reader = JsonReader(input)
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> GSON.fromJson<Array<ForgeOldModMetadata>>(
                    reader, Array<ForgeOldModMetadata>::class.java
                )?.firstOrNull()
                JsonToken.BEGIN_OBJECT -> GSON.fromJson<ForgeOldModMetadataList>(
                    reader, ForgeOldModMetadataList::class.java
                )?.modList?.firstOrNull()
                else -> null
            }
        } ?: return null
        val authors = when {
            metadata.authors.isNotEmpty() -> metadata.authors
            metadata.authorList.isNotEmpty() -> metadata.authorList
            metadata.author.isNotBlank() -> listOf(metadata.author)
            metadata.credits.isNotBlank() -> listOf(metadata.credits)
            else -> emptyList()
        }
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = metadata.modId,
            loader = ModLoader.FORGE,
            name = metadata.name,
            description = metadata.description,
            version = metadata.version,
            authors = authors,
            icon = archive.icon(metadata.logoFile)
        )
    }
}
