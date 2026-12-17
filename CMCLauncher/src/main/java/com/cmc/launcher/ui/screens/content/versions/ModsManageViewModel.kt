package com.cmc.launcher.ui.screens.content.versions

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionFolders
import com.cmc.launcher.game.version.mod.AllModReader
import com.cmc.launcher.game.version.mod.ModIssueChecker
import com.cmc.launcher.game.version.mod.RemoteMod
import com.cmc.launcher.game.version.mod.isDisabled
import com.cmc.launcher.game.version.mod.isEnabled
import com.cmc.launcher.game.version.mod.update.ModManifest
import com.cmc.launcher.game.version.mod.update.ModUpdater
import com.cmc.launcher.game.version.mod.update.ModUpdateCheckResult
import com.cmc.launcher.game.version.mod.update.checkModUpdates
import com.cmc.launcher.ui.screens.content.elements.SortByEnum
import com.cmc.launcher.ui.screens.content.versions.elements.DeleteAllOperation
import com.cmc.launcher.ui.screens.content.versions.elements.LoadingState
import com.cmc.launcher.ui.screens.content.versions.elements.ModStateFilter
import com.cmc.launcher.ui.screens.content.versions.elements.ModsUpdateOperation
import com.cmc.launcher.ui.screens.content.versions.elements.filterMods
import com.cmc.launcher.utils.file.FolderFileCounter
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.LinkedList
import java.util.Locale

