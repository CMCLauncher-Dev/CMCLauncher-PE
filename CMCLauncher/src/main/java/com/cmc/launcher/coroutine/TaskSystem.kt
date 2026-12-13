package com.cmc.launcher.coroutine

import com.cmc.launcher.keepalive.TaskKeepAlive
import com.cmc.launcher.utils.network.isInterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object TaskSystem {
    private var scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val submitLock = Any()
    private val _tasksFlow: MutableStateFlow<List<Task>> = MutableStateFlow(emptyList())
    val tasksFlow = _tasksFlow.asStateFlow()

    private val allJobs = mutableMapOf<String, Job>()
    private val allListeners = mutableMapOf<String, () -> Unit>()

    fun submitTask(task: Task) = register(task, null)

    fun submitTask(task: Task, onEnded: () -> Unit) = register(task, onEnded)

    private fun register(task: Task, listener: (() -> Unit)?) {
        val job = synchronized(submitLock) {
            if (task.id in allJobs) return
            // 注册完成再运行，避免立即结束的任务先于注册回调。
            // Publish ownership before a fast task can finish.
            val owner = scope
            val pending = owner.launch(task.dispatcher, start = CoroutineStart.LAZY) {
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
            allJobs[task.id] = pending
            if (listener != null) allListeners[task.id] = listener
            TaskKeepAlive.acquire()
            pending.invokeOnCompletion { cause ->
                // 清理临时文件后再允许同编号重试，避免误删新下载。
                // Finish cancellation cleanup before a retry can reuse the same files.
                if (cause is CancellationException) runCatching { task.onCancel() }
                val ended = synchronized(submitLock) {
                    if (owner !== scope) return@invokeOnCompletion
                    TaskKeepAlive.release()
                    if (allJobs[task.id] !== pending) return@invokeOnCompletion
                    allJobs.remove(task.id)
                    val callback = allListeners.remove(task.id)
                    _tasksFlow.update { it - task }
                    callback
                }
                // 锁外回调可安全地重新提交同一编号。
                // Callbacks may resubmit the same ID after ownership has been released.
                runCatching { ended?.invoke() }
            }
            _tasksFlow.update { it + task }
            pending
        }
        job.start()
    }

    fun putTaskEndedListener(taskId: String, onEnded: () -> Unit) {
        synchronized(submitLock) { allListeners[taskId] = onEnded }
    }

    fun removeTaskEndedListener(taskId: String) =
        synchronized(submitLock) { allListeners.remove(taskId) }

    fun cancelTask(task: Task) {
        val job = synchronized(submitLock) {
            if (_tasksFlow.value.none { it === task }) return
            allJobs[task.id]
        }
        job?.cancel()
    }

    fun cancelTask(id: String) {
        val job = synchronized(submitLock) { allJobs[id] }
        job?.cancel()
    }

    fun containsTask(task: Task) = containsTask(task.id)

    fun containsTask(id: String) = _tasksFlow.value.any { it.id == id }

    fun stopAll() {
        val previous = synchronized(submitLock) {
            val old = scope
            scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            allJobs.clear()
            allListeners.clear()
            TaskKeepAlive.reset()
            _tasksFlow.value = emptyList()
            old
        }
        previous.cancel()
    }
}
