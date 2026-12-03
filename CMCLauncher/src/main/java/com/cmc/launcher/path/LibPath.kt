package com.cmc.launcher.path

import com.cmc.launcher.path.PathManager.Companion.DIR_COMPONENTS
import com.cmc.launcher.path.PathManager.Companion.DIR_JNA
import java.io.File

/**
 * 启动器内置组件（jar / 目录）路径常量。
 *
 * 这些组件随应用打包在 assets 中，首次启动时解压到 [DIR_COMPONENTS]，
 * 供游戏启动流程（JVM 参数、认证注入等）引用。
 *
 * Path constants for the launcher's bundled components (jars / directories).
 *
 * These components are packaged in assets and extracted to [DIR_COMPONENTS]
 * on first launch, then referenced by the game launch flow (JVM args,
 * auth injection, etc.).
 */
class LibPath {
    companion object {
        // 启动器组件目录
        // Launcher components directory
        private val LAUNCHER_COMPONENTS = File(DIR_COMPONENTS, "launcher")
        // 认证库目录
        // Auth libraries directory
        private val AUTH_LIBS_DIR = File(DIR_COMPONENTS, "auth_libs")

        // Cacio（Java 8 兼容层）组件目录
        // Cacio (Java 8 compatibility layer) directory
        @JvmField val CACIO_8 = File(DIR_COMPONENTS, "caciocavallo")
        // Cacio（Java 17 兼容层）组件目录
        // Cacio (Java 17 compatibility layer) directory
        @JvmField val CACIO_17 = File(DIR_COMPONENTS, "caciocavallo17")
        // Cacio 17 的 agent jar
        // Cacio 17 agent jar
        @JvmField val CACIO_17_AGENT = File(CACIO_17, "cacio-agent.jar")

        // JNA 原生库目录
        // JNA native library directory
        @JvmField val JNA = File(DIR_JNA, "jna")

        // Mio 库修补器（用于修补不兼容的第三方库）
        // Mio library patcher (patches incompatible third-party libraries)
        @JvmField val MIO_LIB_PATCHER = File(LAUNCHER_COMPONENTS, "MioLibPatcher.jar")
        // Mio 启动包装器
        // Mio launch wrapper
        @JvmField val MIO_LAUNCH_WRAPPER = File(LAUNCHER_COMPONENTS, "MioLaunchWrapper.jar")

        // Forge 安装器
        // Forge installer
        @JvmField val FORGE_INSTALLER = File(LAUNCHER_COMPONENTS, "forge_installer.jar")

        // Transformer 发现服务（用于发现并加载 Transformer 类）
        // Transformer discovery service (discovers and loads Transformer classes)
        @JvmField val TRANSFORMER_DISCOVERY_SERVICE = File(LAUNCHER_COMPONENTS, "HMCLTransformerDiscoveryService-1.0.jar")

        // AuthLib 注入器（用于第三方账号认证）
        // AuthLib injector (for third-party account authentication)
        @JvmField val AUTHLIB_INJECTOR = File(AUTH_LIBS_DIR, "authlib-injector.jar")
        // NIDE 8 认证库
        // NIDE 8 auth library
        @JvmField val NIDE_8_AUTH = File(AUTH_LIBS_DIR, "nide8auth.jar")
    }
}
