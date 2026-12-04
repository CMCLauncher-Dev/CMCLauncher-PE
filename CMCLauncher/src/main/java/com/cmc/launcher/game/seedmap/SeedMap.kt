package com.cmc.launcher.game.seedmap

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class SeedMapDimension(val native: Int, val key: String) {
    OVERWORLD(0, "overworld"),
    NETHER(-1, "the_nether"),
    END(1, "the_end")
}

data class SeedMapPoint(val x: Int, val z: Int)

data class SeedMapStructure(val x: Int, val z: Int, val type: Int)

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

    fun biomeIdAt(rasterColumn: Int, rasterRow: Int): Int {
        val column = rasterColumn.coerceIn(0, rasterWidth - 1)
        val row = rasterRow.coerceIn(0, rasterHeight - 1)
        return biomes[row * rasterWidth + column].toInt() and 0xff
    }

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

object SeedMap {

    const val ALL_STRUCTURES = 16
    const val HIDE_STRUCTURES = 0
    const val STRONGHOLD = 1

    const val HIDE_STRUCTURES_NATIVE = -1

    const val WORLD_LIMIT = 29_999_984
    const val MIN_SCALE = 2
    const val MAX_SCALE = 32
    const val DEFAULT_SCALE = 16
    const val SIZE = 192

    val versions: List<String> = listOf(
        "1.13.2", "1.14.4", "1.15.2", "1.16.1", "1.16.5", "1.17.1",
        "1.18.2", "1.19.2", "1.19.4", "1.20.6", "1.21.1", "1.21.3",
        "1.21.4", "26.1", "26.2"
    )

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

    fun canUse(): Boolean = SeedMapNative.isAvailable()

    fun nextScale(scale: Int): Int = scales.firstOrNull { it > scale } ?: MAX_SCALE

    fun previousScale(scale: Int): Int = scales.lastOrNull { it < scale } ?: MIN_SCALE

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

    fun structureOptions(version: Int, dimension: SeedMapDimension): List<Int> =
        structureNames.indices.filter { supportsStructure(version, it, dimension) }

    fun teleportCommand(structure: SeedMapStructure, dimension: SeedMapDimension): String =
        "/execute in minecraft:${dimension.key} run tp @s ${structure.x} ~ ${structure.z}"

    fun positionCommand(point: SeedMapPoint, dimension: SeedMapDimension): String =
        "/execute in minecraft:${dimension.key} run tp @s ${point.x} ~ ${point.z}"

    fun clampCenter(point: SeedMapPoint, scale: Int, width: Int, height: Int): SeedMapPoint {
        val radiusX = width * scale / 2
        val radiusZ = height * scale / 2
        return SeedMapPoint(
            point.x.coerceIn(-WORLD_LIMIT + radiusX, WORLD_LIMIT - (width * scale - radiusX)),
            point.z.coerceIn(-WORLD_LIMIT + radiusZ, WORLD_LIMIT - (height * scale - radiusZ))
        )
    }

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

    fun biomeName(version: Int, id: Int): String {
        val raw = SeedMapNative.biomeName(version, id) ?: return ""
        return raw.split('_').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercaseChar() }
        }
    }

    fun structureLabel(type: Int): String = structureNames.getOrNull(type) ?: ""

    private fun distanceSquared(structure: SeedMapStructure, center: SeedMapPoint): Long {
        val x = structure.x.toLong() - center.x
        val z = structure.z.toLong() - center.z
        return x * x + z * z
    }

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