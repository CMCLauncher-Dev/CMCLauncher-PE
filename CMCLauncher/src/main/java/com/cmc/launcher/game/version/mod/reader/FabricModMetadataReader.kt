package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.FabricModMetadata
import com.cmc.launcher.utils.GSON

object FabricModMetadataReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        val metadata = archive.open("fabric.mod.json")?.bufferedReader()?.use {
            GSON.fromJson(it, FabricModMetadata::class.java)
        } ?: return null
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = metadata.id,
            loader = ModLoader.FABRIC,
            name = metadata.name,
            description = metadata.description,
            version = metadata.version,
            authors = metadata.authors.orEmpty().mapNotNull { it.name },
            icon = archive.icon(metadata.icon),
            dependencies = metadata.depends.orEmpty().mapValues { (_, value) ->
                when {
                    value.isJsonArray -> value.asJsonArray.mapNotNull { it.asJsonPrimitive?.asString }.joinToString(",")
                    value.isJsonPrimitive -> value.asString
                    else -> ""
                }
            }
        )
    }
}
