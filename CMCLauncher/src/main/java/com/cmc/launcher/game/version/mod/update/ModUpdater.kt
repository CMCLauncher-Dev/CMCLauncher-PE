package com.cmc.launcher.game.version.mod.update

import com.cmc.launcher.R
import com.cmc.launcher.coroutine.TaskFlowExecutor
import com.cmc.launcher.coroutine.addTask
import com.cmc.launcher.coroutine.buildPhase
import com.cmc.launcher.game.download.addon.platform.mcim.mapMCIMMirrorUrls
import com.cmc.launcher.game.version.download.DownloadTask
import com.cmc.launcher.game.version.download.runBatchDownloads
import com.cmc.launcher.game.version.mod.isDisabled
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.androidText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.file.Files

class ModUpdater(
    private val manifests: List<ModManifest>,
    private val modsDir: File,
    scope: CoroutineScope,
) {
    private val executor = TaskFlowExecutor(scope)
    val tasksFlow = executor.tasksFlow

    fun update(
        onUpdated: () -> Unit,
        onCancelled: () -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        executor.addPhase(buildPhase {
            addTask(
                id = "ModUpdater.Install",
                title = androidText(R.string.mods_update_task_download),
                icon = R.drawable.ic_update,
                dispatcher = Dispatchers.IO,
            ) { task ->
                val staging = Files.createTempDirectory(modsDir.toPath(), ".cmc-mod-update-").toFile()
                try {
                    val targets = mutableSetOf<Pair<String, Boolean>>()
                    val downloads = manifests.mapIndexed { index, manifest ->
                        val new = manifest.new
                        val newName = new.platformFileName()
                        val hash = requireNotNull(new.platformSha1())
                        require(newName.isModUpdateFileName() && hash.isModUpdateHash())
                        val disabled = manifest.data.file.isDisabled()
                        check(targets.add(newName to disabled)) { "Conflicting mod update target: $newName" }
                        val staged = File(staging, "$index.download")
                        DownloadTask(
                            urls = new.platformDownloadUrl().mapMCIMMirrorUrls(),
                            verifyIntegrity = true,
                            targetFile = staged,
                            sha1 = hash,
                            size = new.platformFileSize(),
                        )
                    }
                    task.runBatchDownloads(
                        tasks = downloads,
                        maxConnections = AllSettings.downloadConnections.state,
                        onSnapshot = { task.updateSpeed(it.speedBytesPerSec) },
                    )
                    task.updateMessage(androidText(R.string.mods_update_task_replace))
                    for ((index, manifest) in manifests.withIndex()) {
                        ensureActive()
                        val download = downloads[index]
                        replaceModFile(
                            modsDir,
                            manifest.data.file,
                            download.targetFile,
                            manifest.new.platformFileName(),
                            manifest.data.installedSha1,
                            requireNotNull(download.sha1),
                        )
                    }
                    task.updateMessage(null)
                } finally {
                    staging.deleteRecursively()
                }
            }
        })
        executor.executePhasesAsync(onComplete = onUpdated, onCancel = onCancelled, onError = onError)
    }

    fun cancel() = executor.cancel()
}
