package com.cmc.launcher.game.seedmap

import androidx.annotation.Keep
import com.cmc.launcher.utils.logging.Logger

private const val TAG = "SeedMapNative"

/**
 * JNI bindings for the native `seedmap` library.
 *
 * 原生 `seedmap` 库的 JNI 绑定。
 */
@Keep
object SeedMapNative {

    /** Whether the native library loaded successfully. 原生库是否加载成功。 */
    private val available: Boolean = runCatching {
        System.loadLibrary("seedmap")
        true
    }.getOrElse {
        Logger.error(TAG, "Failed to load seedmap library", it)
        false
    }

    /** Whether the native library is available. 原生库是否可用。 */
    fun isAvailable(): Boolean = available

    /**
     * Renders a biome/terrain raster and locates structures.
     * Returns the number of structures found, or a negative value on error.
     *
     * 渲染生物群系/地形栅格并定位结构。
     * 返回找到的结构数量；出错时返回负值。
     */
    @Keep
    @JvmStatic
    external fun render(
        version: Int,
        seed: Long,
        x: Int,
        z: Int,
        step: Int,
        width: Int,
        height: Int,
        dimension: Int,
        type: Int,
        pixels: ByteArray,
        biomes: ByteArray,
        positions: IntArray,
        capacity: Int
    ): Int

    /**
     * Locates structures without rendering pixels.
     * Returns the number of structures found, or a negative value on error.
     *
     * 仅定位结构而不渲染像素。
     * 返回找到的结构数量；出错时返回负值。
     */
    @Keep
    @JvmStatic
    external fun findStructures(
        version: Int,
        seed: Long,
        x: Int,
        z: Int,
        step: Int,
        width: Int,
        height: Int,
        dimension: Int,
        type: Int,
        positions: IntArray,
        capacity: Int
    ): Int

    /**
     * Raw biome name (snake_case) for a biome id, or null if unknown.
     *
     * 生物群系 id 对应的原始名称（snake_case）；未知时返回 null。
     */
    @Keep
    @JvmStatic
    external fun biomeName(version: Int, id: Int): String?
}
