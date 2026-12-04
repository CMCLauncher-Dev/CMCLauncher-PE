package com.cmc.launcher.game.control

import com.movtery.layer_controller.data.ButtonStyle
import com.movtery.layer_controller.data.JoystickStyle
import com.movtery.layer_controller.observable.ObservableButtonStyle
import com.movtery.layer_controller.observable.ObservableJoystickStyle
import com.movtery.layer_controller.utils.loadButtonStyle
import com.movtery.layer_controller.utils.loadJoystickStyle
import com.movtery.layer_controller.utils.saveToStyleFile
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "StyleCabinet"

/**
 * 风格柜中的风格条目（密封接口）。
 *
 * 表示一个已保存的风格文件，分为按钮风格与摇杆风格两种。
 *
 * A style item in the style cabinet (sealed interface).
 *
 * Represents a saved style file, either a button style or a joystick style.
 */
sealed interface CabinetStyleItem {

    // 风格文件
    // The style file
    val file: File

    // 风格名称
    // The style name
    val name: String

    /**
     * 按钮风格条目。
     *
     * Button style item.
     */
    data class Button(
        override val file: File,
        val style: ObservableButtonStyle
    ) : CabinetStyleItem {
        override val name: String get() = style.name
    }

    /**
     * 摇杆风格条目。
     *
     * Joystick style item.
     */
    data class Joystick(
        override val file: File,
        val style: ObservableJoystickStyle
    ) : CabinetStyleItem {
        override val name: String get() = style.name
    }
}

/**
 * 风格柜状态：管理按钮与摇杆风格的加载、收藏、保存与删除。
 *
 * 风格文件分别存放在布局目录下的 `styles/controls` 与 `styles/joystick` 子目录中，
 * 所有条目通过 [items] 以响应式流的形式对外暴露。
 *
 * Style cabinet state: manages loading, favoriting, saving and deleting
 * button and joystick styles.
 *
 * Style files are stored in the `styles/controls` and `styles/joystick`
 * subdirectories under the layout directory, and all items are exposed
 * reactively via [items].
 */
class StyleCabinetState {
    // IO 协程作用域，用于执行文件读写等耗时操作
    // IO coroutine scope, used for time-consuming file read/write operations
    private val scope = CoroutineScope(Dispatchers.IO)

    // 按钮风格目录
    // Button style directory
    private val dirControls = File(PathManager.DIR_CONTROL_LAYOUTS, "styles/controls")

    // 摇杆风格目录
    // Joystick style directory
    private val dirJoystick = File(PathManager.DIR_CONTROL_LAYOUTS, "styles/joystick")

    // 风格条目列表（内部可变流）
    // Style item list (internal mutable flow)
    private val _items = MutableStateFlow<List<CabinetStyleItem>>(emptyList())
    // 风格条目列表（对外只读流）
    // Style item list (read-only flow exposed externally)
    val items = _items.asStateFlow()

    /**
     * 加载所有风格文件：分别扫描按钮与摇杆目录，
     * 将新加载的条目与已有条目合并（按 uuid 去重）后排序更新。
     *
     * Loads all style files: scans the button and joystick directories,
     * merges newly loaded items with existing ones (deduplicated by uuid)
     * and updates the sorted list.
     */
    fun load() {
        scope.launch {
            val buttons = loadItems(dirControls) { file ->
                CabinetStyleItem.Button(file, ObservableButtonStyle(loadButtonStyle(file)))
            }
            val joysticks = loadItems(dirJoystick) { file ->
                CabinetStyleItem.Joystick(file, ObservableJoystickStyle(loadJoystickStyle(file)))
            }
            _items.update { old ->

                val loaded = buttons + joysticks
                sortItems(loaded.filterNot { item -> old.any { sameIdentity(it, item) } } + old)
            }
        }
    }

    /**
     * 判断指定 uuid 的风格是否已存在。
     *
     * Checks whether a style with the given uuid already exists.
     *
     * @param isJoystick 是否为摇杆风格
     * @param uuid 风格 uuid
     */
    fun exists(isJoystick: Boolean, uuid: String): Boolean {
        return _items.value.any { item ->
            when (item) {
                is CabinetStyleItem.Button -> !isJoystick && item.style.uuid == uuid
                is CabinetStyleItem.Joystick -> isJoystick && item.style.uuid == uuid
            }
        }
    }

