package com.cmc.launcher.coroutine

import androidx.annotation.Keep
import com.cmc.launcher.ui.AndroidStringText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 任务日志输出器，用于在任务执行过程中收集并展示日志行。
 * 日志行数受 [maxLines] 限制，超出部分会被截断（仅保留最近的内容）。
 * 通过 [holder] 发布到 UI 层进行展示。
 *
 * A task log output collector, used to collect and display log lines during task execution.
 * The number of log lines is limited by [maxLines]; excess lines are truncated (only the most recent are kept).
 * Published to the UI layer via [holder] for display.
 */
@Keep
class TaskLogOutput(
    /** 日志持有者，用于将日志发布到 UI / Log holder, used to publish logs to the UI */
    private val holder: MutableStateFlow<TaskLogOutput?>,
    /** 日志标题 / Log title */
    val title: AndroidStringText,
    /** 最大保留行数 / Maximum number of lines to retain */
    private val maxLines: Int = DEFAULT_MAX_LINES
) {
    private val _lines = MutableStateFlow<List<String>>(emptyList())

    /** 日志行列表 / List of log lines */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _active = MutableStateFlow(false)

    /** 是否处于活动状态 / Whether the output is active */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private var published = false

    /** 开始收集日志（清空已有内容并标记为活动） / Start collecting logs (clears existing content and marks as active) */
    fun start() {
        _lines.update { emptyList() }
        _active.update { true }
    }

    /** 停止收集日志 / Stop collecting logs */
    fun stop() {
        _active.update { false }
    }

    /** 追加一行日志 / Append a single log line */
    fun appendLine(line: String) {
        appendLines(listOf(line))
    }

    /** 追加多行日志，超出 maxLines 的部分会被截断 / Append multiple log lines; lines exceeding maxLines are truncated */
    fun appendLines(lines: List<String>) {
        if (lines.isEmpty()) return
        _lines.update { current -> (current + lines).takeLast(maxLines) }
        publishIfNeeded()
    }

    /** 如果尚未发布且存在日志内容，则发布到 holder / Publish to holder if not yet published and log content exists */
    private fun publishIfNeeded() {
        if (published || _lines.value.isEmpty()) return
        published = true
        holder.value = this
    }

    companion object {

        /** 默认最大保留行数 / Default maximum number of lines to retain */
        const val DEFAULT_MAX_LINES = 256
    }
}

/**
 * 在协程中创建并管理 TaskLogOutput 的生命周期。
 * 执行 [block] 时传入已启动的日志输出器，执行结束后自动停止并清理。
 *
 * Creates and manages the lifecycle of a TaskLogOutput within a coroutine.
 * Passes a started log output to [block]; automatically stops and cleans up after execution.
 */
suspend fun <R> withTaskLogOutput(
    holder: MutableStateFlow<TaskLogOutput?>,
    title: AndroidStringText,
    block: suspend (TaskLogOutput) -> R
): R {
    val output = TaskLogOutput(holder, title).also { it.start() }
    try {
        return block(output)
    } finally {
        output.stop()
        holder.compareAndSet(output, null)
    }
}