internal class ModsManageViewModel(
    modsDir: File
) : ViewModel() {
    val modReader = AllModReader(modsDir)

    var nameFilter by mutableStateOf("")
        private set
    var stateFilter by mutableStateOf(ModStateFilter.All)
        private set
    var sortByEnum by mutableStateOf(SortByEnum.FileName)
        private set
    var isAscending by mutableStateOf(true)
        private set

    var allMods by mutableStateOf<List<RemoteMod>>(emptyList())
        private set
    var filteredMods by mutableStateOf<List<RemoteMod>?>(null)
        private set

    var enabledCount by mutableIntStateOf(-1)
        private set
    var issuePaths by mutableStateOf<Set<String>>(emptySet())
        private set

    var disabledCount by mutableIntStateOf(-1)
        private set

    val selectedMods = mutableStateListOf<RemoteMod>()

    var canUpdate by mutableStateOf(false)
        private set

    var deleteAllOperation by mutableStateOf<DeleteAllOperation>(DeleteAllOperation.None)

    private val loadQueue = LinkedList<Pair<RemoteMod, Boolean>>()
    private val activeLoads = mutableMapOf<RemoteMod, Job>()
    private val loadSignal = Channel<Unit>(Channel.CONFLATED)

    var modsState by mutableStateOf<LoadingState>(LoadingState.None)

    private var modsCount = FolderFileCounter(modsDir)

    private var job: Job? = null

    fun refresh(
        context: Context? = null,
        checkCount: Boolean = true
    ) {
        job?.cancel()
        loadQueue.clear()
        activeLoads.values.toList().forEach { it.cancel() }
        val reload = viewModelScope.launch(start = CoroutineStart.LAZY) {
            enabledCount = -1
            disabledCount = -1
            modsState = LoadingState.Loading
            selectedMods.clear()
            canUpdate = false

            try {
                if (checkCount) modsCount.checkDir()
                allMods = modReader.readAllForRemote()
                issuePaths = ModIssueChecker.check(allMods.map { it.localMod }).map { it.filePath }.toSet()
                filterMods(context)
            } finally {
                if (isActive) {
                    modsState = LoadingState.None
                    job = null
                }
            }
        }
        job = reload
        reload.start()
    }

    fun checkCountAndRefresh(
        context: Context? = null,
    ) {
        val isUnchecked = modsCount.isUnchecked()
        if (modsCount.checkDir() && !isUnchecked && job == null) {
            refresh(context = context, checkCount = false)
        }
    }
    fun refreshCounter() {
        allMods.also { list ->
            val counts = list.fold(Pair(0, 0)) { (enabled, disabled), mod ->
                when {
                    mod.localMod.file.isEnabled() -> Pair(enabled + 1, disabled)
                    mod.localMod.file.isDisabled() -> Pair(enabled, disabled + 1)
                    else -> Pair(enabled, disabled)
                }
            }
            enabledCount = counts.first
            disabledCount = counts.second
        }
    }

    fun setSelectedEnabled(enabled: Boolean) {
        val targets = selectedMods.toList()
        if (targets.isEmpty()) return
        doInScope {
            withContext(Dispatchers.IO) {
                targets.forEach { mod ->
                    if (enabled) mod.localMod.enable() else mod.localMod.disable()
                }
            }
            withContext(Dispatchers.Main) {
                refreshCounter()
                clearSelected()
            }
        }
    }


    init {
        refresh(checkCount = false)
        startQueueProcessor()
    }

    fun updateFilter(name: String, context: Context? = null) {
        this.nameFilter = name
        filterMods(context)
    }

    fun updateStateFilter(filter: ModStateFilter, context: Context? = null) {
        this.stateFilter = filter
        filterMods(context)
    }

    fun updateSortBy(sortByEnum: SortByEnum, context: Context? = null) {
        this.sortByEnum = sortByEnum
        filterMods(context)
    }

    fun updateSortOrder(context: Context? = null) {
        this.isAscending = !this.isAscending
        filterMods(context)
    }

    val supportedSortByEnums = listOf(
        SortByEnum.FileName, SortByEnum.FileModifiedTime
    )

    private var filterJob: Job? = null

    private fun filterMods(context: Context? = null) {
        filterJob?.cancel()
        filterJob = viewModelScope.launch(Dispatchers.Default) {
            refreshCounter()
            val result = allMods
                .takeIf { it.isNotEmpty() }
                ?.filterMods(nameFilter, stateFilter, context)
                ?.let { mods ->

                    val entries = mods.map { mod ->
                        val file = mod.localMod.file
                        mod to ModsSortKey(
                            name = file.name,
                            lowercaseName = file.name.lowercase(Locale.ROOT),
                            lastModified = file.lastModified()
                        )
                    }
                    entries
                        .sortedWith(compareBy(modsComparator(sortByEnum, isAscending)) { it.second })
                        .map { (mod, _) -> mod }
                }
            if (!isActive) return@launch
            filteredMods = result
        }
    }

    fun selectAllMods() {
        filteredMods?.forEach { mod ->
            if (!selectedMods.contains(mod)) {
                selectedMods.add(mod)
            }
        }
        checkCanUpdate()
    }

    fun clearSelected() {
        filteredMods?.let {
            selectedMods.removeAll(it)
        }
        checkCanUpdate()
    }

    fun checkCanUpdate() {

        canUpdate = selectedMods.any { it.localMod.checkRemote }
    }

    fun doInScope(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
        }
    }

    private fun startQueueProcessor() {
        viewModelScope.launch {
            for (signal in loadSignal) {
                while (activeLoads.size < MAX_CONCURRENT_MOD_LOADS) {
                    val task = loadQueue.firstOrNull { (mod, _) -> mod !in activeLoads } ?: break
                    loadQueue.remove(task)
                    val (mod, loadFromCache) = task
                    val job = launch(start = CoroutineStart.LAZY) {
                        try {
                            mod.load(loadFromCache)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.warning("ModsManageViewModel", "Could not load mod metadata", e)
                        }
                    }
                    activeLoads[mod] = job
                    job.invokeOnCompletion {
                        viewModelScope.launch {
                            if (activeLoads[mod] === job) activeLoads.remove(mod)
                            loadSignal.trySend(Unit)
                        }
                    }
                    job.start()
                }
            }
        }
    }

    fun loadMod(mod: RemoteMod, loadFromCache: Boolean = true) {
        if (modsState == LoadingState.Loading || mod !in allMods) return
        if (loadFromCache) {
            if (mod.isLoaded || mod in activeLoads || loadQueue.any { it.first == mod }) return
            loadQueue.addLast(mod to true)
        } else {
            loadQueue.removeAll { it.first == mod }
            loadQueue.addFirst(mod to false)
        }
        loadSignal.trySend(Unit)
    }

    override fun onCleared() {
        loadQueue.clear()
        activeLoads.clear()
        loadSignal.close()
    }
}

private const val MAX_CONCURRENT_MOD_LOADS = 8

private data class ModsSortKey(

    val name: String,

    val lowercaseName: String,
    val lastModified: Long
)

private fun modsComparator(sortByEnum: SortByEnum, isAscending: Boolean): Comparator<ModsSortKey> {
    val comparator: Comparator<ModsSortKey> = when (sortByEnum) {
        SortByEnum.FileName -> compareBy({ it.lowercaseName }, { it.name })
        SortByEnum.FileModifiedTime -> compareByDescending { it.lastModified }
        else -> error("This sorting method is not supported: $sortByEnum")
    }

    return if (isAscending) comparator else comparator.reversed()
}

