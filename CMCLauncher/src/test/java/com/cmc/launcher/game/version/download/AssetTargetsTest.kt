package com.cmc.launcher.game.version.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AssetTargetsTest {
    private val hash = "ab0123456789abcdef0123456789abcdef012345"
    private val root = File("assets")

    @Test
    fun parentAndChildShareOneObject() {
        val seen = HashSet<String>()
        val parent = AssetTargets(root, false, seen)
        val child = AssetTargets(root, false, seen)
        val expected = File(root, "objects/ab/$hash")
        assertEquals(expected, parent.claim("a.ogg", hash))
        assertNull(parent.claim("alias.ogg", hash))
        assertNull(child.claim("b.ogg", hash))
        assertEquals(expected, AssetTargets(root, false, HashSet()).claim("b.ogg", hash))
    }

    @Test
    fun namedFilesKeepBothPathsEvenWhenObjectAlreadyExists() {
        val seen = hashSetOf(hash)
        val named = AssetTargets(root, true, seen)
        assertEquals(File(root, "sounds/a.ogg"), named.claim("sounds/a.ogg", hash))
        assertEquals(File(root, "sounds/b.ogg"), named.claim("sounds/b.ogg", hash))
    }
}
