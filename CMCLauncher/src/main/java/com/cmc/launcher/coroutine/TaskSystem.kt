package com.cmc.launcher.coroutine

import com.cmc.launcher.keepalive.TaskKeepAlive
import com.cmc.launcher.utils.network.isInterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

object TaskSystem {
    private var scope = CoroutineScope(Dispatchers.Default)
    private val submitLock = Any()
    private val _tasksFlow: MutableStateFlow<List<Task>> = MutableStateFlow(emptyList())
    val tasksFlow = _tasksFlow.asStateFlow()

    private val allJobs = ConcurrentHashMap<String, Job>()
    private val allListeners = ConcurrentHashMap<String, () -> Unit>()

    fun submitTask(task: Task) {
        synchronized(submitLock) {
            if (_tasksFlow.value.any { it.id == task.id }) return
            // A cancelled task may still be completing; make sure the slot is free before re-registering.
            allJobs.remove(task.id)?.cancel()
            addTask(task)
            TaskKeepAlive.acquire()
            val job = scope.launch(task.dispatcher) {
                try {
                    task.updateStage(TaskStage.RUNNING)
                    task.task(this@launch, task)
                    task.updateStage(TaskStage.COMPLETED)
                } catch (th: Throwable) {
                    if (th is CancellationException || th.isInterruptedIOException()) return@launch
                    task.onError(th)
                } finally {
                    task.onFinally()
                }
            }
            allJobs[task.id] = job
            job.invokeOnCompletion {
                try {
                    onTaskEnded(task, job)
                } finally {
                    TaskKeepAlive.release()
                }
            }
        }
    }

    fun submitTask(task: Task, onEnded: () -> Unit) {
        putTaskEndedListener(taskId = task.id, onEnded = onEnded)
        submitTask(task)
    }

    fun putTaskEndedListener(taskId: String, onEnded: () -> Unit) {
        allListeners[taskId] = onEnded
    }

    fun removeTaskEndedListener(taskId: String) =
        allListeners.remove(taskId)

    private fun onTaskEnded(task: Task, job: Job?) {
        // 只清理仍属于这个协程实例的任务；同 id 被取消后重建时，旧协程的完成回调不能再动新任务。
        // Only clean up when this job is still the registered owner, so a reused id is not torn down
        // by the completion callback of an already-cancelled job.
        if (job != null && allJobs[task.id] !== job) return
        removeTask(task)
        runCatching {
            allListeners[task.id]?.invoke()
        }
        if (job == null) allJobs.remove(task.id) else allJobs.remove(task.id, job)
        removeTaskEndedListener(task.id)
    }

    private fun onTaskCanceled(task: Task, job: Job?) {
        scope.launch {
            task.onCancel()
        }
        onTaskEnded(task, job)
    }

    fun cancelTask(task: Task) {
        val job = allJobs[task.id]
        job?.cancel()
        onTaskCanceled(task, job)
    }

    fun cancelTask(id: String) {
        val task = _tasksFlow.value.find { it.id == id }
        val job = allJobs[id]
        job?.cancel()
        if (task != null) onTaskCanceled(task, job)
    }

    fun containsTask(task: Task) = _tasksFlow.value.contains(task)

    fun containsTask(id: String) = _tasksFlow.value.any { it.id == id }

    fun stopAll() {
        synchronized(submitLock) {
            scope.cancel()
            scope = CoroutineScope(Dispatchers.Default)
            _tasksFlow.update { emptyList() }
            allJobs.clear()
            allListeners.clear()
            TaskKeepAlive.reset()
        }
    }

    private fun addTask(task: Task) {
        _tasksFlow.update { it + task }
    }

    private fun removeTask(task: Task) {
        _tasksFlow.update { it - task }
    }
}
