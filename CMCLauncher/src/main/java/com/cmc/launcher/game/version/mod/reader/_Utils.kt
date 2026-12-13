package com.cmc.launcher.game.version.mod.reader
import com.cmc.launcher.game.version.mod.ModArchive
import java.nio.charset.StandardCharsets

internal fun ModArchive.tryGetOptiFineVersion(): String? {
    val entryNames = listOf(
        "net/optifine/Config.class",
        "notch/net/optifine/Config.class",
        "Config.class",
        "VersionThread.class"
    )

    val entry = entryNames.firstNotNullOfOrNull { open(it) }
        ?: return null

    val fullVersion = entry.use { inputStream ->
        val bytes = inputStream.readBytes()
        val pattern = "OptiFine_".toByteArray(StandardCharsets.US_ASCII)

        var start = -1
        for (i in 0..bytes.size - pattern.size) {
            var matched = true
            for (j in pattern.indices) {
                if (bytes[i + j] != pattern[j]) {
                    matched = false
                    break
                }
            }
            if (matched) {
                start = i
                break
            }
        }

        if (start == -1) return@use null

        var end = start
        while (end < bytes.size && bytes[end] in 32..122) {
            end++
        }

        String(bytes, start, end - start, StandardCharsets.US_ASCII)
    } ?: return null

    return fullVersion.split("_").drop(2).joinToString(" ")
}
