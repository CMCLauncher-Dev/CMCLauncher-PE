package com.cmc.launcher.components

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComponentDirectoryVerificationTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun validatesWholeDirectoryAndSupportsIgnoredMetadata() = runBlocking {
        val root = temporary.newFolder()
        val dir = File(root, "nested").apply { mkdir() }
        val input = ByteArray(80_000) { it.toByte() }
        File(dir, "component.jar").writeBytes(input)
        File(root, "empty").writeBytes(byteArrayOf())
        val expected = listOf(record("nested/component.jar", input), record("empty", byteArrayOf()))

        assertTrue(verifyComponentDirectory(root, expected))
        val metadata = File(root, "version").apply { writeText("42") }
        assertFalse(verifyComponentDirectory(root, expected))
        assertTrue(verifyComponentDirectory(root, expected, setOf("version")))
        File(dir, "version").writeText("unexpected nested file")
        assertFalse(verifyComponentDirectory(root, expected, setOf("version")))
        assertTrue(metadata.exists())
    }

    @Test
    fun rejectsSameSizeCorruptionAndMissingFile() = runBlocking {
        val root = temporary.newFolder()
        val bytes = "original".toByteArray()
        val installed = File(root, "component.jar").apply { writeBytes(bytes) }
        val expected = listOf(record(installed.name, bytes))

        installed.writeText("corrupt!")
        assertFalse(verifyComponentDirectory(root, expected))
        installed.delete()
        assertFalse(verifyComponentDirectory(root, expected))
    }

    private fun record(path: String, bytes: ByteArray): ComponentFile {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        return ComponentFile(path, path, bytes.size.toLong(), digest.joinToString("") { "%02x".format(it) })
    }
}
