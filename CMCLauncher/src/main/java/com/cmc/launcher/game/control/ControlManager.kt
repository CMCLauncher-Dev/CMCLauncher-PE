package com.cmc.launcher.game.control

import android.content.Context
import com.movtery.layer_controller.layout.ControlLayout
import com.movtery.layer_controller.layout.loadLayoutFromFile
import com.movtery.layer_controller.layout.loadLayoutFromFileUncheck
import com.movtery.layer_controller.layout.loadLayoutFromString
import com.movtery.layer_controller.observable.ObservableControlLayout
import com.movtery.layer_controller.utils.newRandomFileName
import com.movtery.layer_controller.utils.saveToFile
import com.cmc.launcher.context.copyAssetFile
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.utils.file.readString
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.InputStream

private const val TAG = "ControlManager"

/**
 * 触控布局（按键映射）管理器。
 *
 * 负责加载、选择、保存、删除与导入触控布局文件，
 * 并在布局目录为空时解压内置的默认布局。
 * 所有布局数据通过 [dataList] 以响应式流的形式对外暴露。
 *
 * Touch control layout manager.
 *
 * Responsible for loading, selecting, saving, deleting and importing
 * control layout files, and unpacking the built-in default layout when the
 * layout directory is empty. All layout data is exposed reactively via
 * [dataList].
 */
object ControlManager {
    // IO 协程作用域，用于执行文件读写等耗时操作
    // IO coroutine scope, used for time-consuming file read/write operations
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()

    // 布局数据列表（内部可变流）
    // Layout data list (internal mutable flow)
    private val _dataList = MutableStateFlow<List<ControlData>>(emptyList())
    // 布局数据列表（对外只读流）
    // Layout data list (read-only flow exposed externally)
    val dataList = _dataList.asStateFlow()

    // 当前正在执行的刷新任务
    // The currently running refresh job
    private var currentJob: Job? = null

    // 当前选中的布局（内部可变流）
    // Currently selected layout (internal mutable flow)
    private val _selectedLayout = MutableStateFlow<ControlData?>(null)

    // 当前选中的布局（对外只读流）
    // Currently selected layout (read-only flow exposed externally)
    val selectedLayout = _selectedLayout.asStateFlow()

    // 是否正在刷新（内部可变流）
    // Whether a refresh is in progress (internal mutable flow)
    private val _isRefreshing = MutableStateFlow(false)

    // 是否正在刷新（对外只读流）
    // Whether a refresh is in progress (read-only flow exposed externally)
    val isRefreshing = _isRefreshing.asStateFlow()

    // 生成一个新的随机命名的布局文件路径
    // Generates a new randomly-named layout file path
    private fun getNewRandomFile() = File(PathManager.DIR_CONTROL_LAYOUTS, "${newRandomFileName()}.json")

