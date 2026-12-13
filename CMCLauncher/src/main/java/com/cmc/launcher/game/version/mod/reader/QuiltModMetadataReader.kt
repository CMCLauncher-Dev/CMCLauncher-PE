package com.cmc.launcher.game.version.mod.reader

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.ModArchive
import com.cmc.launcher.game.version.mod.ModMetadataReader
import com.cmc.launcher.game.version.mod.meta.QuiltModMetadata
import com.cmc.launcher.utils.GSON
import com.google.gson.JsonObject

object QuiltModMetadataReader : ModMetadataReader {
    override fun read(archive: ModArchive): LocalMod? {
        val metadata = archive.open("quilt.mod.json")?.bufferedReader()?.use {
            GSON.fromJson(it, QuiltModMetadata::class.java)
        } ?: return null
        if (metadata.schemaVersion != 1) return null
        val loader = metadata.quiltLoader
        return LocalMod(
            modFile = archive.file,
            fileSize = archive.file.length(),
            id = loader.id,
            loader = ModLoader.QUILT,
            name = loader.metadata.name,
            description = loader.metadata.description,
            version = loader.version,
            authors = parseContributors(loader.metadata.contributors),
            icon = archive.icon(loader.metadata.icon),
            dependencies = dependencyMap(loader),
            unlessDependencies = unlessMap(loader)
        )
    }

    private fun dependencyMap(loader: QuiltModMetadata.QuiltLoader): Map<String, String> {
        return loader.depends
            ?.filter { it.optional != true }
            ?.associate { it.id to "" }
            ?: emptyMap()
    }

    private fun unlessMap(loader: QuiltModMetadata.QuiltLoader): Map<String, String> {
        return loader.depends
            ?.filter { it.unless != null }
            ?.mapNotNull { dependency ->
                val unlessId = dependency.unless?.get("id")?.asString ?: return@mapNotNull null
                dependency.id to unlessId
            }
            ?.toMap()
            ?: emptyMap()
    }

    private fun parseContributors(contributors: JsonObject?): List<String> {
        if (contributors == null) return emptyList()

        return contributors.entrySet().map { (name, role) ->
            val roleText = role.asJsonPrimitive?.asString?.takeIf { it.isNotBlank() }
            if (roleText != null) "$name ($roleText)" else name
        }
    }
}
