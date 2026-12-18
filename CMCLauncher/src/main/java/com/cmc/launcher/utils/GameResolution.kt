package com.cmc.launcher.utils

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.setting.enums.ResolutionRule
import kotlin.math.roundToInt

/** 自定义分辨率的最小缩放比例 / Minimum scale for custom resolution */
private const val CUSTOM_RESOLUTION_MIN_SCALE = 0.2f
/** 自定义分辨率的最大缩放比例 / Maximum scale for custom resolution */
private const val CUSTOM_RESOLUTION_MAX_SCALE = 3f

/**
 * 计算某一屏幕边长的自定义分辨率可取值范围。
 * 下限按最小缩放比例并取显示友好值，上限按最大缩放比例，
 * 且保证上限不小于下限。
 *
 * Compute the allowed range of a custom resolution for a given screen side.
 * The lower bound uses the minimum scale and a display-friendly value,
 * the upper bound uses the maximum scale, ensuring the upper bound is not smaller than the lower bound.
 */
fun customResolutionRange(screenSide: Int): IntRange {
    val min = getDisplayFriendlyRes(
        (screenSide * CUSTOM_RESOLUTION_MIN_SCALE).roundToInt().coerceAtLeast(2),
        1f
    ).coerceAtLeast(2)
    val max = (screenSide * CUSTOM_RESOLUTION_MAX_SCALE).roundToInt()
    return min..max.coerceAtLeast(min)
}

/**
 * 游戏显示布局，描述渲染尺寸、显示尺寸以及显示区域相对屏幕的偏移。
 *
 * Game display layout describing the render size, display size,
 * and the offset of the display area relative to the screen.
 */
data class GameDisplayLayout(
    /** 实际渲染尺寸 / Actual render size */
    val renderSize: IntSize,
    /** 在屏幕上显示的尺寸 / Size as displayed on screen */
    val displaySize: IntSize,
    /** 显示区域相对屏幕左上角的偏移 / Offset of the display area from the screen's top-left corner */
    val offset: IntOffset
) {
    private val hasDisplay = displaySize.width > 0 && displaySize.height > 0
    private val scaleX = if (hasDisplay) renderSize.width / displaySize.width.toFloat() else 0f
    private val scaleY = if (hasDisplay) renderSize.height / displaySize.height.toFloat() else 0f

    /**
     * 将屏幕坐标映射为游戏渲染坐标。
     * 先减去显示区域偏移，再按渲染/显示尺寸比例缩放。
     *
     * Map a screen coordinate to a game render coordinate.
     * First subtract the display area offset, then scale by the render/display size ratio.
     */
    fun mapToGame(position: Offset): Offset {
        if (!hasDisplay) return Offset.Zero
        return Offset(
            (position.x - offset.x) * scaleX,
            (position.y - offset.y) * scaleY
        )
    }
}

/**
 * 根据分辨率规则计算游戏渲染尺寸。
 * 自定义模式下对宽高分别做范围约束并取显示友好值；
 * 比例模式下按百分比缩放屏幕尺寸。
 *
 * Compute the game render size based on the resolution rule.
 * In custom mode, width and height are individually range-clamped and made display-friendly;
 * in percentage mode, the screen size is scaled by the percentage.
 */
fun computeGameRenderSize(
    screenSize: IntSize,
    rule: ResolutionRule,
    percentage: Int,
    customWidth: Int,
    customHeight: Int
): IntSize {
    if (screenSize.width <= 0 || screenSize.height <= 0) return IntSize.Zero
    return if (rule == ResolutionRule.CUSTOM) {
        fun fixCustomSide(value: Int, screenSide: Int): Int {
            val sanitized = value.takeIf { it > 0 } ?: screenSide
            return getDisplayFriendlyRes(sanitized.coerceIn(customResolutionRange(screenSide)), 1f)
        }
        IntSize(
            width = fixCustomSide(customWidth, screenSize.width),
            height = fixCustomSide(customHeight, screenSize.height)
        )
    } else {
        val scale = when (rule) {
            ResolutionRule.BALANCED -> cappedRenderScale(screenSize.width, screenSize.height, 900)
            ResolutionRule.PERFORMANCE -> cappedRenderScale(screenSize.width, screenSize.height, 720)
            ResolutionRule.HIGH_FPS -> {
                val shortSide = minOf(screenSize.width, screenSize.height)
                val limit = (shortSide * 0.65f).roundToInt().coerceIn(360, 480)
                cappedRenderScale(screenSize.width, screenSize.height, limit)
            }
            else -> percentage / 100f
        }
        IntSize(
            width = getDisplayFriendlyRes(screenSize.width, scale).coerceAtLeast(2),
            height = getDisplayFriendlyRes(screenSize.height, scale).coerceAtLeast(2)
        )
    }
}

