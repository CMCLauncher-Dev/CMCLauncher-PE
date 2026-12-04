package com.cmc.launcher.game.seedmap

import androidx.annotation.Keep
import com.cmc.launcher.utils.logging.Logger

private const val TAG = "SeedMapNative"

@Keep
object SeedMapNative {

    private val available: Boolean = runCatching {
        System.loadLibrary("seedmap")
        true
    }.getOrElse {
        Logger.error(TAG, "Failed to load seedmap library", it)
        false
    }

    fun isAvailable(): Boolean = available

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

    @Keep
    @JvmStatic
    external fun biomeName(version: Int, id: Int): String?
}