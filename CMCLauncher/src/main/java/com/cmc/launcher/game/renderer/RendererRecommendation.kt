package com.cmc.launcher.game.renderer

import android.app.ActivityManager
import android.content.Context
import com.cmc.launcher.game.renderer.renderers.GL4ESRenderer
import com.cmc.launcher.game.renderer.renderers.NGGL4ESRenderer
import com.cmc.launcher.game.version.installed.utils.isBiggerVer
import com.cmc.launcher.game.version.installed.utils.isLowerVer

internal fun reportedGlesMajor(context: Context): Int? =
    context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion
        ?.ushr(16)?.takeIf { it >= 2 }

internal fun recommendOpenGlRenderer(minecraftVersion: String?, glesMajor: Int?): RendererInterface? {
    if (minecraftVersion.isNullOrBlank()) return null
    val renderer = when {
        glesMajor == null || glesMajor < 2 -> return null
        glesMajor >= 3 -> NGGL4ESRenderer
        else -> GL4ESRenderer
    }
    return renderer.takeIf {
        it.getMinMCVersion()?.let(minecraftVersion::isLowerVer) != true &&
            it.getMaxMCVersion()?.let(minecraftVersion::isBiggerVer) != true
    }
}
