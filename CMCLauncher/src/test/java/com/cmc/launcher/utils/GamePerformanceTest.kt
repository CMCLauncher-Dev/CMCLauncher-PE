package com.cmc.launcher.utils

import com.cmc.launcher.ui.screens.game.elements.PendingLogBuffer
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamePerformanceTest {
    @Test
    fun renderScalePreservesAspectAndNeverUpscales() {
        val scale = cappedRenderScale(2400, 1080, 720)
        assertEquals(1600, (2400 * scale).toInt())
        assertEquals(720, (1080 * scale).toInt())
        assertEquals(scale, cappedRenderScale(1080, 2400, 720), 0f)
        assertEquals(1f, cappedRenderScale(1280, 640, 900), 0f)
        assertEquals(1f, cappedRenderScale(0, 0, 720), 0f)
    }

    @Test
    fun balancedUsesMorePixelsThanPerformanceOnLargeDisplays() {
        val balanced = cappedRenderScale(2560, 1600, 900)
        val performance = cappedRenderScale(2560, 1600, 720)
        assertEquals(900, (balanced * 1600).toInt())
        assertEquals(720, (performance * 1600).toInt())
        assertTrue(performance < balanced)
    }

    @Test
    fun logBurstKeepsOnlyLatestVisibleEntriesInOrder() {
        val buffer = PendingLogBuffer(2048)
        repeat(10000) { buffer.add(it.toString()) }
        assertEquals((7952 until 10000).map { it.toString() }, buffer.drain())
        assertTrue(buffer.drain().isEmpty())
        buffer.add("new")
        buffer.clear()
        assertTrue(buffer.drain().isEmpty())
    }

    @Test
    fun concurrentWritersAndDrainKeepEveryEntryBelowCapacity() {
        val buffer = PendingLogBuffer(2048)
        val received = mutableListOf<String>()
        val writers = List(4) { writer ->
            thread {
                repeat(500) { buffer.add("$writer/$it") }
            }
        }
        received.addAll(buffer.drain())
        writers.forEach { it.join() }
        received.addAll(buffer.drain())
        assertEquals(2000, received.size)
        assertEquals(2000, received.toSet().size)
    }
}
