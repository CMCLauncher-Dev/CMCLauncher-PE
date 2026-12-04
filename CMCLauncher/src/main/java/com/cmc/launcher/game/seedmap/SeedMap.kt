package com.cmc.launcher.game.seedmap

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * World dimension supported by the seed map.
 *
 * 种子地图支持的世界维度。
 */
enum class SeedMapDimension(val native: Int, val key: String) {
    /** Overworld. 主世界。 */
    OVERWORLD(0, "overworld"),
    /** Nether. 下界。 */
    NETHER(-1, "the_nether"),
    /** The End. 末地。 */
    END(1, "the_end")
}

/** A world coordinate point. 世界坐标点。 */
data class SeedMapPoint(val x: Int, val z: Int)

/** A located structure with its world position and type index. 已定位的结构，含世界坐标与类型索引。 */
data class SeedMapStructure(val x: Int, val z: Int, val type: Int)

/**
 * Result of a seed map render: pixel/biome rasters plus located structures.
 *
 * 种子地图渲染结果：像素/生物群系栅格以及定位到的结构。
 */
data class SeedMapRender(
    val pixels: ByteArray,
    val biomes: ByteArray,
    val structures: List<SeedMapStructure>,
    val rasterWidth: Int,
    val rasterHeight: Int,
    val originX: Int,
    val originZ: Int,
    val center: SeedMapPoint,
    val blocksPerSample: Int,
    val scale: Int,
    val dimension: SeedMapDimension,
    val version: Int,
    val seed: Long
) {

    /**
     * Returns the biome id at a raster cell (clamped to bounds).
     *
     * 返回栅格单元处的生物群系 id（越界时钳制到边界内）。
     */
    fun biomeIdAt(rasterColumn: Int, rasterRow: Int): Int {
        val column = rasterColumn.coerceIn(0, rasterWidth - 1)
        val row = rasterRow.coerceIn(0, rasterHeight - 1)
        return biomes[row * rasterWidth + column].toInt() and 0xff
    }

    /**
     * Finds the nearest located structure within [radius] raster cells.
     *
     * 在 [radius] 个栅格单元半径内查找最近的结构。
     */
    fun structureNear(rasterColumn: Int, rasterRow: Int, radius: Double = 6.0): SeedMapStructure? {
        var best: SeedMapStructure? = null
        var minDistance = radius * radius
        for (structure in structures) {
            val dx = (structure.x - originX).toDouble() / blocksPerSample - rasterColumn
            val dz = (structure.z - originZ).toDouble() / blocksPerSample - rasterRow
            val distance = dx * dx + dz * dz
            if (distance <= minDistance) {
                best = structure
                minDistance = distance
            }
        }
        return best
    }
}

/**
 * High-level seed map API: version/structure metadata, seed parsing and
 * rendering via the native library.
 *
 * 种子地图的高层 API：版本/结构元数据、种子解析以及通过原生库渲染。
 */
object SeedMap {

    /** Structure index: show all structures. 结构索引：显示所有结构。 */
    const val ALL_STRUCTURES = 16
    /** Structure index: hide structure markers. 结构索引：隐藏结构标记。 */
    const val HIDE_STRUCTURES = 0
    /** Structure index: stronghold. 结构索引：要塞。 */
    const val STRONGHOLD = 1

    /** Native-side sentinel for "hide structures". 原生端"隐藏结构"的哨兵值。 */
    const val HIDE_STRUCTURES_NATIVE = -1

    /** World border limit in blocks. 世界边界限制（方块数）。 */
    const val WORLD_LIMIT = 29_999_984
    /** Minimum scale (blocks per sample). 最小缩放（每采样方块数）。 */
    const val MIN_SCALE = 2
    /** Maximum scale (blocks per sample). 最大缩放（每采样方块数）。 */
    const val MAX_SCALE = 32
    /** Default scale. 默认缩放。 */
    const val DEFAULT_SCALE = 16
    /** Default raster size in samples. 默认栅格尺寸（采样数）。 */
    const val SIZE = 192

    /** Supported game versions, indexed by version index. 支持的游戏版本，按版本索引排列。 */
    val versions: List<String> = listOf(
        "1.13.2", "1.14.4", "1.15.2", "1.16.1", "1.16.5", "1.17.1",
        "1.18.2", "1.19.2", "1.19.4", "1.20.6", "1.21.1", "1.21.3",
        "1.21.4", "26.1", "26.2"
    )

    /** Display names for structure type indices. 结构类型索引对应的显示名称。 */
    val structureNames: List<String> = listOf(
        "Hide structures",
        "Stronghold",
        "Village",
        "Pillager outpost",
        "Desert pyramid",
        "Jungle temple",
        "Swamp hut",
        "Igloo",
        "Ocean monument",
        "Woodland mansion",
        "Ancient city",
        "Shipwreck",
        "Ocean ruins",
        "Ruined portal",
        "Trail ruins",
        "Trial chambers",
        "All structures",
        "Nether fortress",
        "Bastion remnant",
        "Ruined portal",
        "End city",
        "End gateway"
    )

