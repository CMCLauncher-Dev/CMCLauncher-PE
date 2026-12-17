package com.cmc.launcher.game.renderer

import android.app.ActivityManager
import android.content.Context
import com.cmc.launcher.game.renderer.renderers.GL4ESRenderer
import com.cmc.launcher.game.renderer.renderers.NGGL4ESRenderer
import com.cmc.launcher.game.version.mod.ModVersionRange

internal fun reportedGlesMajor(context: Context): Int? =
    context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion
        ?.ushr(16)?.takeIf { it >= 2 }

private val releaseVersion = Regex("""[0-9]+\.[0-9]+(?:\.[0-9]+)?""")

internal fun recommendOpenGlRenderer(minecraftVersion: String?, glesMajor: Int?): RendererInterface? {
    val release = minecraftVersion?.takeIf(releaseVersion::matches) ?: return null
    val renderer = when {
        glesMajor == null || glesMajor < 2 -> return null
        glesMajor >= 3 -> NGGL4ESRenderer
        else -> GL4ESRenderer
    }
    return renderer.takeIf {
        it.getDisplayMinMCVersion()?.let { minimum ->
            releaseVersion.matches(minimum) && ModVersionRange.compare(release, minimum) >= 0
        } != false && it.getDisplayMaxMCVersion()?.let { maximum ->
            releaseVersion.matches(maximum) && ModVersionRange.compare(release, maximum) <= 0
        } != false
    }
}
