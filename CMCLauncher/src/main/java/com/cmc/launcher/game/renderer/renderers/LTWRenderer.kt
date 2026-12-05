package com.cmc.launcher.game.renderer.renderers

import com.cmc.launcher.game.renderer.RendererInterface

object LTWRenderer : RendererInterface {

    override fun getRendererId(): String = "opengles3_ltw"

    override fun getUniqueIdentifier(): String = "d2c1e8b4-55a1-4e78-9032-11cf4e87d3a1"

    override fun getRendererName(): String = "LTW"

    override fun getRendererSummary(): String =
        "Large Thin Wrapper, optimized for 1.20+ with Sodium and Iris"

    override fun getMinMCVersion(): String = "1.17"

    override fun getMaxMCVersion(): String? = null

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "POJAV_RENDERER" to "opengles3_ltw",
            "LIBGL_ES" to "3"
        )
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = "libltw.so"

    override fun getRendererEGL(): String = "libltw.so"
}