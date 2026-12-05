package com.cmc.launcher.coroutine

import com.cmc.launcher.ui.AndroidStringText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * 后台任务封装类，用于在协程中执行可观察的异步操作。
 * 提供阶段（stage）、进度（progress）、消息（message）和速率（rateBytesPerSec）等可观察状态，
 * 以及错误、完成和取消回调。
 *
 * A wrapper class for background tasks, used to execute observable asynchronous operations in coroutines.
 * Provides observable states such as stage, progress, message, and rateBytesPerSec,
 * along with error, completion, and cancellation callbacks.
 */
class Task private constructor(
    /** 任务唯一标识 / Unique task identifier */
    val id: String,
    /** 任务执行的协程调度器 / Coroutine dispatcher for task execution */
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** 任务主体逻辑 / The main task logic */
    val task: suspend CoroutineScope.(Task) -> Unit,
    /** 任务出错时的回调 / Callback invoked when the task encounters an error */
    val onError: suspend (Throwable) -> Unit = {},
    /** 任务结束（无论成功或失败）时的回调 / Callback invoked when the task finishes (success or failure) */
    val onFinally: () -> Unit = {},
    /** 任务被取消时的回调 / Callback invoked when the task is cancelled */
    val onCancel: () -> Unit = {}
) {
    private val _stage = MutableStateFlow(TaskStage.PREPARING)

    /** 当前任务阶段 / Current task stage */
    val stage = _stage.asStateFlow()

    private val _progress = MutableStateFlow(-1f)

    /** 任务进度（-1 表示不确定，0~1 表示百分比） / Task progress (-1 for indeterminate, 0~1 for percentage) */
    val progress = _progress.asStateFlow()

    private val _message = MutableStateFlow<AndroidStringText?>(null)

    /** 当前状态消息 / Current status message */
    val message = _message.asStateFlow()

    private val _rateBytesPerSec = MutableStateFlow<Long?>(null)

    /** 当前传输速率（字节/秒） / Current transfer rate (bytes per second) */
    val rateBytesPerSec = _rateBytesPerSec.asStateFlow()

    /** 更新任务阶段 / Update the task stage */
    fun updateStage(state: TaskStage) {
        this._stage.update { state }
    }

    /** 更新任务进度，值会被限制在 -1f 到 1f 之间 / Update task progress, value is clamped between -1f and 1f */
    fun updateProgress(percentage: Float) {
        this._progress.update {
            (percentage.takeIf { it.isFinite() } ?: 0f).coerceIn(-1f, 1f)
        }
    }

    /** 更新状态消息 / Update the status message */
    fun updateMessage(text: AndroidStringText?) {
        this._message.update { text }
    }

    /** 更新传输速率 / Update the transfer rate */
    fun updateSpeed(bytes: Long) {
        this._rateBytesPerSec.update { bytes.takeIf { it >= 0L } }
    }

    /** 清除传输速率 / Clear the transfer rate */
    fun clearSpeed() {
        this._rateBytesPerSec.update { null }
    }

    override fun equals(other: Any?): Boolean = other is Task && other.id == this.id

    override fun hashCode(): Int = id.hashCode()

    companion object {
        /**
         * 创建一个新的 Task 实例。
         * 若未指定 id，则自动生成随机 UUID。
         *
         * Creates a new Task instance.
         * If no id is specified, a random UUID is generated automatically.
         */
        fun runTask(
            id: String? = null,
            dispatcher: CoroutineDispatcher = Dispatchers.Default,
            task: suspend CoroutineScope.(Task) -> Unit,
            onError: suspend (Throwable) -> Unit = {},
            onFinally: () -> Unit = {},
            onCancel: () -> Unit = {}
        ): Task =
            Task(
                id = id ?: getRandomID(),
                dispatcher = dispatcher,
                task = task,
                onError = onError,
                onFinally = onFinally,
                onCancel = onCancel
            )

        private fun getRandomID(): String = UUID.randomUUID().toString()
    }
}
