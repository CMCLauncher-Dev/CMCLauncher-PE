package com.cmc.launcher.coroutine

import androidx.annotation.DrawableRes
import com.cmc.launcher.ui.AndroidStringText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * 带标题的任务，用于在 UI 中展示任务名称和运行图标。
 *
 * A task with a title, used to display the task name and running icon in the UI.
 */
data class TitledTask(
    /** 任务标题 / Task title */
    val title: AndroidStringText,
    /** 运行中显示的图标资源 / Icon resource shown while running */
    @field:DrawableRes
    val runningIcon: Int? = null,
    /** 关联的后台任务 / The associated background task */
    val task: Task
)

/**
 * 向任务列表中添加一个新任务（自动创建 Task 实例）。
 *
 * Adds a new task to the task list (automatically creates a Task instance).
 */
fun MutableList<TitledTask>.addTask(
    title: AndroidStringText,
    @DrawableRes
    icon: Int? = null,
    id: String? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    action: suspend CoroutineScope.(Task) -> Unit
) {
    add(
        TitledTask(
            title = title,
            runningIcon = icon,
            task = Task.runTask(id = id, dispatcher = dispatcher, task = action)
        )
    )
}

/**
 * 向任务列表中添加一个已有的 Task。
 *
 * Adds an existing Task to the task list.
 */
fun MutableList<TitledTask>.addTask(
    title: AndroidStringText,
    @DrawableRes
    icon: Int? = null,
    task: Task
) {
    add(
        TitledTask(
            title = title,
            runningIcon = icon,
            task = task
        )
    )
}
