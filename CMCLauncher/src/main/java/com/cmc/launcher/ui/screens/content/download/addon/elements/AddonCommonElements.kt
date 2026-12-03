package com.cmc.launcher.ui.screens.content.download.addon.elements

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cmc.launcher.R
import com.cmc.launcher.game.download.addon.platform.Platform
import com.cmc.launcher.game.download.addon.platform.PlatformClasses
import com.cmc.launcher.game.download.addon.platform.mcim.mapMCIMMirrorUrls
import com.cmc.launcher.game.download.modpack.platform.PackPlatform
import com.cmc.launcher.ui.components.ShimmerBox
import com.cmc.launcher.utils.logging.Logger

private const val TAG = "AddonCommonElements"

@Composable
fun InstalledModBadge(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.tertiary,
    checkColor: Color = MaterialTheme.colorScheme.onTertiary,
    size: Dp = 14.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            modifier = Modifier.size(size * 0.7f),
            painter = painterResource(R.drawable.ic_check),
            contentDescription = null,
            tint = checkColor
        )
    }
}

@Composable
fun PlatformIdentifier(
    modifier: Modifier = Modifier,
    platform: Platform,
    iconSize: Dp = 12.dp,
    color: Color = platform.getBrandColor(),
    contentColor: Color = platform.getBrandContentColor(),
    shape: Shape = MaterialTheme.shapes.large,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
) {
    BasicIdentifier(
        painter = painterResource(platform.getDrawable()),
        text = platform.displayName,
        modifier = modifier,
        iconSize = iconSize,
        color = color,
        contentColor = contentColor,
        shape = shape,
        textStyle = textStyle,
    )
}

fun Platform.getDrawable() = when (this) {
    Platform.CURSEFORGE -> R.drawable.img_platform_curseforge
    Platform.MODRINTH -> R.drawable.img_platform_modrinth
}

fun Platform.getBrandColor(): Color = when (this) {
    Platform.CURSEFORGE -> Color(0xFFF16436)
    Platform.MODRINTH -> Color(0xFF1BD96A)
}

fun Platform.getBrandContentColor(): Color = when (this) {
    Platform.CURSEFORGE -> Color.White
    Platform.MODRINTH -> Color(0xFF072314)
}

@Composable
fun ClassesIdentifier(
    classes: PlatformClasses,
    modifier: Modifier = Modifier,
    iconSize: Dp = 12.dp,
    color: Color = MaterialTheme.colorScheme.tertiary,
    contentColor: Color = MaterialTheme.colorScheme.onTertiary,
    shape: Shape = MaterialTheme.shapes.large,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
) {
    BasicIdentifier(
        painter = painterResource(classes.getDrawable()),
        text = stringResource(classes.getText()),
        modifier = modifier,
        iconSize = iconSize,
        color = color,
        contentColor = contentColor,
        shape = shape,
        textStyle = textStyle,
    )
}

private fun PlatformClasses.getDrawable() = when (this) {
    PlatformClasses.MOD -> R.drawable.ic_extension_outlined
    PlatformClasses.MOD_PACK -> R.drawable.ic_package_2_outlined
    PlatformClasses.RESOURCE_PACK -> R.drawable.ic_format_paint_outlined
    PlatformClasses.SAVES -> R.drawable.ic_public
    PlatformClasses.SHADERS -> R.drawable.ic_lightbulb
}

private fun PlatformClasses.getText() = when (this) {
    PlatformClasses.MOD -> R.string.download_category_mod
    PlatformClasses.MOD_PACK -> R.string.download_category_modpack
    PlatformClasses.RESOURCE_PACK -> R.string.download_category_resource_pack
    PlatformClasses.SAVES -> R.string.download_category_saves
    PlatformClasses.SHADERS -> R.string.download_category_shaders
}

@Composable
private fun BasicIdentifier(
    painter: Painter,
    text: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 12.dp,
    color: Color = MaterialTheme.colorScheme.tertiary,
    contentColor: Color = MaterialTheme.colorScheme.onTertiary,
    shape: Shape = MaterialTheme.shapes.large,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
) {
    Surface(
        modifier = modifier,
        color = color,
        contentColor = contentColor,
        shape = shape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                modifier = Modifier.size(iconSize),
                painter = painter,
                contentDescription = text
            )
            Text(
                text = text,
                style = textStyle
            )
        }
    }
}

@Composable
fun AddonIcon(
    modifier: Modifier = Modifier,
    size: Dp,
    iconUrl: String? = null,
    colorFilter: ColorFilter? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val pxSize = with(density) { size.roundToPx() }

    // 使用和下载文件一致的镜像映射策略生成候选 URL 列表
    val candidates = remember(iconUrl) {
        iconUrl?.takeIf { it.isNotBlank() }?.let { it.mapMCIMMirrorUrls() }.orEmpty()
    }
    // 记录当前正在尝试的候选 URL 索引，失败后自动切换下一个
    var currentIndex by remember(candidates) { mutableIntStateOf(0) }
    val currentUrl = candidates.getOrNull(currentIndex).takeIf { !it.isNullOrBlank() }

    val imageRequest = remember(currentUrl, pxSize) {
        currentUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(pxSize)
                .listener(
                    onError = { _, result -> Logger.warning(TAG, "Coil: error = ${result.throwable}") }
                )
                .crossfade(false)
                .build()
        }
    }

    LaunchedEffect(imageRequest) {
        imageRequest?.let { context.imageLoader.enqueue(it) }
    }

    val painter = rememberAsyncImagePainter(
        model = imageRequest,
        placeholder = null,
        error = painterResource(R.drawable.ic_unknown_icon)
    )

    val state by painter.state.collectAsStateWithLifecycle()

    // 当前候选加载失败时自动切换到下一个候选 URL
    LaunchedEffect(state, currentIndex, candidates) {
        if (state is AsyncImagePainter.State.Error && currentIndex < candidates.lastIndex) {
            currentIndex++
        }
    }

    val sizeModifier = modifier.size(size)

    when (state) {
        AsyncImagePainter.State.Empty -> {
            Box(modifier = sizeModifier)
        }
        is AsyncImagePainter.State.Loading -> {
            ShimmerBox(
                modifier = sizeModifier
            )
        }
        is AsyncImagePainter.State.Error,
        is AsyncImagePainter.State.Success -> {
            Image(
                painter = painter,
                contentDescription = null,
                alignment = Alignment.Center,
                contentScale = ContentScale.Fit,
                modifier = sizeModifier,
                colorFilter = colorFilter
            )
        }
    }
}

@Composable
fun PackIdentifier(
    modifier: Modifier = Modifier,
    platform: PackPlatform,
    iconSize: Dp = 12.dp,
    color: Color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.1f),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    shape: Shape = MaterialTheme.shapes.large,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
) {
    Surface(
        modifier = modifier,
        color = color,
        contentColor = contentColor,
        shape = shape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Image(
                modifier = Modifier.size(iconSize),
                painter = platform.getIcon(),
                contentDescription = platform.getText()
            )
            Text(
                text = platform.getText(),
                style = textStyle
            )
        }
    }
}