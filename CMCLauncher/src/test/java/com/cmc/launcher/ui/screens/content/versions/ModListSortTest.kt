package com.cmc.launcher.ui.screens.content.versions

import com.cmc.launcher.ui.screens.content.elements.SortByEnum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModListSortTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun namesRetainCaseTieBreakerAndBothDirections() {
        val lower = temp.newFile("a.jar")
        val upper = temp.newFile("A.jar")
        val other = temp.newFile("b.jar")
        val input = listOf(other, lower, upper)
        assertEquals(listOf(upper, lower, other), sortModFiles(input, SortByEnum.FileName, true) { it })
        assertEquals(listOf(other, lower, upper), sortModFiles(input, SortByEnum.FileName, false) { it })
    }

    @Test
    fun modificationTimesRetainNewestFirstAndStableTies() {
        val a = temp.newFile("a.jar")
        val b = temp.newFile("b.jar")
        val c = temp.newFile("c.jar")
        assertTrue(a.setLastModified(100_000))
        assertTrue(b.setLastModified(200_000))
        assertTrue(c.setLastModified(100_000))
        val input = listOf(c, a, b)
        assertEquals(listOf(b, c, a), sortModFiles(input, SortByEnum.FileModifiedTime, true) { it })
        assertEquals(listOf(c, a, b), sortModFiles(input, SortByEnum.FileModifiedTime, false) { it })
    }
}
