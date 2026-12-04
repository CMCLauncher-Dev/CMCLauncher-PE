package com.cmc.launcher.ui.screens.content.seedmap

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cmc.launcher.R
import com.cmc.launcher.game.seedmap.SeedMap
import com.cmc.launcher.game.seedmap.SeedMapDimension
import com.cmc.launcher.game.seedmap.SeedMapPoint
import com.cmc.launcher.game.seedmap.SeedMapRender
import com.cmc.launcher.game.seedmap.SeedMapStructure
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.hairlineColor
import com.cmc.launcher.ui.theme.Alpha
import com.cmc.launcher.ui.theme.Radius
import com.cmc.launcher.ui.theme.Size
import com.cmc.launcher.ui.theme.Space
import kotlin.math.abs

@Composable
internal fun SeedMapCanvas(
    render: SeedMapRender?,
    version: Int,
    onPan: (fractionX: Float, fractionY: Float) -> Unit,
    onInspect: (structure: SeedMapStructure?, biome: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val bitmap = remember(render) { render?.let { toBitmap(it) } }
    var dragAccumulator by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(Radius.medium))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(Size.stroke, hairlineColor(), RoundedCornerShape(Radius.medium))
            .onSizeChanged { canvasSize = it }
            .pointerInput(render, canvasSize) {
                detectDragGestures(
                    onDragStart = { dragAccumulator = Offset.Zero },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragAccumulator += dragAmount
                    },
                    onDragEnd = {
                        if (canvasSize.width > 0 && canvasSize.height > 0) {
                            val stepX = dragAccumulator.x / canvasSize.width
                            val stepY = dragAccumulator.y / canvasSize.height
                            if (abs(stepX) > 0.01f || abs(stepY) > 0.01f) {
                                onPan(stepX, stepY)
                            }
                        }
                        dragAccumulator = Offset.Zero
                    }
                )
            }
            .pointerInput(render, canvasSize) {
                detectTapGestures { offset ->
                    val current = render ?: return@detectTapGestures
                    if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectTapGestures
                    val column = (offset.x / canvasSize.width * current.rasterWidth).toInt()
                    val row = (offset.y / canvasSize.height * current.rasterHeight).toInt()
                    onInspect(
                        current.structureNear(column, row),
                        SeedMap.biomeName(version, current.biomeIdAt(column, row))
                    )
                }
            }
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = dragAccumulator.x
                        translationY = dragAccumulator.y
                    }
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.pe_seedmap_generating),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(14.dp)
                .border(Size.strokeBold, MaterialTheme.colorScheme.onSurface.copy(alpha = Alpha.strong))
        )
    }
}

@Composable
internal fun SeedMapInfoPanel(
    center: SeedMapPoint,
    biome: String?,
    structure: SeedMapStructure?,
    dimension: SeedMapDimension,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CmcPanel(modifier = modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.pe_seedmap_center),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "X ${center.x}  Z ${center.z}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            CmcButton(
                text = stringResource(R.string.pe_seedmap_copy_tp),
                filled = false,
                onClick = { onCopy(SeedMap.positionCommand(center, dimension)) }
            )
        }
        if (!biome.isNullOrEmpty()) {
            Text(
                text = biome,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (structure != null) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = SeedMap.structureLabel(structure.type),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "X ${structure.x}  Z ${structure.z}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                CmcButton(
                    text = stringResource(R.string.pe_seedmap_copy_tp),
                    filled = false,
                    onClick = { onCopy(SeedMap.teleportCommand(structure, dimension)) }
                )
            }
        }
    }
}

@Composable
internal fun SeedMapStructureList(
    structures: List<SeedMapStructure>,
    dimension: SeedMapDimension,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (structures.isEmpty()) return
    CmcPanel(modifier = modifier) {
        Text(
            text = stringResource(R.string.pe_seedmap_structures_in_view),
            style = MaterialTheme.typography.labelLarge
        )
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
            verticalArrangement = Arrangement.spacedBy(Space.xxs)
        ) {
            structures.take(24).forEach { structure ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onCopy(SeedMap.teleportCommand(structure, dimension)) },
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = SeedMap.structureLabel(structure.type),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "${structure.x}, ${structure.z}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun toBitmap(render: SeedMapRender): ImageBitmap {
    val image = Bitmap.createBitmap(
        render.rasterWidth,
        render.rasterHeight,
        Bitmap.Config.ARGB_8888
    )
    image.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(render.pixels))
    return image.asImageBitmap()
}