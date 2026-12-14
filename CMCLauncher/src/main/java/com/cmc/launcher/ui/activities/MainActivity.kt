package com.cmc.launcher.ui.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.movtery.guide.GuideHost
import com.movtery.petlib.PetGazeRouter
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.R
import com.cmc.launcher.context.COPY_LABEL_LINK
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.filemanager.FileManagerLauncher
import com.cmc.launcher.filemanager.events.FileManagerEvent
import com.cmc.launcher.filemanager.events.FileManagerEventRegistrar
import com.cmc.launcher.game.control.ControlManager
import com.cmc.launcher.game.path.GamePathManager
import com.cmc.launcher.game.path.getVersionsHome
import com.cmc.launcher.game.plugin.PluginLoader
import com.cmc.launcher.game.renderer.Renderers
import com.cmc.launcher.game.update.UpdateChecker
import com.cmc.launcher.game.update.UpdateDownloader
import com.cmc.launcher.game.update.UpdateRelease
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionsManager
import com.cmc.launcher.notification.NotificationManager
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.ui.base.BaseAppCompatActivity
import com.cmc.launcher.ui.base.ObserveFullScreenSetting
import com.cmc.launcher.ui.buildAppendedText
import com.cmc.launcher.ui.components.SimpleAlertDialog
import com.cmc.launcher.ui.guide.GuideKeys
import com.cmc.launcher.ui.guide.GuideProgress
import com.cmc.launcher.ui.guide.NextTipLabel
import com.cmc.launcher.ui.guide.rememberAppGuides
import com.cmc.launcher.ui.screens.NestedNavKey
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.content.elements.Background
import com.cmc.launcher.ui.screens.content.elements.LaunchGameOperation
import com.cmc.launcher.ui.screens.content.elements.TitleTaskFlowDialog
import com.cmc.launcher.ui.screens.content.navigateToLogView
import com.cmc.launcher.ui.screens.content.navigateToWeb
import com.cmc.launcher.ui.screens.content.settings.UpdatePromptHost
import com.cmc.launcher.ui.screens.main.MainScreen
import com.cmc.launcher.ui.screens.main.crashlogs.LogShareMenu
import com.cmc.launcher.ui.screens.main.crashlogs.LogShareMenuOperation
import com.cmc.launcher.ui.screens.main.crashlogs.ShareLinkOperation
import com.cmc.launcher.ui.theme.CMCLauncherTheme
import com.cmc.launcher.ui.theme.showThemed
import com.cmc.launcher.ui.toAndroidString
import com.cmc.launcher.ui.vulkan_checker.VCOperation
import com.cmc.launcher.ui.vulkan_checker.VulkanChecker
import com.cmc.launcher.utils.compareLangTag
import com.cmc.launcher.utils.copyText
import com.cmc.launcher.utils.file.shareFile
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.openLink
import com.cmc.launcher.utils.network.openLinkInternal
import com.cmc.launcher.utils.string.getMessageOrToString
import com.cmc.launcher.viewmodel.BackgroundViewModel
import com.cmc.launcher.viewmodel.ErrorViewModel
import com.cmc.launcher.viewmodel.EventViewModel
import com.cmc.launcher.viewmodel.LaunchGameViewModel
import com.cmc.launcher.viewmodel.LogShareViewModel
import com.cmc.launcher.viewmodel.LogsUploadViewModel
import com.cmc.launcher.viewmodel.ModifyVersionOperation
import com.cmc.launcher.viewmodel.ModifyVersionViewModel
import com.cmc.launcher.viewmodel.ModpackConfirmUseMobileDataOperation
import com.cmc.launcher.viewmodel.ModpackImportOperation
import com.cmc.launcher.viewmodel.ModpackImportViewModel
import com.cmc.launcher.viewmodel.ModpackVersionNameOperation
import com.cmc.launcher.viewmodel.ScreenBackStackViewModel
import com.cmc.launcher.viewmodel.VulkanCheckerViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "MainActivity"