    private val scales = listOf(2, 4, 8, 16, 32)

    /** Whether the native seed map library is available. 原生种子地图库是否可用。 */
    fun canUse(): Boolean = SeedMapNative.isAvailable()

    /** Next coarser scale step. 下一个更粗的缩放档位。 */
    fun nextScale(scale: Int): Int = scales.firstOrNull { it > scale } ?: MAX_SCALE

    /** Next finer scale step. 下一个更细的缩放档位。 */
    fun previousScale(scale: Int): Int = scales.lastOrNull { it < scale } ?: MIN_SCALE

    /**
     * Parses a seed: numeric text is used as-is, otherwise a Java-style
     * string hash is computed.
     *
     * 解析种子：数字文本直接作为种子，否则按 Java 风格计算字符串哈希。
     */
    fun parseSeed(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { return it }
        var hash = 0
        for (character in trimmed) {
            hash = hash * 31 + character.code
        }
        return hash.toLong()
    }

    /**
     * Whether a structure type is supported in the given version/dimension.
     *
     * 判断给定版本/维度下是否支持某结构类型。
     */
    fun supportsStructure(
        version: Int,
        structureIndex: Int,
        dimension: SeedMapDimension
    ): Boolean {
        if (structureIndex == HIDE_STRUCTURES || structureIndex == ALL_STRUCTURES) return true
        return when (dimension) {
            SeedMapDimension.OVERWORLD -> when (structureIndex) {
                3 -> version >= 1
                10 -> version >= 7
                13 -> version >= 3
                14 -> version >= 9
                15 -> version >= 10
                in 1..15 -> true
                else -> false
            }
            SeedMapDimension.NETHER -> structureIndex == 17 ||
                (version >= 3 && (structureIndex == 18 || structureIndex == 19))
            SeedMapDimension.END -> structureIndex == 20 || structureIndex == 21
        }
    }

    /** Structure indices available for a version/dimension. 某版本/维度下可用的结构索引列表。 */
    fun structureOptions(version: Int, dimension: SeedMapDimension): List<Int> =
        structureNames.indices.filter { supportsStructure(version, it, dimension) }

    /** Builds a teleport command to a structure. 生成传送到指定结构的命令。 */
    fun teleportCommand(structure: SeedMapStructure, dimension: SeedMapDimension): String =
        "/execute in minecraft:${dimension.key} run tp @s ${structure.x} ~ ${structure.z}"

    /** Builds a teleport command to a world position. 生成传送到指定世界坐标的命令。 */
    fun positionCommand(point: SeedMapPoint, dimension: SeedMapDimension): String =
        "/execute in minecraft:${dimension.key} run tp @s ${point.x} ~ ${point.z}"

    /**
     * Clamps the map center so the whole raster stays inside the world border.
     *
     * 钳制地图中心，使整个栅格保持在世界边界内。
     */
    fun clampCenter(point: SeedMapPoint, scale: Int, width: Int, height: Int): SeedMapPoint {
        val radiusX = width * scale / 2
        val radiusZ = height * scale / 2
        return SeedMapPoint(
            point.x.coerceIn(-WORLD_LIMIT + radiusX, WORLD_LIMIT - (width * scale - radiusX)),
            point.z.coerceIn(-WORLD_LIMIT + radiusZ, WORLD_LIMIT - (height * scale - radiusZ))
        )
    }

    /**
     * Renders a seed map around [center] via the native library, then draws
     * structure markers on the pixel raster.
     *
     * 通过原生库围绕 [center] 渲染种子地图，并在像素栅格上绘制结构标记。
     */
    fun render(
        seed: Long,
        version: Int,
        structureIndex: Int,
        center: SeedMapPoint,
        scale: Int,
        dimension: SeedMapDimension,
        width: Int = SIZE,
        height: Int = SIZE
    ): SeedMapRender? {
        if (!SeedMapNative.isAvailable()) return null
        if (version !in versions.indices) return null
        if (structureIndex !in structureNames.indices) return null
        if (!supportsStructure(version, structureIndex, dimension)) return null
        if (scale < MIN_SCALE || scale > MAX_SCALE) return null
        if (width < 1 || height < 1) return null

        val clamped = clampCenter(center, scale, width, height)
        val originX = clamped.x - width * scale / 2
        val originZ = clamped.z - height * scale / 2

        val pixels = ByteArray(width * height * 4)
        val biomes = ByteArray(width * height)
        val capacity = 4096
        val positions = IntArray(capacity * 3)

        val nativeType = when (structureIndex) {
            ALL_STRUCTURES -> -3
            HIDE_STRUCTURES -> HIDE_STRUCTURES_NATIVE
            STRONGHOLD -> -2
            else -> structureIndex - 2
        }

        val count = SeedMapNative.render(
            version,
            seed,
            originX,
            originZ,
            scale,
            width,
            height,
            dimension.native,
            nativeType,
            pixels,
            biomes,
            positions,
            capacity
        )
        if (count < 0) return null

        val found = ArrayList<SeedMapStructure>(count.coerceAtMost(capacity))
        for (index in 0 until count.coerceAtMost(capacity)) {
            found.add(
                SeedMapStructure(
                    positions[index * 3],
                    positions[index * 3 + 1],
                    positions[index * 3 + 2]
                )
            )
        }
        found.sortBy { distanceSquared(it, clamped) }
        for (structure in found) {
            drawMarker(pixels, width, height, originX, originZ, scale, structure)
        }
        return SeedMapRender(
            pixels = pixels,
            biomes = biomes,
            structures = found,
            rasterWidth = width,
            rasterHeight = height,
            originX = originX,
            originZ = originZ,
            center = clamped,
            blocksPerSample = scale,
            scale = scale,
            dimension = dimension,
            version = version,
            seed = seed
        )
    }