internal class ModsUpdaterViewModel(
    private val modsDir: File,
    private val version: Version
) : ViewModel() {
    var modsUpdateOperation by mutableStateOf<ModsUpdateOperation>(ModsUpdateOperation.None)
    var modsUpdater by mutableStateOf<ModUpdater?>(null)
        private set

    var checkingUpdates by mutableStateOf(false)
        private set
    var updateCheckResult by mutableStateOf<ModUpdateCheckResult?>(null)
        private set
    private var checkJob: Job? = null
    private var retainOnRefresh = false

    fun onModListChanged(mods: List<RemoteMod>) {
        if (retainOnRefresh) {
            retainOnRefresh = false
            val existing = mods.mapTo(hashSetOf()) { it.localMod.file.absolutePath }
            updateCheckResult = updateCheckResult?.let { it.copy(updates = it.updates.filterKeys(existing::contains)) }
        } else {
            invalidateCheck()
        }
    }

    private fun invalidateCheck() {
        checkJob?.cancel()
        checkJob = null
        checkingUpdates = false
        updateCheckResult = null
    }

    fun check(mods: List<RemoteMod>) {
        if (checkingUpdates || modsUpdater != null || mods.isEmpty()) return
        val info = version.getVersionInfo() ?: return
        val loader = info.primaryLoader?.loader?.takeIf { it.isLoader }
            ?: info.loaderInfos.firstOrNull { it.loader.isLoader }?.loader
            ?: return
        updateCheckResult = null
        checkingUpdates = true
        checkJob = viewModelScope.launch {
            try {
                updateCheckResult = checkModUpdates(mods, info.minecraftVersion, loader)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateCheckResult = ModUpdateCheckResult(emptyMap(), mods.size, incomplete = true)
            } finally {
                if (isActive) checkingUpdates = false
            }
        }
    }

    fun requestUpdate(manifest: ModManifest) = requestUpdates(listOf(manifest))

    fun requestUpdates(manifests: List<ModManifest>) {
        if (checkingUpdates || modsUpdateOperation != ModsUpdateOperation.None) return
        if (manifests.isEmpty() || !containsUpdates(manifests)) return
        modsUpdateOperation = ModsUpdateOperation.Confirm(manifests)
    }

    private fun containsUpdates(manifests: List<ModManifest>): Boolean =
        manifests.all { updateCheckResult?.updates?.get(it.data.file.absolutePath) == it }

    fun update(
        manifests: List<ModManifest>,
        refreshMods: () -> Unit,
        onStart: () -> Unit,
        onStop: () -> Unit,
    ) {
        if (modsUpdater != null || modsUpdateOperation != ModsUpdateOperation.Confirm(manifests)) return
        if (manifests.isEmpty() || !containsUpdates(manifests)) {
            modsUpdateOperation = ModsUpdateOperation.None
            return
        }
        val updater = ModUpdater(manifests, modsDir, viewModelScope)
        modsUpdater = updater
        modsUpdateOperation = ModsUpdateOperation.Update
        onStart()

        fun finish(operation: ModsUpdateOperation, refresh: Boolean) {
            viewModelScope.launch {
                modsUpdater = null
                modsUpdateOperation = operation
                if (refresh) {
                    if (operation is ModsUpdateOperation.Success) {
                        val paths = manifests.map { it.data.file.absolutePath }
                        updateCheckResult = updateCheckResult?.let { it.copy(updates = it.updates - paths) }
                        retainOnRefresh = true
                    } else {
                        invalidateCheck()
                    }
                    refreshMods()
                }
                onStop()
            }
        }

        updater.update(
            onUpdated = { finish(ModsUpdateOperation.Success(manifests.size), refresh = true) },
            onCancelled = { finish(ModsUpdateOperation.None, refresh = true) },
            onError = { finish(ModsUpdateOperation.Error(it), refresh = true) },
        )
    }

    fun cancel() {
        modsUpdater?.cancel()
    }

    override fun onCleared() {
        checkJob?.cancel()
        cancel()
    }
}

@Composable
internal fun rememberModsManageViewModel(
    version: Version,
    modsDir: File
): ModsManageViewModel {
    return viewModel(
        key = version.toString() + "_" + VersionFolders.MOD.folderName
    ) {
        ModsManageViewModel(modsDir)
    }
}

@Composable
internal fun rememberModsUpdaterViewModel(
    version: Version,
    modsDir: File
): ModsUpdaterViewModel {
    return viewModel(
        key = version.toString() + "_ModsUpdater"
    ) {
        ModsUpdaterViewModel(modsDir = modsDir, version = version)
    }
}

