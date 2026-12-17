package com.cmc.launcher.game.version.mod

import com.cmc.launcher.utils.file.MurmurHash2Incremental
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import kotlin.random.Random

class ModFingerprintsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun deferredFingerprintMatchesReferenceAndCachesBothStages() = runBlocking {
        val bytes = Random(982).nextBytes(31_329)
        val file = temporary.newFile("example.jar").apply { writeBytes(bytes) }
        val sha1 = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val murmur = MurmurHash2Incremental.computeHash(file, CURSEFORGE_FINGERPRINT_SKIP_BYTES)
        val prepared = prepareModFingerprints(file)
        assertEquals(sha1, prepared.sha1)
        assertNull(prepared.cached)
        assertEquals(prepared, prepareModFingerprints(file))
        val full = completeModFingerprints(file, prepared)
        assertEquals(sha1, full.sha1)
        assertEquals(murmur, full.murmur2)
        assertEquals(full, prepareModFingerprints(file).cached)
    }

    @Test
    fun changedFileInvalidatesPreparedIdentity() = runBlocking {
        val file = temporary.newFile("changed.jar").apply { writeText("before") }
        val prepared = prepareModFingerprints(file)
        file.writeText("new bytes")
        assertTrue(runCatching { completeModFingerprints(file, prepared) }.isFailure)
        assertTrue(prepareModFingerprints(file).sha1 != prepared.sha1)
    }
}
