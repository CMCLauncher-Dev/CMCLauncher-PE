package com.cmc.launcher.game.seedmap

import androidx.annotation.Keep

@Keep
object SeedMapBridge {

    @JvmStatic
    fun isAvailable(): Boolean = SeedMap.canUse()

    @JvmStatic
    fun versions(): Array<String> = SeedMap.versions.toTypedArray()

    @JvmStatic
    fun versionCount(): Int = SeedMap.versions.size

    @JvmStatic
    fun structureNames(): Array<String> = SeedMap.structureNames.toTypedArray()

    @JvmStatic
    fun structureCount(): Int = SeedMap.structureNames.size

    @JvmStatic
    fun defaultScale(): Int = SeedMap.DEFAULT_SCALE

    @JvmStatic
    fun minScale(): Int = SeedMap.MIN_SCALE

    @JvmStatic
    fun maxScale(): Int = SeedMap.MAX_SCALE

    @JvmStatic
    fun defaultSize(): Int = SeedMap.SIZE

    @JvmStatic
    fun allStructures(): Int = SeedMap.ALL_STRUCTURES

    @JvmStatic
    fun hideStructures(): Int = SeedMap.HIDE_STRUCTURES

    @JvmStatic
    fun parseSeed(text: String): Long = SeedMap.parseSeed(text) ?: Long.MIN_VALUE

    @JvmStatic
    fun nextScale(scale: Int): Int = SeedMap.nextScale(scale)

    @JvmStatic
    fun previousScale(scale: Int): Int = SeedMap.previousScale(scale)

    @JvmStatic
    fun structureOptions(version: Int, dimension: Int): IntArray {
        val current = SeedMapDimension.entries.firstOrNull { it.native == dimension }
            ?: SeedMapDimension.OVERWORLD
        return SeedMap.structureOptions(version, current).toIntArray()
    }

    @JvmStatic
    fun biomeName(version: Int, id: Int): String = SeedMap.biomeName(version, id)

    @JvmStatic
    fun teleportCommand(version: Int, x: Int, z: Int, dimension: Int): String {
        val current = SeedMapDimension.entries.firstOrNull { it.native == dimension }
            ?: SeedMapDimension.OVERWORLD
        return SeedMap.positionCommand(SeedMapPoint(x, z), current)
    }

    @JvmStatic
    fun biomeId(pixelsBiomes: ByteArray, rasterWidth: Int, column: Int, row: Int): Int {
        if (rasterWidth <= 0) return -1
        val index = row * rasterWidth + column
        if (index < 0 || index >= pixelsBiomes.size) return -1
        return pixelsBiomes[index].toInt() and 0xff
    }

    @JvmStatic
    fun render(
        seed: Long,
        version: Int,
        structureIndex: Int,
        centerX: Int,
        centerZ: Int,
        scale: Int,
        dimension: Int,
        width: Int,
        height: Int
    ): Array<Any>? {
        val current = SeedMapDimension.entries.firstOrNull { it.native == dimension }
            ?: SeedMapDimension.OVERWORLD
        val result = SeedMap.render(
            seed = seed,
            version = version,
            structureIndex = structureIndex,
            center = SeedMapPoint(centerX, centerZ),
            scale = scale,
            dimension = current,
            width = width,
            height = height
        ) ?: return null

        val structures = ArrayList<IntArray>(result.structures.size)
        for (structure in result.structures) {
            structures.add(intArrayOf(structure.x, structure.z, structure.type))
        }
        return arrayOf(
            result.pixels,
            result.biomes,
            structures.toTypedArray(),
            intArrayOf(result.rasterWidth, result.rasterHeight, result.originX, result.originZ, result.blocksPerSample),
            intArrayOf(result.center.x, result.center.z)
        )
    }
}