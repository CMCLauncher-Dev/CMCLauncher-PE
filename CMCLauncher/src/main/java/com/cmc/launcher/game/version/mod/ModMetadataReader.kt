package com.cmc.launcher.game.version.mod

import com.cmc.launcher.game.version.mod.reader.FabricModMetadataReader
import com.cmc.launcher.game.version.mod.reader.ForgeNewModMetadataReader
import com.cmc.launcher.game.version.mod.reader.ForgeOldModMetadataReader
import com.cmc.launcher.game.version.mod.reader.LiteModMetadataReader
import com.cmc.launcher.game.version.mod.reader.OptiFineModReader
import com.cmc.launcher.game.version.mod.reader.PackMcMetadataReader
import com.cmc.launcher.game.version.mod.reader.QuiltModMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

interface ModMetadataReader {
    fun read(archive: ModArchive): LocalMod?

    suspend fun fromLocal(modFile: File): LocalMod = withContext(Dispatchers.IO) {
        ModArchive.open(modFile, includeIcons = true).use { archive ->
            read(archive) ?: throw java.io.IOException("No matching metadata in $modFile")
        }
    }
}

private val NORMAL_READERS = arrayOf<ModMetadataReader>(
    OptiFineModReader,
    ForgeOldModMetadataReader,
    ForgeNewModMetadataReader,
    FabricModMetadataReader,
    QuiltModMetadataReader,
    PackMcMetadataReader
)

val MOD_READERS = mapOf<String, Array<ModMetadataReader>>(
    "zip" to NORMAL_READERS,
    "jar" to NORMAL_READERS,
    "litemod" to arrayOf(
        LiteModMetadataReader
    )
)
