package com.cmc.launcher.coroutine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 合并 6 个 Flow 的扩展函数。
 * 当任一 Flow 发出新值时，使用 [transform] 将 6 个 Flow 的最新值组合为新的值。
 *
 * Extension function to combine 6 Flows.
 * When any Flow emits a new value, combines the latest values of all 6 Flows using [transform].
 */
@Suppress("UNCHECKED_CAST")
inline fun <T1, T2, T3, T4, T5, T6, R> combine(
    flow1: Flow<T1>,
    flow2: Flow<T2>,
    flow3: Flow<T3>,
    flow4: Flow<T4>,
    flow5: Flow<T5>,
    flow6: Flow<T6>,
    crossinline transform: suspend (T1, T2, T3, T4, T5, T6) -> R
): Flow<R> {
    return combine(flow1, flow2, flow3, flow4, flow5, flow6) { args: Array<*> ->
        transform(
            args[0] as T1,
            args[1] as T2,
            args[2] as T3,
            args[3] as T4,
            args[4] as T5,
            args[5] as T6
        )
    }
}

/**
 * 合并 11 个 Flow 的扩展函数。
 * 当任一 Flow 发出新值时，使用 [transform] 将 11 个 Flow 的最新值组合为新的值。
 *
 * Extension function to combine 11 Flows.
 * When any Flow emits a new value, combines the latest values of all 11 Flows using [transform].
 */
@Suppress("UNCHECKED_CAST")
inline fun <T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, R> combine(
    flow1: Flow<T1>,
    flow2: Flow<T2>,
    flow3: Flow<T3>,
    flow4: Flow<T4>,
    flow5: Flow<T5>,
    flow6: Flow<T6>,
    flow7: Flow<T7>,
    flow8: Flow<T8>,
    flow9: Flow<T9>,
    flow10: Flow<T10>,
    flow11: Flow<T11>,
    crossinline transform: suspend (T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11) -> R
): Flow<R> {
    return combine(
        flow1, flow2, flow3, flow4, flow5, flow6, flow7, flow8, flow9, flow10, flow11
    ) { args: Array<*> ->
        transform(
            args[0] as T1,
            args[1] as T2,
            args[2] as T3,
            args[3] as T4,
            args[4] as T5,
            args[5] as T6,
            args[6] as T7,
            args[7] as T8,
            args[8] as T9,
            args[9] as T10,
            args[10] as T11
        )
    }
}
