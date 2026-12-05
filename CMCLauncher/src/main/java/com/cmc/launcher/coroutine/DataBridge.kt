package com.cmc.launcher.coroutine

import kotlinx.coroutines.CompletableDeferred

/**
 * 数据桥接器，用于在协程之间传递一次性数据。
 * 基于 [CompletableDeferred] 实现，等待方挂起直到数据被提供。
 *
 * A data bridge for passing one-time data between coroutines.
 * Based on [CompletableDeferred]; the awaiting side suspends until data is provided.
 */
class DataBridge<T> {
    private val deferred = CompletableDeferred<T>()

    /** 挂起等待数据，直到数据被提供 / Suspend and wait for data until it is provided */
    suspend fun awaitData(): T {
        return deferred.await()
    }

    /** 提供数据（仅首次有效，重复调用会被忽略） / Provide data (only the first call is effective; subsequent calls are ignored) */
    fun provideData(value: T) {
        if (!deferred.isCompleted) {
            deferred.complete(value)
        }
    }
}
