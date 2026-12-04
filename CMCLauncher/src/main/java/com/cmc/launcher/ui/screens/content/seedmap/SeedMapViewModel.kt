package com.cmc.launcher.ui.screens.content.seedmap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cmc.launcher.game.seedmap.SeedMap
import com.cmc.launcher.game.seedmap.SeedMapDimension
import com.cmc.launcher.game.seedmap.SeedMapPoint
import com.cmc.launcher.game.seedmap.SeedMapRender
import com.cmc.launcher.game.seedmap.SeedMapStructure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SeedMapError { EmptySeed, Unavailable, RenderFailed }

internal class SeedMapViewModel : ViewModel() {

    private val _seed = MutableStateFlow("")
    val seed = _seed.asStateFlow()

    private val _version = MutableStateFlow(SeedMap.versions.lastIndex)
    val version = _version.asStateFlow()

    private val _dimension = MutableStateFlow(SeedMapDimension.OVERWORLD)
    val dimension = _dimension.asStateFlow()

    private val _structure = MutableStateFlow(SeedMap.ALL_STRUCTURES)
    val structure = _structure.asStateFlow()

    private val _scale = MutableStateFlow(SeedMap.DEFAULT_SCALE)
    val scale = _scale.asStateFlow()

    private val _center = MutableStateFlow(SeedMapPoint(0, 0))
    val center = _center.asStateFlow()

    private val _render = MutableStateFlow<SeedMapRender?>(null)
    val render = _render.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()

    private val _error = MutableStateFlow<SeedMapError?>(null)
    val error = _error.asStateFlow()

    private val _inspectedBiome = MutableStateFlow<String?>(null)
    val inspectedBiome = _inspectedBiome.asStateFlow()

    private val _inspectedStructure = MutableStateFlow<SeedMapStructure?>(null)
    val inspectedStructure = _inspectedStructure.asStateFlow()

    private var renderJob: Job? = null
    private var pendingCenter: SeedMapPoint? = null

    fun editSeed(value: String) {
        _seed.value = value
    }

    fun selectVersion(index: Int) {
        if (index == _version.value || index !in SeedMap.versions.indices) return
        _version.value = index
        if (!SeedMap.supportsStructure(index, _structure.value, _dimension.value)) {
            _structure.value = SeedMap.ALL_STRUCTURES
        }
        requestRender()
    }

    fun selectDimension(value: SeedMapDimension) {
        if (value == _dimension.value) return
        _dimension.value = value
        if (!SeedMap.supportsStructure(_version.value, _structure.value, value)) {
            _structure.value = SeedMap.ALL_STRUCTURES
        }
        requestRender()
    }

    fun selectStructure(index: Int) {
        if (index == _structure.value) return
        if (!SeedMap.supportsStructure(_version.value, index, _dimension.value)) return
        _structure.value = index
        requestRender()
    }

    fun zoomIn() {
        val next = SeedMap.nextScale(_scale.value)
        if (next == _scale.value) return
        _scale.value = next
        requestRender()
    }

    fun zoomOut() {
        val previous = SeedMap.previousScale(_scale.value)
        if (previous == _scale.value) return
        _scale.value = previous
        requestRender()
    }

    fun zoomAround(anchorX: Float, anchorY: Float, zoomIn: Boolean) {
        val target = if (zoomIn) SeedMap.nextScale(_scale.value)
        else SeedMap.previousScale(_scale.value)
        if (target == _scale.value) return
        val currentScale = _scale.value
        val currentCenter = _center.value
        val span = SeedMap.SIZE
        val delta = currentScale - target
        _center.value = SeedMapPoint(
            currentCenter.x + ((anchorX - 0.5f) * span * delta).toInt(),
            currentCenter.z + ((anchorY - 0.5f) * span * delta).toInt()
        )
        _scale.value = target
        requestRender()
    }

    fun pan(fractionX: Float, fractionY: Float) {
        if (fractionX == 0f && fractionY == 0f) return
        val current = _center.value
        val span = _scale.value * SeedMap.SIZE
        _center.value = SeedMapPoint(
            current.x - (fractionX * span).toInt(),
            current.z - (fractionY * span).toInt()
        )
        requestRender()
    }

    fun panByBlocks(blocksX: Int, blocksZ: Int) {
        val current = _center.value
        _center.value = SeedMapPoint(current.x - blocksX, current.z - blocksZ)
        requestRender()
    }

    fun resetCenter() {
        _center.value = SeedMapPoint(0, 0)
        requestRender()
    }

    fun setCenter(x: Int, z: Int) {
        _center.value = SeedMapPoint(x, z)
        requestRender()
    }

    fun inspect(structure: SeedMapStructure?, biome: String) {
        _inspectedStructure.value = structure
        _inspectedBiome.value = biome
    }

    fun dismissError() {
        _error.value = null
    }

    fun requestRender() {
        val seed = SeedMap.parseSeed(_seed.value)
        if (seed == null) {
            _error.value = SeedMapError.EmptySeed
            _render.value = null
            return
        }
        if (!SeedMap.canUse()) {
            _error.value = SeedMapError.Unavailable
            _render.value = null
            return
        }
        pendingCenter = _center.value
        if (renderJob?.isActive == true) return
        renderJob = viewModelScope.launch {
            while (true) {
                val seedValue = SeedMap.parseSeed(_seed.value) ?: break
                val center = pendingCenter ?: break
                pendingCenter = null
                val version = _version.value
                val dimension = _dimension.value
                val structure = _structure.value
                val scale = _scale.value
                _loading.value = true
                val result = withContext(Dispatchers.Default) {
                    SeedMap.render(
                        seed = seedValue,
                        version = version,
                        structureIndex = structure,
                        center = center,
                        scale = scale,
                        dimension = dimension
                    )
                }
                _loading.value = false
                if (result == null) {
                    _error.value = SeedMapError.RenderFailed
                    _render.value = null
                } else {
                    _error.value = null
                    _render.value = result
                    if (result.center != center) {
                        _center.value = result.center
                    }
                }
            }
        }
    }
}