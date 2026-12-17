package com.cmc.launcher.game.download.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicInteger

internal suspend fun forEachFileIndex(
    size: Int,
    parallelism: Int,
    action: suspend (Int) -> Unit
) = forEachFileIndexWithWorker(size, parallelism) { action }

private suspend fun forEachFileIndexWithWorker(
    size: Int,
    parallelism: Int,
    createWorker: () -> (suspend (Int) -> Unit)
) = coroutineScope {
    require(parallelism > 0)
    val next = AtomicInteger()
    List(minOf(size, parallelism)) {
        async(Dispatchers.IO) {
            val action = createWorker()
            while (true) {
                ensureActive()
                val index = next.getAndIncrement()
                if (index >= size) break
                action(index)
            }
        }
    }.awaitAll()
    Unit
}

internal suspend fun <T> partitionFiles(
    files: List<T>,
    parallelism: Int,
    valid: (T) -> Boolean
): Pair<List<T>, List<T>> = partitionFilesWithWorker(files, parallelism) { valid }

internal suspend fun <T> partitionFilesWithWorker(
    files: List<T>,
    parallelism: Int,
    createWorker: () -> (T) -> Boolean
): Pair<List<T>, List<T>> {
    val results = BooleanArray(files.size)
    forEachFileIndexWithWorker(files.size, parallelism) {
        val valid = createWorker()
        val action: suspend (Int) -> Unit = { index -> results[index] = valid(files[index]) }
        action
    }

    val reusable = ArrayList<T>()
    val pending = ArrayList<T>()
    files.forEachIndexed { index, file ->
        if (results[index]) reusable.add(file) else pending.add(file)
    }
    return reusable to pending
}
