package com.cmc.launcher.coroutine

import com.cmc.launcher.coroutine.TaskFlowExecutor.TaskPhase
import com.cmc.launcher.keepalive.TaskKeepAlive
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.isInterruptedIOException
import com.cmc.launcher.utils.string.getMessageOrToString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "TaskFlowExecutor"

/**
 * 任务流执行器，按阶段（Phase）顺序执行一系列任务。
 * 每个阶段包含一组 [TitledTask]，阶段内任务依次执行，阶段之间按添加顺序执行。
 * 支持同步执行（[executePhases]）和异步执行（[executePhasesAsync]），以及取消操作。
 *
 * A task flow executor that runs a series of tasks in phases, in order.
 * Each phase contains a group of [TitledTask]; tasks within a phase run sequentially,
 * and phases run in the order they were added.
 * Supports synchronous execution ([executePhases]), asynchronous execution ([executePhasesAsync]), and cancellation.
 */
class TaskFlowExecutor(
    private val scope: CoroutineScope
) {

    /**
     * 任务阶段，包含一组任务及阶段完成后的回调。
     *
     * A task phase, containing a group of tasks and a callback for after the phase completes.
     */
    data class TaskPhase(
        /** 阶段内的任务列表 / List of tasks in the phase */
        val tasks: List<TitledTask>,
        /** 阶段完成后的回调（可为空） / Callback after the phase completes (nullable) */
        val onComplete: (suspend () -> Unit)? = null
    )

    private val phases: MutableList<TaskPhase> = mutableListOf()

    private val _tasksFlow: MutableStateFlow<List<TitledTask>> = MutableStateFlow(emptyList())

    /** 当前阶段的任务列表（供 UI 观察） / Current phase's task list (for UI observation) */
    val tasksFlow = _tasksFlow.asStateFlow()

    private var job: Job? = null

    private var currentTaskJob: Job? = null

    private var currentPhaseIndex: Int = -1

    /** 获取下一个阶段，并推进阶段索引 / Get the next phase and advance the phase index */
    private fun getNextPhase(): TaskPhase? {
        currentPhaseIndex++
        return phases.getOrNull(currentPhaseIndex)
    }

    /** 添加一个阶段 / Add a single phase */
    fun addPhase(phase: TaskPhase) {
        phases.add(phase)
    }

    /** 批量添加多个阶段 / Add multiple phases at once */
    fun addPhases(phases: List<TaskPhase>) {
        this.phases.addAll(phases)
    }

    /**
     * 同步执行所有阶段。
     *
     * @param onComplete 所有阶段成功完成后的回调 / Callback after all phases complete successfully
     * @param onError 发生异常时的回调 / Callback when an exception occurs
     * @param onCancel 任务流被取消时的回调 / Callback when the task flow is cancelled
     */
    suspend fun executePhases(
        onComplete: () -> Unit = {},
        onError: (Throwable) -> Unit = {},
        onCancel: () -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        currentPhaseIndex = -1

        while (true) {
            try {
                ensureActive()
                val phase = getNextPhase() ?: break

                _tasksFlow.update { phase.tasks }

                for (task in phase.tasks) {
                    ensureActive()
                    task.task.updateStage(TaskStage.RUNNING)

                    val parentJob = coroutineContext[Job]
                    val taskJob = SupervisorJob(parentJob)
                    currentTaskJob = taskJob

                    try {
                        withContext(task.task.dispatcher + taskJob) {

                            coroutineScope {
                                try {

                                    task.task.task(this@coroutineScope, task.task)
                                } catch (e: CancellationException) {
                                    task.task.onCancel()
                                    throw e
                                } catch (e: Throwable) {
                                    task.task.onError(e)
                                    throw e
                                } finally {
                                    task.task.onFinally()
                                }
                            }
                        }
                        task.task.updateStage(TaskStage.COMPLETED)
                    } finally {

                        taskJob.cancel()
                        currentTaskJob = null
                    }
                }

                phase.onComplete?.invoke()
            } catch (th: Throwable) {
                if (th is CancellationException || th.isInterruptedIOException()) {
                    Logger.debug(TAG, "The current task flow has been cancelled. ${th.getMessageOrToString()}")
                    onCancel()
                } else {
                    Logger.warning(TAG, "An exception occurred while executing the task flow.", th)
                    onError(th)
                }
                return@withContext
            }
        }

        onComplete()
    }

    /**
     * 异步执行所有阶段（在 [scope] 中启动协程）。
     *
     * @param onStart 开始执行前的回调 / Callback before execution starts
     * @param onComplete 所有阶段成功完成后的回调 / Callback after all phases complete successfully
     * @param onError 发生异常时的回调 / Callback when an exception occurs
     * @param onCancel 任务流被取消时的回调 / Callback when the task flow is cancelled
     */
    fun executePhasesAsync(
        onStart: suspend () -> Unit = {},
        onComplete: () -> Unit = {},
        onError: (Throwable) -> Unit = {},
        onCancel: () -> Unit = {}
    ) {
        job = scope.launch(Dispatchers.IO) {

            TaskKeepAlive.acquire()
            try {
                onStart()
                executePhases(onComplete, onError, onCancel)
            } finally {
                TaskKeepAlive.release()
            }
        }
    }

    /** 是否正在执行 / Whether execution is in progress */
    fun isRunning(): Boolean = job != null

    /** 取消当前任务流，清理所有状态 / Cancel the current task flow and clean up all state */
    fun cancel() {

        currentTaskJob?.cancel()
        currentTaskJob = null

        job?.cancel()
        job = null

        _tasksFlow.update { emptyList() }
        currentPhaseIndex = -1
    }
}

/**
 * 构建一个任务阶段的辅助函数。
 * 通过 [builderAction] 以 DSL 方式向任务列表中添加任务。
 *
 * A helper function to build a task phase.
 * Adds tasks to the task list in a DSL style via [builderAction].
 */
fun buildPhase(
    onComplete: (suspend () -> Unit)? = null,
    builderAction: MutableList<TitledTask>.() -> Unit
): TaskPhase {
    val tasks: List<TitledTask> = buildList(builderAction = builderAction)
    return TaskPhase(
        tasks = tasks,
        onComplete = onComplete
    )
}
