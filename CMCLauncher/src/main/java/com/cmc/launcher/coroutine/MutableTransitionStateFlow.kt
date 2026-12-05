package com.cmc.launcher.coroutine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * 可变的过渡状态流，在普通 StateFlow 的基础上额外提供 [changes] 流，
 * 用于观察每次值变化时的旧值与新值（[Transition]）。
 *
 * A mutable transition state flow that, on top of a regular StateFlow,
 * provides an additional [changes] flow to observe the old and new values ([Transition]) on each change.
 */
class MutableTransitionStateFlow<T>(initial: T?) {

    /**
     * 值过渡记录，包含变化前的旧值 [old] 和变化后的新值 [new]。
     *
     * A value transition record, containing the old value [old] before the change
     * and the new value [new] after the change.
     */
    data class Transition<T>(
        val old: T?,
        val new: T
    )

    private val internal = MutableStateFlow(initial)
    private var lastValue: T? = initial

    /** 当前值 / Current value */
    val value
        get () = internal.value

    /** 只读状态流 / Read-only state flow */
    val stateFlow: StateFlow<T?> = internal.asStateFlow()

    /** 值变化流，每次值变化时发出一个 [Transition] / Change flow, emits a [Transition] on each value change */
    val changes: Flow<Transition<T>> = internal
        .filterNotNull()
        .map { new ->
            val transition = Transition(lastValue, new)
            lastValue = new
            transition
        }

    /** 设置新值 / Set a new value */
    fun set(value: T) {
        internal.value = value
    }
}
