package com.cmc.launcher.game.version.mod

import com.cmc.launcher.utils.file.MurmurHash2Incremental
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

val CURSEFORGE_FINGERPRINT_SKIP_BYTES = listOf(0x9, 0xa, 0xd, 0x20)

private val CURSEFORGE_FINGERPRINT_SKIP_TABLE = BooleanArray(256).also { table ->
    CURSEFORGE_FINGERPRINT_SKIP_BYTES.forEach { table[it] = true }
}

class ModFingerprints(
    val sha1: String,
    val murmur2: Long
)

private object ModFingerprintMemoryCache {
    private val cache = ConcurrentHashMap<String, PreparedModFingerprints>()

    fun get(file: File, lastModified: Long, length: Long): PreparedModFingerprints? =
        cache[file.absolutePath]?.takeIf { it.lastModified == lastModified && it.length == length }

    fun put(file: File, value: PreparedModFingerprints) {
        cache[file.absolutePath] = value
    }
}

suspend fun computeModFingerprints(file: File): ModFingerprints =
    withContext(Dispatchers.IO) { completeModFingerprints(file, prepareModFingerprints(file)) }

internal data class PreparedModFingerprints(
    val sha1: String,
    val filteredLength: Int,
    val lastModified: Long,
    val length: Long,
    val cached: ModFingerprints? = null,
)

internal suspend fun prepareModFingerprints(file: File): PreparedModFingerprints {
    val lastModified = file.lastModified()
    val length = file.length()
    ModFingerprintMemoryCache.get(file, lastModified, length)?.let { return it }

    val context = currentCoroutineContext()
    val digest = MessageDigest.getInstance("SHA-1")
    var filteredLength = 0

    Files.newInputStream(file.toPath()).use { stream ->
        val buffer = ByteArray(8192)
        var bytesRead: Int
        while (stream.read(buffer).also { bytesRead = it } != -1) {
            context.ensureActive()
            digest.update(buffer, 0, bytesRead)
            for (i in 0 until bytesRead) {
                if (!CURSEFORGE_FINGERPRINT_SKIP_TABLE[buffer[i].toInt() and 0xFF]) filteredLength++
            }
        }
    }

    val bytes = digest.digest()
    val hex = "0123456789abcdef"
    val sha1 = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append(hex[value ushr 4])
            append(hex[value and 15])
        }
    }
    check(file.lastModified() == lastModified && file.length() == length) {
        "Mod changed while checking its fingerprint: ${file.name}"
    }
    return PreparedModFingerprints(sha1, filteredLength, lastModified, length).also {
        ModFingerprintMemoryCache.put(file, it)
    }
}

internal suspend fun completeModFingerprints(
    file: File,
    prepared: PreparedModFingerprints,
): ModFingerprints {
    check(file.lastModified() == prepared.lastModified && file.length() == prepared.length) {
        "Mod changed while checking its fingerprint: ${file.name}"
    }
    prepared.cached?.let { return it }
    val murmur2 = MurmurHash2Incremental.computeHash(
        file = file,
        byteToSkip = CURSEFORGE_FINGERPRINT_SKIP_BYTES,
        filteredLength = prepared.filteredLength
    )

    return ModFingerprints(sha1 = prepared.sha1, murmur2 = murmur2).also {
        check(file.lastModified() == prepared.lastModified && file.length() == prepared.length) {
            "Mod changed while checking its fingerprint: ${file.name}"
        }
        ModFingerprintMemoryCache.put(file, prepared.copy(cached = it))
    }
}
