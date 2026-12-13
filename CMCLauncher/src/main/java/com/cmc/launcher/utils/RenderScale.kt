package com.cmc.launcher.utils

internal fun cappedRenderScale(width: Int, height: Int, shortSideLimit: Int): Float {
    val shortSide = minOf(width, height)
    if (shortSide <= shortSideLimit) return 1f
    return shortSideLimit.toFloat() / shortSide
}
