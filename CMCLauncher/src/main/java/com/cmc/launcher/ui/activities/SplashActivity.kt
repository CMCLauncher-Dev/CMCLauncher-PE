package com.cmc.launcher.ui.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.cmc.launcher.R
import com.cmc.launcher.components.Components
import com.cmc.launcher.components.InstallableItem
import com.cmc.launcher.components.UnpackComponentsTask
import com.cmc.launcher.components.jre.Jre
import com.cmc.launcher.components.jre.JreRemote
import com.cmc.launcher.components.jre.UnpackJnaTask
import com.cmc.launcher.components.jre.UnpackJreTask
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.setting.launcherMMKV
import com.cmc.launcher.ui.base.BaseAppCompatActivity
import com.cmc.launcher.ui.screens.navigateOnce
import com.cmc.launcher.ui.screens.splash.SplashOperation
import com.cmc.launcher.ui.screens.splash.SplashScreen
import com.cmc.launcher.ui.theme.CMCLauncherTheme
import com.cmc.launcher.ui.theme.backgroundColor
import com.cmc.launcher.ui.theme.onBackgroundColor
import com.cmc.launcher.utils.StartupTiming
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.viewmodel.SplashBackStackViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "SplashActivity"

const val EXTRA_IMPORT_ACTION = "EXTRA_IMPORT_ACTION"
const val EXTRA_SHORTCUT_LAUNCH_LAST = "cmc_shortcut_launch_last"
const val EXTRA_IMPORT_URI    = "EXTRA_IMPORT_URI"
const val EXTRA_IMPORT_TYPE   = "EXTRA_IMPORT_TYPE"

const val IMPORT_TYPE_MODPACK = "modpack"
const val IMPORT_TYPE_CONTROLS = "controls"
const val IMPORT_TYPE_UNKNOWN = "unknown"

@SuppressLint("CustomSplashScreen")
@AndroidEntryPoint
class SplashActivity : BaseAppCompatActivity() {
    private var unpackItems by mutableStateOf(emptyList<InstallableItem>())
    private var unpackJob: Job? = null

    private var pendingImportIntent: Intent? = null

    private val backStackViewModel: SplashBackStackViewModel by viewModels()

