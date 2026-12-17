package com.cmc.launcher.game.version.download

import com.cmc.launcher.game.download.engine.partitionFilesWithWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class ExistingFileSha1Test {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun verifierCanBeReusedForDifferentSizesAndAfterReadFailure() {
        val first = files.newFile("first")
        val second = files.newFile("second")
        val directory = files.newFolder("directory")
        first.writeText("abc")
        second.writeBytes(ByteArray(48_317) { (it % 251).toByte() })
        val expected = MessageDigest.getInstance("SHA-1").digest(second.readBytes()).toHexString()

        val verifier = ExistingFileSha1()
        assertTrue(verifier.matches(first, "A9993E364706816ABA3E25717850C26C9CD0D89D"))
        assertFalse(verifier.matches(directory, expected))
        assertFalse(verifier.matches(second, expected.dropLast(1)))
        assertTrue(verifier.matches(second, expected))
        assertTrue(verifier.matches(first, "a9993e364706816aba3e25717850c26c9cd0d89d"))
        first.writeBytes(ByteArray(0))
        assertTrue(verifier.matches(first, "da39a3ee5e6b4b0d3255bfef95601890afd80709"))
    }

    @Test
    fun batchKeepsValidFilesAndQueuesMissingAndCorruptFilesInOrder() = runBlocking {
        val payloads = (0..32).map { i -> ByteArray(4096 + 699 * i) { (it + i).toByte() } }
        val tasks = payloads.mapIndexed { i, payload ->
            val file = File(files.root, i.toString())
            if (i % 3 != 2) file.writeBytes(payload)
            val sha1 = MessageDigest.getInstance("SHA-1").digest(payload).toHexString()
            DownloadTask(
                listOf("https://example.invalid/$i"), true, file,
                if (i % 3 == 1) sha1.reversed() else sha1
            )
        }

        val (reusable, pending) = partitionFilesWithWorker(tasks, 4) {
            val verifier = ExistingFileSha1()
            val verify: (DownloadTask) -> Boolean = { it.existingFileValid(verifier) }
            verify
        }
        assertEquals(tasks.filterIndexed { i, _ -> i % 3 == 0 }, reusable)
        assertEquals(tasks.filterIndexed { i, _ -> i % 3 != 0 }, pending)
        assertTrue(reusable.all { it.targetFile.isFile })
        assertTrue(pending.none { it.targetFile.exists() })
    }
}
