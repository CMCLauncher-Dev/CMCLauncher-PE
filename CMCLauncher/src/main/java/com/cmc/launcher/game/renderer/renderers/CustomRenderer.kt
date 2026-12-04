package com.cmc.launcher.game.renderer.renderers

import com.cmc.launcher.game.renderer.RendererInterface
import com.cmc.launcher.setting.AllSettings
import java.io.File

object CustomRenderer : RendererInterface {

    private fun name(): String = AllSettings.customRendererName.state.trim()

    private fun glPath(): String = AllSettings.customRendererGl.state.trim()

    private fun eglPath(): String = AllSettings.customRendererEgl.state.trim()

    private fun driverPath(): String = AllSettings.customRendererDriver.state.trim()

    fun isConfigured(): Boolean = glPath().isNotEmpty()

    override fun getRendererId(): String = "custom"

    override fun getUniqueIdentifier(): String = "cmc-custom-renderer"

    override fun getRendererName(): String {
        val configured = name()
        return configured.ifEmpty { "Custom" }
    }

    override fun getRendererSummary(): String? {
        val library = glPath()
        return when {
            library.isEmpty() -> "Set the GL library path below"
            else -> library.substringAfterLast('/')
        }
    }

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        val env = linkedMapOf<String, String>()
        val driver = driverPath()
        if (driver.isNotEmpty()) {
            env["LIBGL_DRIVERS_PATH"] = driver
            env["VK_ICD_FILENAMES"] = File(driver, "vk_swiftshader_icd.json").absolutePath
            env["MESA_LOADER_DRIVER_OVERRIDE"] = "zink"
        }
        env
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy {
        val driver = driverPath()
        if (driver.isEmpty()) {
            emptyList()
        } else {
            File(driver).listFiles()
                ?.filter { it.isFile && it.name.endsWith(".so") }
                ?.sortedBy { it.name }
                ?.map { it.absolutePath }
                ?: emptyList()
        }
    }

    override fun getRendererLibrary(): String {
        val library = glPath()
        if (library.isEmpty()) return "libGL.so.1"
        return if (library.startsWith("/")) library else "lib$library.so"
    }

    override fun getRendererEGL(): String? {
        val egl = eglPath()
        if (egl.isEmpty()) return null
        return if (egl.startsWith("/")) egl else "lib$egl.so"
    }
}