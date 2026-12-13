package com.cmc.launcher.coroutine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// 先登记再调度，等待者也会跟随被替换的刷新任务。
// Register before dispatch and follow replacements while waiting for startup data.
internal class RefreshQueue(private val scope: CoroutineScope) {
    private val mutex = Mutex()
    @Volatile private var latest: Job? = null

    @Synchronized
    fun submit(block: suspend () -> Unit) {
        val previous = latest
        val next = scope.launch(start = CoroutineStart.LAZY) {
            mutex.withLock { block() }
        }
        latest = next
        previous?.cancel()
        next.start()
    }

    suspend fun awaitLatest() {
        do {
            val observed = latest ?: return
            observed.join()
        } while (observed !== latest)
    }
}
