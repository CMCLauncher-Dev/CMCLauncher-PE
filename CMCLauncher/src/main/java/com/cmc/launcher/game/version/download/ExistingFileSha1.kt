package com.cmc.launcher.game.version.download

import com.cmc.launcher.utils.logging.Logger
import java.io.File
import java.security.MessageDigest

internal class ExistingFileSha1 {
    private var digest: MessageDigest? = null
    private var buffer: ByteArray? = null

    fun matches(file: File, expected: String): Boolean {
        val actual = runCatching {
            val digest = digest ?: MessageDigest.getInstance("SHA-1").also { digest = it }
            val buffer = buffer ?: ByteArray(16 * 1024).also { buffer = it }
            digest.reset()
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().toHexString()
        }.getOrElse { error ->
            Logger.info("FileUtils", "An exception occurred while reading, returning the default value.", error)
            return false
        }
        return expected.equals(actual, ignoreCase = true)
    }
}