    private fun switchScreen(screen: SplashOperation) {
        backStackViewModel.splashScreen.backStack.navigateOnce(screen)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setOnExitAnimationListener { it.remove() }
        super.onCreate(savedInstanceState)

        switchScreen(SplashOperation.Loading)

        setContent {
            CMCLauncherTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = backgroundColor(),
                    contentColor = onBackgroundColor()
                ) {
                    SplashScreen(
                        startAllTask = { startAllTask() },
                        unpackItems = unpackItems,
                        screenViewModel = backStackViewModel
                    )
                }
            }
        }
        lifecycleScope.launch {
            // 在后台读取资源并完成校验，再一次性将结果交给界面。
            // Read assets and verify components off the main thread before publishing the list.
            unpackItems = withContext(Dispatchers.IO) {
                prepareUnpackItems()
            }

            StartupTiming.mark("Components checked")
            if (areAllTasksFinished()) {
                finishSplash()
            } else {
                switchScreen(SplashOperation.Unpacking)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        if (!areAllTasksFinished()) {
            if (isImportIntent(intent) && !isLauncherIntent(intent)) {
                pendingImportIntent = intent
                Logger.info(TAG, "Import intent received but dependencies are not ready, deferring.")
            }
            return
        }

        if (isImportIntent(intent) && !isLauncherIntent(intent)) {
            handleImportIntent(intent)
            finish()
        }
    }

    private suspend fun prepareUnpackItems(): List<InstallableItem> {
        val items = mutableListOf<InstallableItem>()
        Components.entries.forEach { component ->
            val task = UnpackComponentsTask(this@SplashActivity, component)
            items.add(
                InstallableItem(
                    component.displayName,
                    getString(component.summary),
                    task
                )
            )
        }
        // 精简版的所有 JRE 共用一份清单，完整版无需读取。
        // Parse the manifest once for Lite and skip it for bundled runtimes.
        val remotePacks = lazy { JreRemote.load(assets) }
        Jre.entries.forEach { jre ->
            val task = UnpackJreTask(this@SplashActivity, jre, remotePacks)
            if (!task.isCheckFailed()) {
                items.add(
                    InstallableItem(
                        jre.jreName,
                        getString(jre.summary),
                        task
                    )
                )
            }
        }
        items.add(
            InstallableItem(
                "JNA",
                getString(R.string.unpack_screen_jna),
                UnpackJnaTask(this@SplashActivity)
            )
        )
        items.sort()
        // 最多并行校验两个组件，避免在移动存储上产生过多随机读取。
        // Limit concurrent verification to two components to bound storage contention.
        coroutineScope {
            val queue = java.util.concurrent.ConcurrentLinkedQueue(items)
            repeat(2) {
                launch {
                    while (true) {
                        val item = queue.poll() ?: break
                        item.updateState(item.task.checkState())
                    }
                }
            }
        }
        return items
    }

    private fun startAllTask() {
        if (unpackItems.isEmpty() || unpackJob?.isActive == true) return
        switchScreen(SplashOperation.Unpacking)

        unpackJob = lifecycleScope.launch {
            val jobs = unpackItems
                .filter {
                    val state = it.state.value
                    state == InstallableItem.State.NOT_STARTED ||
                    state == InstallableItem.State.PENDING ||
                    state == InstallableItem.State.FAILED
                }
                .map { item ->
                    launch(Dispatchers.IO) {
                        item.updateState(InstallableItem.State.RUNNING)
                        item.task.updateMessage(null)
                        try {
                            item.task.run()
                            item.updateState(InstallableItem.State.FINISHED)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.error(TAG, "Failed to install component: ${item.name}", e)
                            item.task.updateMessage(e.message ?: e.javaClass.simpleName)
                            item.updateState(InstallableItem.State.FAILED)
                        }
                    }
                }
            jobs.joinAll()
            if (areAllTasksFinished()) {
                AllSettings.javaRuntime.apply {

                    if (getValue().isEmpty()) save(Jre.JRE_8.jreName)
                }
                finishSplash()
            }
        }
    }

    private fun finishSplash() {
        val import = pendingImportIntent
            ?.takeIf { isImportIntent(it) && !isLauncherIntent(it) }
            ?: intent.takeIf { isImportIntent(it) && !isLauncherIntent(it) }

        if (import != null && handleImportIntent(import)) {
            finish()
        } else {
            swapToMain()
        }
    }

    private fun swapToMain() {
        val forward = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (intent?.getBooleanExtra(EXTRA_SHORTCUT_LAUNCH_LAST, false) == true) {
                putExtra(EXTRA_SHORTCUT_LAUNCH_LAST, true)
            }
        }
        startActivity(forward)
        finish()
    }

    private fun handleImportIntent(source: Intent): Boolean {
        if (!isImportIntent(source)) return false

        val uri: Uri? = when (source.action) {
            Intent.ACTION_SEND -> {
                source.clipData?.getItemAt(0)?.uri
                    ?: source.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            Intent.ACTION_VIEW -> source.data
            else -> null
        }

        if (uri == null) {
            Logger.warning(TAG, "No valid import Uri found")
            return false
        } else {
            try {

                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                Logger.warning(TAG, "No persistable permission granted for $uri")
            }
        }

        val forward = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP

            putExtra(EXTRA_IMPORT_ACTION, source.action)
            putExtra(EXTRA_IMPORT_URI, uri)
            putExtra(EXTRA_IMPORT_TYPE, resolveImportType(source))
        }

        startActivity(forward)
        return true
    }

    private fun resolveImportType(intent: Intent): String {
        val comp = intent.component ?: return IMPORT_TYPE_UNKNOWN
        val info = packageManager.getActivityInfo(comp, PackageManager.GET_META_DATA)
        return info.metaData?.getString("import_type") ?: IMPORT_TYPE_UNKNOWN
    }

    private fun isLauncherIntent(intent: Intent?): Boolean {
        return intent != null && intent.action == Intent.ACTION_MAIN &&
                intent.categories?.contains(Intent.CATEGORY_LAUNCHER) == true
    }

    private fun isImportIntent(intent: Intent?): Boolean {
        val comp = intent?.component ?: return false
        val info = packageManager.getActivityInfo(comp, PackageManager.GET_META_DATA)
        return info.metaData?.getString("import_type") != null
    }

    private fun areAllTasksFinished(): Boolean {
        // 初始化期间列表为空，此时收到的导入请求仍需等待。
        // Defer incoming imports while the initial list is still empty.
        return unpackItems.isNotEmpty() && unpackItems.all { it.state.value == InstallableItem.State.FINISHED }
    }
}