    /**
     * Human-readable biome name (underscores replaced, words capitalized).
     *
     * 人类可读的生物群系名称（下划线替换为空格，单词首字母大写）。
     */
    fun biomeName(version: Int, id: Int): String {
        val raw = SeedMapNative.biomeName(version, id) ?: return ""
        return raw.split('_').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercaseChar() }
        }
    }

    /** Display label for a structure type. 结构类型的显示名称。 */
    fun structureLabel(type: Int): String = structureNames.getOrNull(type) ?: ""

    /** Squared distance between a structure and the map center. 结构与地图中心之间的平方距离。 */
    private fun distanceSquared(structure: SeedMapStructure, center: SeedMapPoint): Long {
        val x = structure.x.toLong() - center.x
        val z = structure.z.toLong() - center.z
        return x * x + z * z
    }

    /**
     * Draws a 5x5 glyph marker (with a dark halo) for a located structure.
     *
     * 为定位到的结构绘制 5x5 字形标记（带深色光晕）。
     */
    internal fun drawMarker(
        pixels: ByteArray,
        width: Int,
        height: Int,
        originX: Int,
        originZ: Int,
        blocksPerSample: Int,
        structure: SeedMapStructure
    ) {
        val style = markerStyles.getOrNull(structure.type) ?: return
        if (style.first.isEmpty()) return
        val column = (structure.x - originX).toInt() / blocksPerSample
        val row = (structure.z - originZ).toInt() / blocksPerSample
        val radius = 4
        for (currentRow in max(0, row - radius)..min(height - 1, row + radius)) {
            for (currentColumn in max(0, column - radius)..min(width - 1, column + radius)) {
                val dx = currentColumn - column
                val dz = currentRow - row
                if (abs(dx) + abs(dz) > 6) continue
                val glyphX = dx + 2
                val glyphZ = dz + 2
                val icon = glyphX in 0..4 && glyphZ in 0..4 &&
                    style.first[glyphZ * 5 + glyphX] == '1'
                val rgb = when {
                    icon -> style.second
                    dx * dx + dz * dz >= 16 -> 0xeeeeee
                    else -> 0x20232c
                }
                val pixel = (currentRow * width + currentColumn) * 4
                pixels[pixel] = (rgb and 0xff).toByte()
                pixels[pixel + 1] = ((rgb shr 8) and 0xff).toByte()
                pixels[pixel + 2] = ((rgb shr 16) and 0xff).toByte()
            }
        }
    }

    /**
     * Marker glyph bitmaps and colors per structure type index.
     *
     * 各结构类型索引对应的标记字形位图与颜色。
     */
    private val markerStyles: List<Pair<String, Int>> = listOf(
        "" to 0,
        "1111101010011100101011111" to 0xeab5ff,
        "0010001110111111010111111" to 0xffc66e,
        "0111001010111110010001110" to 0xff998f,
        "0010001110011101111111011" to 0xffd96a,
        "0010001110001000111011111" to 0x93e889,
        "0001100111011101110001100" to 0x9ceea3,
        "0000001110111111101111111" to 0xd9fbff,
        "0010010101111110111000100" to 0x86ffff,
        "1010111111101011111111011" to 0xeda572,
        "0111010001101011000101110" to 0x97cdfd,
        "0010000110001111111101110" to 0x7ce2ff,
        "0000010100111011011111111" to 0x9bc9fc,
        "0111011011100011101101110" to 0xef9aff,
        "1100001100001100110011000" to 0xf3a95d,
        "1000101010001000101010001" to 0x8bf6cf,
        "" to 0,
        "1010111111011100111011111" to 0xff8079,
        "1110010111111011010111111" to 0xf5c171,
        "0111011011100011101101110" to 0xf295ff,
        "0111000100011100010011111" to 0xf7ec9a,
        "0010001010101010101000100" to 0xd4abff
    )
}