/**
 * 使用当前全局设置计算游戏渲染尺寸。
 *
 * Compute the game render size using the current global settings.
 */
fun computeGameRenderSize(screenSize: IntSize): IntSize = computeGameRenderSize(
    screenSize = screenSize,
    rule = AllSettings.resolutionRule.getValue(),
    percentage = AllSettings.resolutionRatio.getValue(),
    customWidth = AllSettings.customResolutionWidth.getValue(),
    customHeight = AllSettings.customResolutionHeight.getValue()
)

/**
 * 记住（缓存）游戏渲染尺寸，当屏幕尺寸或相关设置变化时重新计算。
 *
 * Remember (cache) the game render size, recomputing when the screen size or related settings change.
 */
@Composable
fun rememberGameRenderSize(screenSize: IntSize): IntSize {
    val rule = AllSettings.resolutionRule.state
    val percentage = AllSettings.resolutionRatio.state
    val customWidth = AllSettings.customResolutionWidth.state
    val customHeight = AllSettings.customResolutionHeight.state
    return remember(screenSize, rule, percentage, customWidth, customHeight) {
        computeGameRenderSize(screenSize, rule, percentage, customWidth, customHeight)
    }
}

@Composable
fun rememberGameDisplayLayout(screenSize: IntSize): GameDisplayLayout {
    val renderSize = rememberGameRenderSize(screenSize)
    val isCustom = AllSettings.resolutionRule.state == ResolutionRule.CUSTOM
    return remember(screenSize, renderSize, isCustom) {
        gameDisplayLayout(screenSize, renderSize, isCustom)
    }
}

internal fun gameDisplayLayout(screenSize: IntSize, renderSize: IntSize, isCustom: Boolean): GameDisplayLayout {
    return if (isCustom) {
        computeGameDisplayLayout(screenSize, renderSize)
    } else {
        GameDisplayLayout(
            renderSize = renderSize,
            displaySize = screenSize,
            offset = IntOffset.Zero
        )
    }
}

/**
 * 计算游戏显示布局：取宽高方向较小的缩放比，使渲染内容等比适配屏幕并居中。
 *
 * Compute the game display layout: take the smaller of the width/height scale factors
 * so the rendered content fits the screen proportionally and is centered.
 */
fun computeGameDisplayLayout(screenSize: IntSize, renderSize: IntSize): GameDisplayLayout {
    if (screenSize.width <= 0 || screenSize.height <= 0 ||
        renderSize.width <= 0 || renderSize.height <= 0
    ) return GameDisplayLayout(renderSize, IntSize.Zero, IntOffset.Zero)

    val scale = minOf(
        screenSize.width / renderSize.width.toFloat(),
        screenSize.height / renderSize.height.toFloat()
    )
    val displaySize = IntSize(
        width = (renderSize.width * scale).roundToInt().coerceIn(1, screenSize.width),
        height = (renderSize.height * scale).roundToInt().coerceIn(1, screenSize.height)
    )
    return GameDisplayLayout(
        renderSize = renderSize,
        displaySize = displaySize,
        offset = IntOffset(
            x = (screenSize.width - displaySize.width) / 2,
            y = (screenSize.height - displaySize.height) / 2
        )
    )
}

/**
 * 获取真实屏幕尺寸（像素）。
 *
 * Get the real screen size in pixels.
 */
fun getRealScreenSize(context: Context): IntSize {
    val metrics = context.resources.displayMetrics
    return IntSize(metrics.widthPixels, metrics.heightPixels)
}

/**
 * 确保自定义分辨率已初始化。
 * 若宽高尚未设置（<=0），则用当前屏幕尺寸作为默认值保存。
 *
 * Ensure the custom resolution is initialized.
 * If width/height are not set (<=0), save the current screen size as the default.
 */
fun ensureCustomResolutionInitialized(context: Context) {
    if (AllSettings.customResolutionWidth.getValue() > 0 &&
        AllSettings.customResolutionHeight.getValue() > 0
    ) return

    val screenSize = getRealScreenSize(context)
    AllSettings.customResolutionWidth.save(screenSize.width)
    AllSettings.customResolutionHeight.save(screenSize.height)
}
