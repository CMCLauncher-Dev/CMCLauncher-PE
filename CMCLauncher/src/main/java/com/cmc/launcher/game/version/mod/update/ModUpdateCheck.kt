package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.game.addons.modloader.ModLoader
import com.cmc.launcher.game.download.addon.platform.FINGERPRINT_BATCH_SIZE
import com.cmc.launcher.game.download.addon.platform.Platform
import com.cmc.launcher.game.download.addon.platform.PlatformVersion
import com.cmc.launcher.game.download.addon.platform.curseforge.models.CurseForgeFile
import com.cmc.launcher.game.download.addon.platform.curseforge.models.CurseForgeModLoader
import com.cmc.launcher.game.download.addon.platform.curseforge.models.getSHA1
import com.cmc.launcher.game.download.addon.platform.getCFFilesByFingerprints
import com.cmc.launcher.game.download.addon.platform.getModrinthVersBySha1
import com.cmc.launcher.game.download.addon.platform.getVersions
import com.cmc.launcher.game.download.addon.platform.modrinth.models.ModrinthVersion
import com.cmc.launcher.game.version.mod.PreparedModFingerprints
import com.cmc.launcher.game.version.mod.ModProject
import com.cmc.launcher.game.version.mod.RemoteMod
import com.cmc.launcher.game.version.mod.prepareModFingerprints
import com.cmc.launcher.game.version.mod.completeModFingerprints
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.string.parseInstantOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ModUpdateCheck"

data class ModUpdateCheckResult(
    val updates: Map<String, ModManifest>,
    val unrecognized: Int,
    val incomplete: Boolean,
)

private data class LocalCandidate(val mod: RemoteMod, val fingerprints: PreparedModFingerprints)
private data class ProjectKey(val platform: Platform, val id: String)

