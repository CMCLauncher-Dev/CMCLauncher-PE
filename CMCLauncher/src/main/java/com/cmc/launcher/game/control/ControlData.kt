package com.cmc.launcher.game.control

import com.movtery.layer_controller.observable.ObservableControlLayout
import java.io.File

/**
 * 触控布局（按键映射）数据。
 *
 * 描述一个触控布局文件及其解析后的可观察布局对象，
 * 并标记该布局是否受当前环境支持。
 *
 * Touch control layout data.
 *
 * Describes a control layout file together with its parsed observable
 * layout object, and flags whether the layout is supported in the current
 * environment.
 *
 * @property file 布局文件
 * @property controlLayout 解析后的可观察布局对象
 * @property isSupport 是否受支持（默认 true）
 */
data class ControlData(
    val file: File,
    val controlLayout: ObservableControlLayout,
    val isSupport: Boolean = true
)
