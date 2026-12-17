package com.cmc.launcher.utils.file

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileDigestTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun sha1KeepsAllBitsAndLeadingZeros() = runBlocking {
        val file = temporary.newFile().apply {
            writeBytes(ByteArray(256) { it.toByte() })
        }
        assertEquals("4916d6bdb7f78e6803698cab32d1586ea457dfc8", calculateFileSha1(file))
    }

    @Test
    fun emptyInputProducesTheStandardSha1() = runBlocking {
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", calculateFileSha1(temporary.newFile()))
    }
}
