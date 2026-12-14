package com.cmc.launcher.game.download.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LibraryDownloadPlanTest {
    private val plan = LibraryDownloadPlan()
    private val urls = listOf("https://example.invalid/first")
    private val file = File("libraries/first.jar")

    @Test
    fun repeatedAbsoluteTargetKeepsFirstTaskAndOrder() {
        plan.add(urls, "first", file, 42, false)
        val second = File("other/first.jar")
        plan.add(urls, null, second, 30)
        repeat(5000) {
            plan.add(listOf("other"), "later", file.absoluteFile, 12)
        }
        val tasks = plan.start()
        assertEquals(listOf(file, second), tasks.map { it.targetFile })
        val first = tasks.first()
        assertEquals(urls, first.urls)
        assertEquals("first", first.sha1)
        assertEquals(42L, first.size)
        assertFalse(first.isDownloadable)
    }

    @Test
    fun filteredClientCanBeAddedAtTheEnd() {
        val client = File("game-client.jar")
        plan.add(urls, null, client, 1)
        plan.add(urls, null, file, 2)
        val visited = mutableListOf<File>()
        plan.remove {
            visited.add(it.targetFile)
            it.targetFile.name.endsWith("-client.jar")
        }
        plan.add(urls, "new", client, 3)
        val tasks = plan.start()
        assertEquals(listOf(client, file), visited)
        assertEquals(listOf(file, client), tasks.map { it.targetFile })
        assertEquals("new", tasks.last().sha1)
    }

    @Test
    fun startingEvenAnEmptyPlanBlocksFurtherChanges() {
        assertEquals(0, plan.start().size)
        assertThrows(IllegalStateException::class.java) { plan.add(urls, null, file, 1) }
        assertThrows(IllegalStateException::class.java) { plan.remove { true } }
    }

    @Test
    fun failedCreationDoesNotReserveThePath() {
        assertThrows(IllegalArgumentException::class.java) { plan.add(emptyList(), null, file, 1) }
        plan.add(urls, null, file, 2)
        val first = plan.start().single()
        assertEquals(2L, first.size)
        assertEquals(first, plan.start().single())
    }

    @Test
    fun concurrentRequestsKeepOneConsistentTaskPerPath() {
        val workers = 8
        val barrier = CyclicBarrier(workers)
        val pool = Executors.newFixedThreadPool(workers)
        val targets = List(512) { File("libraries/$it.jar") }
        try {
            val jobs = List(workers) { worker ->
                pool.submit {
                    barrier.await(15, TimeUnit.SECONDS)
                    for (target in targets) {
                        plan.add(urls, worker.toString(), target, worker.toLong())
                    }
                }
            }
            jobs.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        val tasks = plan.start()
        assertEquals(targets, tasks.map { it.targetFile })
        tasks.forEach { assertEquals(it.size.toString(), it.sha1) }
    }
}
