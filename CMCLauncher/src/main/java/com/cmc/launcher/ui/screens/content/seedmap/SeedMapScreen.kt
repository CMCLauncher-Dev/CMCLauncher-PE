package com.cmc.launcher.ui.screens.content.seedmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cmc.launcher.R
import com.cmc.launcher.game.seedmap.SeedMap
import com.cmc.launcher.game.seedmap.SeedMapDimension
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.components.SimpleListDialog
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcChip
import com.cmc.launcher.ui.kit.CmcListAction
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.CmcRow
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.Alpha
import com.cmc.launcher.ui.theme.Radius
import com.cmc.launcher.ui.theme.contentMaxWidth
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.utils.copyText

private enum class SeedPicker { Version, Dimension, Structure }

@Composable
fun SeedMapScreen(
    screenKey: NormalNavKey.SeedMap,
    currentKey: TitledNavKey?
) {
    val viewModel: SeedMapViewModel = viewModel(key = "seed_map")
    val seed by viewModel.seed.collectAsStateWithLifecycle()
    val version by viewModel.version.collectAsStateWithLifecycle()
    val dimension by viewModel.dimension.collectAsStateWithLifecycle()
    val structure by viewModel.structure.collectAsStateWithLifecycle()
    val scale by viewModel.scale.collectAsStateWithLifecycle()
    val center by viewModel.center.collectAsStateWithLifecycle()
    val render by viewModel.render.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val biome by viewModel.inspectedBiome.collectAsStateWithLifecycle()
    val inspected by viewModel.inspectedStructure.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picker by rememberSaveable { mutableStateOf<SeedPicker?>(null) }

    BaseScreen(screenKey = screenKey, currentKey = currentKey) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = contentMaxWidth()).fillMaxWidth(),
                contentPadding = PaddingValues(Space.screenH),
                verticalArrangement = Arrangement.spacedBy(Space.sm)
            ) {
                item {
                    CmcPanel {
                        CmcTextField(
                            value = seed,
                            onValueChange = viewModel::editSeed,
                            placeholder = stringResource(R.string.pe_seedmap_seed_hint)
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = Space.sm),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)
                        ) {
                            CmcButton(
                                text = stringResource(R.string.pe_seedmap_generate),
                                onClick = viewModel::requestRender,
                                modifier = Modifier.weight(1f)
                            )
                            CmcButton(
                                text = stringResource(R.string.pe_seedmap_reset_center),
                                filled = false,
                                onClick = viewModel::resetCenter
                            )
                        }
                        val currentError = error
                        if (currentError != null) {
                            Text(
                                text = when (currentError) {
                                    SeedMapError.EmptySeed -> stringResource(R.string.pe_seedmap_error_seed)
                                    SeedMapError.Unavailable -> stringResource(R.string.pe_seedmap_error_unavailable)
                                    SeedMapError.RenderFailed -> stringResource(R.string.pe_seedmap_error_render)
                                },
                                modifier = Modifier.padding(top = Space.sm),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                item {
                    CmcPanel {
                        CmcListAction(
                            title = stringResource(R.string.pe_seedmap_version),
                            iconRes = R.drawable.ic_dashboard_outlined,
                            summary = SeedMap.versions[version],
                            endIconRes = R.drawable.ic_arrow_right_rounded,
                            onClick = { picker = SeedPicker.Version }
                        )
                        CmcListAction(
                            title = stringResource(R.string.pe_seedmap_dimension),
                            iconRes = R.drawable.ic_pinned_outlined,
                            summary = stringResource(dimensionLabel(dimension)),
                            endIconRes = R.drawable.ic_arrow_right_rounded,
                            onClick = { picker = SeedPicker.Dimension }
                        )
                        CmcListAction(
                            title = stringResource(R.string.pe_seedmap_structure),
                            iconRes = R.drawable.ic_document_search_filled,
                            summary = SeedMap.structureLabel(structure)
                                .ifEmpty { stringResource(R.string.pe_seedmap_hide_structures) },
                            endIconRes = R.drawable.ic_arrow_right_rounded,
                            onClick = { picker = SeedPicker.Structure }
                        )
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_zoom_in),
                            selected = false,
                            onClick = viewModel::zoomIn
                        )
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_zoom_out),
                            selected = false,
                            onClick = viewModel::zoomOut
                        )
                        Text(
                            text = stringResource(R.string.pe_seedmap_scale, scale),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    SeedMapCanvas(
                        render = render,
                        version = version,
                        onPan = viewModel::pan,
                        onInspect = viewModel::inspect
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_pan_west),
                            selected = false,
                            onClick = { viewModel.pan(0.5f, 0f) }
                        )
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_pan_east),
                            selected = false,
                            onClick = { viewModel.pan(-0.5f, 0f) }
                        )
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_pan_north),
                            selected = false,
                            onClick = { viewModel.pan(0f, 0.5f) }
                        )
                        CmcChip(
                            text = stringResource(R.string.pe_seedmap_pan_south),
                            selected = false,
                            onClick = { viewModel.pan(0f, -0.5f) }
                        )
                    }
                }
                item {
                    SeedMapInfoPanel(
                        center = center,
                        biome = biome,
                        structure = inspected,
                        dimension = dimension,
                        onCopy = { copyText(null, it, context) }
                    )
                }
                item {
                    SeedMapStructureList(
                        structures = render?.structures.orEmpty(),
                        dimension = dimension,
                        onCopy = { copyText(null, it, context) }
                    )
                }
                if (loading) {
                    item {
                        CmcPanel {
                            CmcRow(
                                title = stringResource(R.string.pe_seedmap_generating),
                                summary = null
                            )
                        }
                    }
                }
            }
        }
    }

    when (picker) {
        SeedPicker.Version -> SimpleListDialog(
            title = stringResource(R.string.pe_seedmap_version),
            items = SeedMap.versions.indices.toList(),
            onItemSelected = viewModel::selectVersion,
            onDismissRequest = { picker = null },
            current = version,
            itemLayout = { item, isCurrent, onClick ->
                SeedMapChoiceRow(SeedMap.versions[item], isCurrent, onClick)
            }
        )
        SeedPicker.Dimension -> SimpleListDialog(
            title = stringResource(R.string.pe_seedmap_dimension),
            items = SeedMapDimension.entries,
            onItemSelected = viewModel::selectDimension,
            onDismissRequest = { picker = null },
            current = dimension,
            itemLayout = { item, isCurrent, onClick ->
                SeedMapChoiceRow(stringResource(dimensionLabel(item)), isCurrent, onClick)
            }
        )
        SeedPicker.Structure -> SimpleListDialog(
            title = stringResource(R.string.pe_seedmap_structure),
            items = SeedMap.structureOptions(version, dimension),
            onItemSelected = viewModel::selectStructure,
            onDismissRequest = { picker = null },
            current = structure,
            itemLayout = { item, isCurrent, onClick ->
                SeedMapChoiceRow(
                    SeedMap.structureLabel(item).ifEmpty {
                        stringResource(R.string.pe_seedmap_hide_structures)
                    },
                    isCurrent,
                    onClick
                )
            }
        )
        null -> Unit
    }
}

@Composable
private fun SeedMapChoiceRow(
    text: String,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(Radius.small)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xxs)
            .clip(shape)
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = Alpha.soft)
                else androidx.compose.ui.graphics.Color.Transparent
            )
            .clickable(onClick = onClick)
    ) {
        CmcRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm),
            title = text,
            titleColor = if (isCurrent) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun dimensionLabel(dimension: SeedMapDimension): Int = when (dimension) {
    SeedMapDimension.OVERWORLD -> R.string.pe_seedmap_overworld
    SeedMapDimension.NETHER -> R.string.pe_seedmap_nether
    SeedMapDimension.END -> R.string.pe_seedmap_end
}