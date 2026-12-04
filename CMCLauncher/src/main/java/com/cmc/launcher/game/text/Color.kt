package com.cmc.launcher.game.text

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable

// Minecraft 文本颜色标识符（对应聊天/文本中的颜色名称）
// Minecraft text color identifiers (color names used in chat/text)
const val IDENTIFIER_BLACK = "black"
const val IDENTIFIER_DARK_BLUE = "dark_blue"
const val IDENTIFIER_DARK_GREEN = "dark_green"
const val IDENTIFIER_DARK_AQUA = "dark_aqua"
const val IDENTIFIER_DARK_RED = "dark_red"
const val IDENTIFIER_DARK_PURPLE = "dark_purple"
const val IDENTIFIER_GOLD = "gold"
const val IDENTIFIER_GRAY = "gray"
const val IDENTIFIER_DARK_GRAY = "dark_gray"
const val IDENTIFIER_BLUE = "blue"
const val IDENTIFIER_GREEN = "green"
const val IDENTIFIER_AQUA = "aqua"
const val IDENTIFIER_RED = "red"
const val IDENTIFIER_LIGHT_PURPLE = "light_purple"
const val IDENTIFIER_YELLOW = "yellow"
const val IDENTIFIER_WHITE = "white"

/**
 * 文本颜色：包含前景色与背景色。
 *
 * Text color: holds a foreground and a background color.
 */
@Serializable
data class TextColor(
    @Contextual val foreground: Color,
    @Contextual val background: Color
)

// 黑色（前景与背景相同）
// Black (foreground and background are the same)
val COMMON_BLACK = TextColor(Color(0xFF000000), Color(0xFF000000))

// 深蓝色
// Dark blue
val DARK_BLUE = TextColor(foreground = Color(0xFF0000AA), background = Color(0xFF00002A))
// 深绿色
// Dark green
val DARK_GREEN = TextColor(foreground = Color(0xFF00AA00), background = Color(0xFF002A00))
// 深青色
// Dark aqua
val DARK_AQUA = TextColor(foreground = Color(0xFF00AAAA), background = Color(0xFF002A2A))
// 深红色
// Dark red
val DARK_RED = TextColor(foreground = Color(0xFFAA0000), background = Color(0xFF2A0000))
// 深紫色
// Dark purple
val DARK_PURPLE = TextColor(foreground = Color(0xFFAA00AA), background = Color(0xFF2A002A))
// 金色
// Gold
val GOLD = TextColor(foreground = Color(0xFFFFAA00), background = Color(0xFF2A2A00))
// 灰色
// Gray
val GRAY = TextColor(foreground = Color(0xFFAAAAAA), background = Color(0xFF2A2A2A))
// 深灰色
// Dark gray
val DARK_GRAY = TextColor(foreground = Color(0xFF555555), background = Color(0xFF151515))
// 蓝色
// Blue
val BLUE = TextColor(foreground = Color(0xFF5555FF), background = Color(0xFF15153F))
// 绿色
// Green
val GREEN = TextColor(foreground = Color(0xFF55FF55), background = Color(0xFF153F15))
// 青色
// Aqua
val AQUA = TextColor(foreground = Color(0xFF55FFFF), background = Color(0xFF153F3F))
// 红色
// Red
val RED = TextColor(foreground = Color(0xFFFF5555), background = Color(0xFF3F1515))
// 浅紫色
// Light purple
val LIGHT_PURPLE = TextColor(foreground = Color(0xFFFF55FF), background = Color(0xFF3F153F))
// 黄色
// Yellow
val YELLOW = TextColor(foreground = Color(0xFFFFFF55), background = Color(0xFF3F3F15))
// 白色
// White
val WHITE = TextColor(foreground = Color(0xFFFFFFFF), background = Color(0xFF3F3F3F))

/**
 * 根据颜色标识符解析出对应的 [TextColor]；未知标识符返回 null。
 *
 * Resolves a [TextColor] from its identifier; returns null for unknown identifiers.
 */
fun parseColorFromIdentifier(identifier: String): TextColor? {
    return when (identifier.lowercase()) {
        IDENTIFIER_BLACK -> COMMON_BLACK
        IDENTIFIER_DARK_BLUE -> DARK_BLUE
        IDENTIFIER_DARK_GREEN -> DARK_GREEN
        IDENTIFIER_DARK_AQUA -> DARK_AQUA
        IDENTIFIER_DARK_RED -> DARK_RED
        IDENTIFIER_DARK_PURPLE -> DARK_PURPLE
        IDENTIFIER_GOLD -> GOLD
        IDENTIFIER_GRAY -> GRAY
        IDENTIFIER_DARK_GRAY -> DARK_GRAY
        IDENTIFIER_BLUE -> BLUE
        IDENTIFIER_GREEN -> GREEN
        IDENTIFIER_AQUA -> AQUA
        IDENTIFIER_RED -> RED
        IDENTIFIER_LIGHT_PURPLE -> LIGHT_PURPLE
        IDENTIFIER_YELLOW -> YELLOW
        IDENTIFIER_WHITE -> WHITE
        else -> null
    }
}

/**
 * 按 RGB 分量分别缩放颜色（各分量缩放后限制在 0~1 之间），透明度保持不变。
 *
 * Scales a color per RGB channel (each clamped to 0..1), keeping alpha unchanged.
 */
fun scaleColor(
    color: Color,
    scaleR: Float,
    scaleG: Float,
    scaleB: Float
): Color {
    return Color(
        red = (color.red * scaleR).coerceIn(0f, 1f),
        green = (color.green * scaleG).coerceIn(0f, 1f),
        blue = (color.blue * scaleB).coerceIn(0f, 1f),
        alpha = color.alpha
    )
}

// 生成颜色的阴影版本（各通道缩放到 25%）
// Produces a shadow version of a color (each channel scaled to 25%)
fun shadowColor(color: Color): Color =
    scaleColor(color, 0.25f, 0.25f, 0.25f)

// Minecraft 颜色代码格式：将 § 后的十六进制字符（0-9、a-f）映射到对应颜色
// Minecraft color code format: maps the hex character (0-9, a-f) after § to its color
val MINECRAFT_COLOR_FORMAT = mapOf(
    '0' to COMMON_BLACK,
    '1' to DARK_BLUE,
    '2' to DARK_GREEN,
    '3' to DARK_AQUA,
    '4' to DARK_RED,
    '5' to DARK_PURPLE,
    '6' to GOLD,
    '7' to GRAY,
    '8' to DARK_GRAY,
    '9' to BLUE,
    'a' to GREEN,
    'b' to AQUA,
    'c' to RED,
    'd' to LIGHT_PURPLE,
    'e' to YELLOW,
    'f' to WHITE,
)
