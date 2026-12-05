package com.cmc.launcher.coroutine

/**
 * 任务阶段枚举，表示任务当前所处的生命周期状态。
 *
 * Task stage enum, representing the current lifecycle state of a task.
 */
enum class TaskStage {

    /** 准备中（任务已创建但尚未开始执行） / Preparing (task created but not yet started) */
    PREPARING,

    /** 运行中 / Running */
    RUNNING,

    /** 已完成 / Completed */
    COMPLETED
}