@AndroidEntryPoint
class MainActivity : BaseAppCompatActivity() {
    override fun isIgnoreNotch(): Boolean = true

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        PetGazeRouter.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        PetGazeRouter.onGenericMotionEvent(event)
        return super.dispatchGenericMotionEvent(event)
    }

    private val screenBackStackModel: ScreenBackStackViewModel by viewModels()

    private val launchGameViewModel: LaunchGameViewModel by viewModels()

    private val errorViewModel: ErrorViewModel by viewModels()

    val eventViewModel: EventViewModel by viewModels()

    val backgroundViewModel: BackgroundViewModel by viewModels()

    val modpackImportViewModel: ModpackImportViewModel by viewModels()

    private val modifyVersionViewModel: ModifyVersionViewModel by viewModels()

    private val logShareViewModel: LogShareViewModel by viewModels()

    private val logsUploadViewModel: LogsUploadViewModel by viewModels()

    private val vulkanCheckerViewModel: VulkanCheckerViewModel by viewModels()

    private var isCaptureKey = false

    private var fmEventRegistrar: FileManagerEventRegistrar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = AllSettings.launcherOrientation.state.requestedOrientation

        // 先触发路径/版本加载，快捷启动才能等到真正的刷新完成。
        // Kick off path/version loading first so a shortcut launch can wait for the real refresh.
        refreshData()
        val isImporting = handleImportIfNeeded(intent)
        handleShortcutLaunch(intent)

        Renderers.init()

        lifecycleScope.launch(Dispatchers.IO) {
            PluginLoader.loadAllPlugins(this@MainActivity, false)
            com.cmc.launcher.game.plugin.host.PluginHost.load(this@MainActivity)
        }

        NotificationManager.initManager(this)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                errorViewModel.errorEvents.collect { tm ->
                    errorViewModel.showErrorDialog(
                        context = this@MainActivity,
                        tm = tm
                    )
                }
            }
        }

        lifecycleScope.launch {
            eventViewModel.events.collect { event ->
                when (event) {
                    is EventViewModel.Event.Key.StartKeyCapture -> {
                        Logger.info("CollectEvent", "Start key capture!")
                        isCaptureKey = true
                    }
                    is EventViewModel.Event.Key.StopKeyCapture -> {
                        Logger.info("CollectEvent", "Stop key capture!")
                        isCaptureKey = false
                    }
                    is EventViewModel.Event.OpenLink -> {
                        val url = event.url
                        withContext(Dispatchers.Main) {
                            this@MainActivity.openLink(url)
                        }
                    }
                    is EventViewModel.Event.KeepScreen -> {
                        keepScreen(event.on)
                    }
                    is EventViewModel.Event.ImportControls -> {
                        importControlFiles(event.uris)
                    }
                    is EventViewModel.Event.ImportModpack -> {
                        modpackImportViewModel.import(
                            context = this@MainActivity,
                            uri = event.uri,
                            onStart = { lifecycleScope.launch { keepScreen(true) } },
                            onStop = { lifecycleScope.launch { keepScreen(false) } }
                        )
                    }
                    is EventViewModel.Event.DownloadPlugins -> {
                        showDownloadPlugins(event.link)
                    }
                    is EventViewModel.Event.Launch.Game -> {
                        launchGameViewModel.tryLaunch(event.version)
                    }
                    is EventViewModel.Event.Launch.PlayServer -> {
                        launchGameViewModel.quickPlayServer(event.version, event.address)
                    }
                    is EventViewModel.Event.Launch.PlaySave -> {
                        launchGameViewModel.quickPlaySave(event.version, event.saveName)
                    }
                    is EventViewModel.Event.LogShare.ShareGameLog -> {
                        val file = event.logFile
                        if (file.exists()) {
                            logsUploadViewModel.check(file)
                            logShareViewModel.openMenu(file)
                        }
                    }
                    is EventViewModel.Event.VulkanCheck -> {
                        checkVulkan(event.version)
                    }
                    is EventViewModel.Event.ShowToast -> {
                        Toast.makeText(
                            this@MainActivity,
                            event.text.toAndroidString(this@MainActivity),
                            event.duration
                        ).show()
                    }
                    is EventViewModel.Event.OpenFileManager -> {
                        ensureFileManagerEvents()
                        FileManagerLauncher.launch(
                            context = this@MainActivity,
                            rootPath = event.rootPath,
                            currentPath = event.currentPath,
                            logsDir = PathManager.DIR_LAUNCHER_LOGS.absolutePath
                        )
                    }
                    else -> {

                    }
                }
            }
        }

        val finishedGame = AllSettings.finishedGame
        setContent {
            CMCLauncherTheme(
                backgroundViewModel = backgroundViewModel
            ) {
                ApplyLauncherOrientation(AllSettings.launcherOrientation.state)
                LauncherOrientationChooser()
                ObserveFullScreenSetting(AllSettings.launcherFullScreen.state)
                val guides = rememberAppGuides(eventViewModel)
                Box(Modifier.fillMaxSize()) {
                    com.cmc.launcher.ui.components.DownloadStatusBanner(
                        Modifier
                            .align(androidx.compose.ui.Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
                    )
                    GuideHost(
                        guides.mainScreen,
                        nextTip = { NextTipLabel(it) }
                    ) {
                        Background(
                            modifier = Modifier.fillMaxSize(),
                            viewModel = backgroundViewModel
                        )
                        MainScreen(
                            screenBackStackModel = screenBackStackModel,
                            eventViewModel = eventViewModel,
                            modpackImportViewModel = modpackImportViewModel,
                            modifyVersionViewModel = modifyVersionViewModel,
                            submitError = {
                                errorViewModel.showError(it)
                            }
                        )
                    }
                }

                LaunchGameOperation(
                        activity = this@MainActivity,
                        eventViewModel = eventViewModel,
                        launchGameViewModel = launchGameViewModel,
                        exitActivity = {
                            this@MainActivity.finish()
                        },
                        ensureVulkanSupported = vulkanCheckerViewModel::ensureSupported,
                        submitError = {
                            errorViewModel.showError(it)
                        },
                        toAccountManageScreen = { menu ->
                            screenBackStackModel.mainScreen.navigateTo(
                                screenKey = NormalNavKey.AccountManager(menu)
                            )
                        },
                        toVersionManageScreen = {
                            screenBackStackModel.mainScreen.removeAndNavigateTo(
                                remove = NestedNavKey.VersionSettings::class,
                                screenKey = NormalNavKey.VersionsManager
                            )
                        },
                        navigateToWeb = { url ->
                            screenBackStackModel.mainScreen.backStack.navigateToWeb(url)
                        },
                        backToMain = {
                            screenBackStackModel.mainScreen.clearWith(NormalNavKey.LauncherMain)
                        },
                        checkIfInWebScreen = {
                            screenBackStackModel.mainScreen.currentKey is NormalNavKey.WebScreen
                        }
                    )

                    val launchFlow by launchGameViewModel.launchFlow.collectAsStateWithLifecycle()
                    val flow = launchFlow
                    if (flow != null) {
                        val launchTasks by flow.tasksFlow.collectAsStateWithLifecycle()
                        TitleTaskFlowDialog(
                            title = stringResource(R.string.main_launch_game),
                            tasks = launchTasks,
                            onCancel = {
                                launchGameViewModel.cancel()
                            }
                        )
                    }
                ModpackImportOperation(
                    operation = modpackImportViewModel.importOperation,
                    changeOperation = { modpackImportViewModel.importOperation = it },
                    importer = modpackImportViewModel.importer,
                    onCancel = {
                        modpackImportViewModel.cancel()
                        lifecycleScope.launch {
                            keepScreen(false)
                        }
                    }
                )

                ModpackVersionNameOperation(
                    operation = modpackImportViewModel.versionNameOperation,
                    onConfirmVersionName = { name ->
                        modpackImportViewModel.confirmVersionName(name)
                    },
                    onCancel = {
                        modpackImportViewModel.cancel()
                    }
                )

                ModpackConfirmUseMobileDataOperation(
                    operation = modpackImportViewModel.confirmMobileDataOperation,
                    onConfirmUse = { use ->
                        modpackImportViewModel.confirmUseMobileData(use)
                    }
                )

                val logFile = logShareViewModel.currentLogFile
                if (logShareViewModel.showMenu && logFile != null) {
                    LogShareMenu(
                        operation = LogShareMenuOperation.ShowMenu,
                        onChange = { operation ->
                            if (operation == LogShareMenuOperation.None) {
                                logShareViewModel.closeMenu()
                            }
                        },
                        onView = {
                            screenBackStackModel.mainScreen.backStack.navigateToLogView(
                                logPath = logFile.absolutePath
                            )
                            logShareViewModel.closeMenu()
                        },
                        onShare = {
                            shareFile(this@MainActivity, logFile)
                            logShareViewModel.closeMenu()
                        },
                        canUpload = logsUploadViewModel.canUpload,
                        onUpload = {
                            logsUploadViewModel.operation = ShareLinkOperation.Tip
                            logShareViewModel.closeMenu()
                        }
                    )
                }

                ShareLinkOperation(
                    operation = logsUploadViewModel.operation,
                    onChange = { logsUploadViewModel.operation = it },
                    onUploadChancel = { logsUploadViewModel.cancel() },
                    onUpload = {
                        logFile?.let { file ->
                            logsUploadViewModel.upload(file) { link ->
                                openLink(link)
                                copyText(COPY_LABEL_LINK, link, this@MainActivity)
                            }
                        }
                    }
                )

                ModifyVersionOperation(
                    operation = modifyVersionViewModel.installOperation,
                    changeOperation = { modifyVersionViewModel.installOperation = it },
                    installer = modifyVersionViewModel.installer,
                    onModify = { payload ->
                        modifyVersionViewModel.modify(this@MainActivity, payload)

                        screenBackStackModel.mainScreen.clearWith(NormalNavKey.LauncherMain)
                    },
                    onCancel = {
                        modifyVersionViewModel.cancel()
                    }
                )

                val vcOperation by vulkanCheckerViewModel.vcOperation.collectAsStateWithLifecycle()
                VulkanChecker(
                    operation = vcOperation,
                    onChange = {
                        vulkanCheckerViewModel.changeOperation(it)
                    },
                    startCheck = { version ->
                        eventViewModel.sendEvent(
                            EventViewModel.Event.VulkanCheck(version)
                        )
                    },
                    confirmResult = {
                        vulkanCheckerViewModel.resumeCont()
                    }
                )

                AutoUpdateCheck()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleImportIfNeeded(intent)
        handleShortcutLaunch(intent)

        Renderers.init(true)

        PluginLoader.loadAllPlugins(this, true)
    }

    override fun onDestroy() {
        fmEventRegistrar?.stop()
        fmEventRegistrar = null
        super.onDestroy()
    }

    private fun ensureFileManagerEvents() {
        if (fmEventRegistrar != null) return
        fmEventRegistrar = FileManagerEventRegistrar(this, ::onFileManagerEvent).also { it.start() }
    }

    private fun onFileManagerEvent(event: FileManagerEvent) {
        val versionsHome = File(getVersionsHome()).absolutePath
        val touchesVersions = event.changedDirs.any { dir ->
            val normalized = File(dir).absolutePath
            normalized == versionsHome || normalized.startsWith("$versionsHome${File.separator}")
        }
        if (touchesVersions) {
            VersionsManager.refresh("[FileManager] ${event.type.name}")
        }
    }

    private suspend fun checkVulkan(version: Version) {
        withContext(Dispatchers.Main) {
            val (result, useTurnip) = vulkanCheckerViewModel.check(version)
            vulkanCheckerViewModel.changeOperation(VCOperation.Result(result, useTurnip))
        }
    }

    private suspend fun keepScreen(on: Boolean) {
        withContext(Dispatchers.Main) {
            window?.apply {
                if (on) {
                    addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    private suspend fun showDownloadPlugins(link: EventViewModel.Event.DownloadPlugins.Links) {

        val locale = Locale.getDefault()
        val cloudDrive = link.cloudDrives.sortedByDescending {
            it.language.contains("_")
        }.find { drive ->
            locale.compareLangTag(drive.language)
        }

        withContext(Dispatchers.Main) {
            val builder = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.plugin_download_title)
                .setMessage(R.string.plugin_download_summary)
                .setPositiveButton("Github") { dialog, _ ->
                    openLinkInternal(link.github)
                    dialog.dismiss()
                }

            cloudDrive?.link?.let { link ->
                builder.setNegativeButton(R.string.upgrade_cloud_drive) { dialog, _ ->
                    openLinkInternal(link)
                    dialog.dismiss()
                }
            }

            builder.showThemed()
        }
    }

    private fun importControlFiles(uris: List<Uri>) {
        fun showError(
            title: AndroidStringText = androidText(R.string.control_manage_import_failed),
            message: AndroidStringText
        ) {
            errorViewModel.showError(
                ErrorViewModel.ThrowableMessage(
                    title = title,
                    message = message
                )
            )
        }
        TaskSystem.submitTask(
            Task.runTask(
                dispatcher = Dispatchers.IO,
                task = {
                    var done = false
                    uris.forEach { uri ->
                        val inputStream = contentResolver.openInputStream(uri) ?: run {
                            showError(message = androidText(R.string.multirt_runtime_import_failed_input_stream))
                            return@forEach
                        }
                        ControlManager.importControl(
                            inputStream = inputStream,
                            onSerializationError = {
                                showError(
                                    message = buildAppendedText {
                                        append(R.string.control_manage_import_failed_to_parse)
                                        append("\n")
                                        append(it.getMessageOrToString())
                                    }
                                )
                            },
                            catchedError =  {
                                showError(message = androidText(it.getMessageOrToString()))
                            },
                            onFinished = {
                                done = true
                            }
                        )
                    }
                    ControlManager.refresh()
                    if (done) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.generic_done),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            )
        )
    }

    private fun handleShortcutLaunch(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_SHORTCUT_LAUNCH_LAST, false)) return
        intent.removeExtra(EXTRA_SHORTCUT_LAUNCH_LAST)
        lifecycleScope.launch {
            GamePathManager.waitForRefresh()
            VersionsManager.waitForRefresh()
            launchGameViewModel.tryLaunch()
        }
    }

    private fun handleImportIfNeeded(intent: Intent?): Boolean {
        if (intent == null) return false

        val type = intent.getStringExtra(EXTRA_IMPORT_TYPE) ?: return false

        val importing = when (type) {
            IMPORT_TYPE_MODPACK -> handleModpackImport(intent)
            IMPORT_TYPE_CONTROLS -> handleControlsImport(intent)
            else -> false
        }

        intent.removeExtra(EXTRA_IMPORT_TYPE)
        return importing
    }

    private fun handleModpackImport(intent: Intent): Boolean {
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_IMPORT_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_IMPORT_URI)
        }
        if (uri != null) {
            modpackImportViewModel.import(
                context = this@MainActivity,
                uri = uri,
                onStart = {
                    lifecycleScope.launch {
                        keepScreen(true)
                    }
                },
                onStop = {
                    lifecycleScope.launch {
                        keepScreen(false)
                    }
                }
            )
        }
        return uri != null
    }

    private fun handleControlsImport(intent: Intent): Boolean {
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_IMPORT_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_IMPORT_URI)
        }
        if (uri != null) {
            importControlFiles(listOf(uri))
        }
        return uri != null
    }

    override fun onResume() {
        super.onResume()
        ControlManager.checkDefaultAndRefresh(this@MainActivity)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isCaptureKey) {
            Logger.info(TAG, "Capture key event: $event")
            eventViewModel.sendEvent(EventViewModel.Event.Key.OnKeyDown(event))
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/**
 * 启动时自动检查更新宿主。
 *
 * 仅在设置开启时执行一次静默检查：从 GitHub 查询所选渠道的最新版本，
 * 与已安装版本比对后发现新版本时才弹出提示，检查失败时静默忽略。
 *
 * Startup auto-update check host.
 *
 * Runs a silent check once only when the setting is enabled: queries the
 * latest release of the selected channel from GitHub, prompts only when a
 * newer version is found, and silently ignores any failure.
 */
@Composable
private fun AutoUpdateCheck() {
    val context = LocalContext.current
    val autoCheckEnabled = AllSettings.autoCheckUpdate.state
    val channel = AllSettings.updateChannel.state
    var updateRelease by remember { mutableStateOf<UpdateRelease?>(null) }

    LaunchedEffect(Unit) {
        if (!autoCheckEnabled) return@LaunchedEffect
        if (UpdateDownloader.isActive) return@LaunchedEffect
        val preferLite = !BuildConfig.BUNDLE_JRE
        val release = try {
            UpdateChecker.latest(channel, preferLite)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Logger.warning(TAG, "Auto update check failed", error)
            return@LaunchedEffect
        } ?: return@LaunchedEffect
        val installed = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        if (UpdateChecker.isNewer(installed, release.version)) {
            updateRelease = release
        }
    }

    UpdatePromptHost(
        updateRelease = updateRelease,
        onDismiss = { updateRelease = null }
    )
}