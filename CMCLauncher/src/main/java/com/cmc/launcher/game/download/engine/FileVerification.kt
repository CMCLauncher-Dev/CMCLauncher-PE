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
) = coroutineScope {
    require(parallelism > 0)
    val next = AtomicInteger()
    List(minOf(size, parallelism)) {
        async(Dispatchers.IO) {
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
): Pair<List<T>, List<T>> {
    val results = BooleanArray(files.size)
    forEachFileIndex(files.size, parallelism) { index ->
        results[index] = valid(files[index])
    }

    val reusable = ArrayList<T>()
    val pending = ArrayList<T>()
    files.forEachIndexed { index, file ->
        if (results[index]) reusable.add(file) else pending.add(file)
    }
    return reusable to pending
}