    /**
     * 检查布局目录，若为空则解压默认布局，然后刷新布局列表。
     *
     * Checks the layout directory; unpacks the default layout if it is empty,
     * then refreshes the layout list.
     */
    fun checkDefaultAndRefresh(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            refreshMutex.withLock {
                val directory = PathManager.DIR_CONTROL_LAYOUTS
                val files = directory.listFiles() ?: return@withLock
                if (files.none(::isLayoutFile)) {
                    unpackDefaultControl(appContext)
                }
            }
            refresh()
        }
    }

    /**
     * 刷新布局列表：重新扫描布局目录，加载所有 JSON 布局文件，
     * 并按名称排序后更新 [dataList]，最后校验设置项。
     *
     * Refreshes the layout list: rescans the layout directory, loads all JSON
     * layout files, sorts them by name and updates [dataList], then validates
     * the settings.
     */
    @Synchronized
    fun refresh() {
        currentJob?.cancel()
        currentJob = scope.launch {
            refreshMutex.withLock {
                _isRefreshing.value = true
                try {
                    val files = PathManager.DIR_CONTROL_LAYOUTS.listFiles() ?: return@withLock
                    val layouts = files.mapNotNull { file ->
                        currentCoroutineContext().ensureActive()
                        if (isLayoutFile(file)) loadControl(file) else null
                    }.sortedBy {
                        if (it.isSupport) it.controlLayout.info.name.default else it.file.name
                    }
                    currentCoroutineContext().ensureActive()
                    _dataList.value = layouts
                    checkSettings()
                } finally {
                    _isRefreshing.value = false
                }
            }
        }
    }

    private fun isLayoutFile(file: File): Boolean =
        file.isFile && file.extension.equals("json", true)

    private fun loadControl(file: File): ControlData? {
        var isSupport = true
        val layout: ControlLayout = try {
            loadLayoutFromFile(file)
        } catch (_: IllegalArgumentException) {
            isSupport = false
            runCatching {
                loadLayoutFromFileUncheck(file)
            }.onFailure { error ->
                Logger.warning(TAG, "Failed to load control layout! file = $file", error)
            }.getOrNull() ?: return null
        } catch (error: Exception) {
            Logger.warning(TAG, "Failed to load control layout! file = $file", error)
            return null
        }
        return ControlData(file, ObservableControlLayout(layout), isSupport)
    }

    /**
     * 校验设置项：根据设置中保存的布局文件名查找对应布局，
     * 若不存在则回退到第一个受支持的布局并更新设置。
     *
     * Validates the settings: looks up the layout by the name saved in settings;
     * if not found, falls back to the first supported layout and updates settings.
     */
    private fun checkSettings() {
        val setting = AllSettings.controlLayout.getValue()

        val layout = _dataList.value.find { it.file.name == setting && it.isSupport }
            ?: dataList.value.firstOrNull { it.isSupport }
                ?.also { AllSettings.controlLayout.save(it.file.name) }

        if (layout == null) {
            AllSettings.controlLayout.reset()
        }

        _selectedLayout.update { layout }
    }

    /**
     * 解压内置的默认布局文件到布局目录。
     *
     * Unpacks the built-in default layout file into the layout directory.
     */
    private fun unpackDefaultControl(context: Context) {
        try {
            val file = getNewRandomFile()
            context.copyAssetFile(fileName = "default_layout.json", output = file, overwrite = false)
        } catch (e: Exception) {
            Logger.warning(TAG, "Failed to unpack default control layout", e)
        }
    }

    /**
     * 选择指定布局并保存到设置中。
     *
     * Selects the given layout and saves it to settings.
     */
    fun selectControl(data: ControlData) {
        if (!data.file.exists() || !data.isSupport) return
        AllSettings.controlLayout.save(data.file.name)
        _selectedLayout.update { data }
    }

    /**
     * 删除指定布局文件并刷新列表。
     *
     * Deletes the given layout file and refreshes the list.
     */
    fun deleteControl(data: ControlData) {
        scope.launch(Dispatchers.IO) {
            if (!data.file.exists()) return@launch
            FileUtils.deleteQuietly(data.file)
            refresh()
        }
    }

    /**
     * 保存指定布局到文件，保存失败时通过 [submitError] 回调。
     *
     * Saves the given layout to file; reports failure via [submitError].
     */
    fun saveControl(
        data: ControlData,
        submitError: (Exception) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            if (!data.file.exists()) {
                refresh()
                return@launch
            }
            val layout = data.controlLayout.pack()
            try {
                layout.saveToFile(data.file)
            } catch (e: Exception) {
                submitError(e)

            }
            refresh()
        }
    }

    /**
     * 从输入流导入布局：解析 JSON 并保存为新文件。
     * 解析失败时删除临时文件并通过 [onSerializationError] 回调，
     * 其他异常通过 [catchedError] 回调，成功时调用 [onFinished]。
     *
     * Imports a layout from an input stream: parses the JSON and saves it as a
     * new file. On parse failure, deletes the temp file and reports via
     * [onSerializationError]; other exceptions are reported via [catchedError];
     * [onFinished] is called on success.
     */
    suspend fun importControl(
        inputStream: InputStream,
        onSerializationError: (Exception) -> Unit,
        catchedError: (Exception) -> Unit,
        onFinished: () -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val file = getNewRandomFile()
        try {
            inputStream.use { stream ->
                val jsonString = stream.readString()
                val layout = loadLayoutFromString(jsonString)
                layout.saveToFile(file)
            }
            onFinished()
        } catch (error: CancellationException) {
            FileUtils.deleteQuietly(file)
            throw error
        } catch (e: SerializationException) {
            FileUtils.deleteQuietly(file)
            onSerializationError(e)
        } catch (e: Exception) {
            FileUtils.deleteQuietly(file)
            catchedError(e)
        }
    }
}