    /**
     * 收藏按钮风格：保存为文件并加入条目列表。
     *
     * Favorites a button style: saves it to a file and adds it to the item list.
     */
    fun favorite(style: ButtonStyle, onResult: (Boolean) -> Unit = {}) {
        launchFavorite(onResult) {
            val file = style.saveToStyleFile(dirControls)
            CabinetStyleItem.Button(file, ObservableButtonStyle(style))
        }
    }

    /**
     * 收藏摇杆风格：保存为文件并加入条目列表。
     *
     * Favorites a joystick style: saves it to a file and adds it to the item list.
     */
    fun favorite(style: JoystickStyle, onResult: (Boolean) -> Unit = {}) {
        launchFavorite(onResult) {
            val file = style.saveToStyleFile(dirJoystick)
            CabinetStyleItem.Joystick(file, ObservableJoystickStyle(style))
        }
    }

    /**
     * 保存指定条目到其风格文件。
     *
     * Saves the given item to its style file.
     */
    fun save(item: CabinetStyleItem) {
        scope.launch {
            runCatching {
                when (item) {
                    is CabinetStyleItem.Button -> item.style.pack().saveToStyleFile(dirControls)
                    is CabinetStyleItem.Joystick -> item.style.pack().saveToStyleFile(dirJoystick)
                }
            }.onFailure { e ->
                Logger.warning(TAG, "Failed to save style file! file = ${item.file}", e)
            }
        }
    }

    /**
     * 删除指定条目及其风格文件。
     *
     * Deletes the given item and its style file.
     */
    fun delete(item: CabinetStyleItem) {
        scope.launch {
            runCatching {
                item.file.delete()
            }.onSuccess {
                _items.update { old -> old.filterNot { it == item } }
            }.onFailure { e ->
                Logger.warning(TAG, "Failed to delete style file! file = ${item.file}", e)
            }
        }
    }

    /**
     * 执行收藏操作：保存风格文件，成功后更新条目列表（按 uuid 去重并排序），
     * 并在主线程回调 [onResult]。
     *
     * Performs a favorite operation: saves the style file, updates the item list
     * on success (deduplicated by uuid and sorted), and invokes [onResult] on
     * the main thread.
     */
    private fun launchFavorite(
        onResult: (Boolean) -> Unit,
        block: suspend () -> CabinetStyleItem
    ) {
        scope.launch {
            val result = runCatching { block() }
            if (result.isSuccess) {
                val newItem = result.getOrThrow()
                _items.update { old ->
                    sortItems(old.filterNot { sameIdentity(it, newItem) } + newItem)
                }
            } else {
                Logger.warning(TAG, "Failed to favorite style!", result.exceptionOrNull())
            }
            withContext(Dispatchers.Main) {
                onResult(result.isSuccess)
            }
        }
    }

    /**
     * 从指定目录加载所有 JSON 风格文件，加载失败的条目会被跳过并记录日志。
     *
     * Loads all JSON style files from the given directory; failed entries are
     * skipped and logged.
     */
    private fun loadItems(
        dir: File,
        create: (File) -> CabinetStyleItem
    ): List<CabinetStyleItem> {
        val files = dir.listFiles()
            ?.filter { it.isFile && it.exists() && it.extension.equals("json", true) }
            ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                create(file)
            }.onFailure { e ->
                Logger.warning(TAG, "Failed to load style file! file = $file", e)
            }.getOrNull()
        }
    }

    /**
     * 判断两个条目是否具有相同身份（同类型且 uuid 相同）。
     *
     * Checks whether two items share the same identity (same type and uuid).
     */
    private fun sameIdentity(a: CabinetStyleItem, b: CabinetStyleItem): Boolean {
        return when {
            a is CabinetStyleItem.Button && b is CabinetStyleItem.Button ->
                a.style.uuid == b.style.uuid
            a is CabinetStyleItem.Joystick && b is CabinetStyleItem.Joystick ->
                a.style.uuid == b.style.uuid
            else -> false
        }
    }

    /**
     * 排序条目：摇杆风格排在按钮风格之后，同类型内按名称排序。
     *
     * Sorts items: joystick styles come after button styles, and within the
     * same type they are sorted by name.
     */
    private fun sortItems(items: List<CabinetStyleItem>): List<CabinetStyleItem> {
        return items.sortedWith(
            compareBy({ it is CabinetStyleItem.Joystick }, { it.name })
        )
    }
}
