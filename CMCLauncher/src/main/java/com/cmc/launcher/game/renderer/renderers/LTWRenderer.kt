package com.cmc.launcher.game.renderer.renderers

import com.cmc.launcher.game.renderer.RendererInterface

/**
 * LTW（Large Thin Wrapper）渲染器：
 * 针对 Minecraft 1.20+ 搭配 Sodium 和 Iris 优化的轻量级 OpenGL ES 3 渲染后端。
 *
 * LTW (Large Thin Wrapper) renderer:
 * A lightweight OpenGL ES 3 rendering backend optimized for Minecraft 1.20+ with Sodium and Iris.
 */
object LTWRenderer : RendererInterface {

    // 渲染器唯一标识符，用于内部识别
    // Unique renderer identifier for internal recognition
    override fun getRendererId(): String = "opengles3_ltw"

    // 渲染器全局唯一 UUID
    // Globally unique UUID for the renderer
    override fun getUniqueIdentifier(): String = "d2c1e8b4-55a1-4e78-9032-11cf4e87d3a1"

    // 渲染器显示名称
    // Display name of the renderer
    override fun getRendererName(): String = "LTW"

    // 渲染器简介
    // Renderer summary
    override fun getRendererSummary(): String =
        "Large Thin Wrapper, optimized for 1.20+ with Sodium and Iris"

    // 支持的最低 Minecraft 版本
    // Minimum supported Minecraft version
    override fun getMinMCVersion(): String = "1.17"

    // 支持的最高 Minecraft 版本（null 表示无上限）
    // Maximum supported Minecraft version (null means no upper limit)
    override fun getMaxMCVersion(): String? = null

    // 渲染器所需的环境变量
    // Environment variables required by the renderer
    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "POJAV_RENDERER" to "opengles3_ltw",
            "LIBGL_ES" to "3"
        )
    }

    // 无需额外 dlopen 加载的库
    // No additional libraries to load via dlopen
    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    // OpenGL 渲染库文件名
    // OpenGL renderer library file name
    override fun getRendererLibrary(): String = "libltw.so"

    // EGL 库文件名
    // EGL library file name
    override fun getRendererEGL(): String = "libltw.so"
}