suspend fun checkModUpdates(
    mods: List<RemoteMod>,
    minecraft: String,
    loader: ModLoader,
): ModUpdateCheckResult = withContext(Dispatchers.IO) {
    require(loader.isLoader && minecraft.isNotBlank())

    val incomplete = AtomicBoolean(false)
    val workers = Semaphore(4)
    suspend fun <T> attempt(block: suspend () -> T): T? = workers.withPermit {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            incomplete.set(true)
            Logger.warning(TAG, "Could not complete a mod update lookup", e)
            null
        }
    }

    val files = mods.filter { it.localMod.checkRemote }.distinctBy { it.localMod.file.absolutePath }
    val localCandidates = coroutineScope {
        files.map { mod ->
            async { attempt { LocalCandidate(mod, prepareModFingerprints(mod.localMod.file)) } }
        }.awaitAll().filterNotNull()
    }
    val hashes = localCandidates.map { it.fingerprints.sha1 }.distinct()
    val modrinth = coroutineScope {
        hashes.chunked(FINGERPRINT_BATCH_SIZE).map { batch ->
            async { attempt { getModrinthVersBySha1(batch) }.orEmpty() }
        }.awaitAll().flatMap { it.entries }.associate { it.key to it.value }
    }
    val curseForgeCandidates = localCandidates.filter { local ->
        !local.fingerprints.sha1.equals(modrinth[local.fingerprints.sha1]?.updateArtifactSha1(), true)
    }
    val fallbackFingerprints = coroutineScope {
        curseForgeCandidates.map { local ->
            async {
                attempt {
                    local to completeModFingerprints(local.mod.localMod.file, local.fingerprints).murmur2
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }
    val fingerprints = fallbackFingerprints.values.distinct()
    val curseforge = coroutineScope {
        fingerprints.chunked(FINGERPRINT_BATCH_SIZE).map { batch ->
            async { attempt { getCFFilesByFingerprints(batch) }.orEmpty() }
        }.awaitAll().flatMap { it.entries }.associate { it.key to it.value }
    }
    val matched = localCandidates.mapNotNull { local ->
        val sha1 = local.fingerprints.sha1
        val mr = modrinth[sha1]?.takeIf { sha1.equals(it.updateArtifactSha1(), true) }
        val cf = fallbackFingerprints[local]?.let(curseforge::get)?.takeIf { sha1.equals(it.getSHA1(), true) }
        val installed = mr ?: cf ?: return@mapNotNull null
        local to installed
    }.groupBy { (_, installed) ->
        ProjectKey(installed.platform(), installed.platformProjectId())
    }

    val updates = coroutineScope {
        matched.map { (key, group) ->
            async {
                attempt {
                    val versions = getVersions(key.id, key.platform)
                    group.mapNotNull { (local, installed) ->
                        val newVersion = findCompatibleUpdate(versions, installed, minecraft, loader, local.fingerprints.sha1)
                            ?: return@mapNotNull null
                        val localMod = local.mod.localMod
                        val remoteProject = local.mod.projectInfo?.takeIf { it.id == key.id && it.platform == key.platform }
                        val data = ModData(
                            file = localMod.file,
                            project = remoteProject ?: ModProject(
                                id = key.id,
                                platform = key.platform,
                                title = localMod.name.ifBlank { localMod.file.name },
                                slug = "",
                            ),
                            mcMod = local.mod.mcMod.takeIf { remoteProject != null },
                            currentVersion = installed.platformVersion(),
                            installedSha1 = local.fingerprints.sha1,
                        )
                        localMod.file.absolutePath to ModManifest(data, newVersion)
                    }
                }.orEmpty()
            }
        }.awaitAll().flatten().toMap()
    }
    ModUpdateCheckResult(updates, mods.size - matched.values.sumOf { it.size }, incomplete.get())
}

private suspend fun findCompatibleUpdate(
    versions: List<PlatformVersion>,
    installed: PlatformVersion,
    minecraft: String,
    loader: ModLoader,
    installedSha1: String,
): PlatformVersion? {
    val installedDate = installed.metadataDate() ?: return null
    val installedChannel = when (installed) {
        is ModrinthVersion -> installed.versionType
        is CurseForgeFile -> installed.releaseType
        else -> return null
    }
    return versions.asSequence().mapNotNull { version ->
        val date = version.metadataDate() ?: return@mapNotNull null
        val (gameVersions, loaders, channel) = when (version) {
            is ModrinthVersion -> Triple(
                version.gameVersions,
                version.platformLoaders().map { it.getDisplayName() },
                version.versionType,
            )
            is CurseForgeFile -> Triple(
                version.gameVersions,
                CurseForgeModLoader.entries.map { it.getDisplayName() }.filter { it in version.gameVersions },
                version.releaseType,
            )
            else -> return@mapNotNull null
        }
        if (
            version.platform() == installed.platform() &&
            version.platformProjectId() == installed.platformProjectId() &&
            version.platformId() != installed.platformId() &&
            isCompatibleModUpdate(minecraft, loader.displayName, gameVersions, loaders, date, installedDate) &&
            channel.curseforgeCode <= installedChannel.curseforgeCode
        ) date to version else null
    }.sortedByDescending { it.first }.map { it.second }.firstOrNull { version ->
        (version !is ModrinthVersion || version.updateArtifactSha1() != null) &&
            version.initFile(installed.platformProjectId()) &&
            version.platformSha1()?.let { it.isModUpdateHash() && !it.equals(installedSha1, true) } == true &&
            version.platformFileName().isModUpdateFileName() &&
            version.platformDownloadUrl().startsWith("https://", ignoreCase = true) &&
            minecraft in version.platformGameVersion() &&
            version.platformLoaders().any { it.getDisplayName().equals(loader.displayName, true) }
    }
}

private fun PlatformVersion.metadataDate(): Instant? = when (this) {
    is ModrinthVersion -> parseInstantOrNull(datePublished)
    is CurseForgeFile -> parseInstantOrNull(fileDate)
    else -> null
}

private fun ModrinthVersion.updateArtifactSha1(): String? =
    (files.singleOrNull() ?: files.singleOrNull { it.primary })?.hashes?.sha1
