package com.cmc.launcher.game.launch

import android.content.Context
import com.cmc.launcher.R
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskFlowExecutor
import com.cmc.launcher.coroutine.TitledTask
import com.cmc.launcher.coroutine.addTask
import com.cmc.launcher.coroutine.buildPhase
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.AccountsManager
import com.cmc.launcher.game.account.auth_server.AuthServerHelper
import com.cmc.launcher.game.account.isLocalAccount
import com.cmc.launcher.game.account.isMicrosoftAccount
import com.cmc.launcher.game.account.isReloginRequired
import com.cmc.launcher.game.account.microsoft.validateAccessToken
import com.cmc.launcher.game.account.refreshMicrosoft
import com.cmc.launcher.game.download.game.GameLibDownloader
import com.cmc.launcher.game.renderer.detectFpeEmulatorMods
import com.cmc.launcher.game.support.lwjgl3ify.patchLwjgl3ifyIfNeeded
import com.cmc.launcher.path.PathManager
import java.io.File
import com.cmc.launcher.game.version.download.BaseMinecraftDownloader
import com.cmc.launcher.game.version.download.DownloadMode
import com.cmc.launcher.game.version.download.MinecraftDownloader
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionFolders
import com.cmc.launcher.game.version.installed.VersionInfoParser
import com.cmc.launcher.game.version.mod.AllModReader
import com.cmc.launcher.game.version.mod.isEnabled
import com.cmc.launcher.game.versioninfo.models.GameManifest
import com.cmc.launcher.ui.activities.runGame
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.utils.GSON
import com.cmc.launcher.utils.network.isNetworkAvailable
import com.cmc.launcher.utils.string.getMessageOrToString
import com.cmc.launcher.viewmodel.ErrorViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow

/**
 * 内部异常：账号需要重新登录（凭据失效且无法自动刷新）。
 *
 * Internal exception: the account requires re-login (credentials expired and cannot be auto-refreshed).
 */
private class LaunchReloginRequired(
    val account: Account
) : RuntimeException()

/**
 * 内部异常：启动前的账号/环境检查失败。
 *
 * 携带触发失败的账号与原始异常，供上层区分处理。
 *
 * Internal exception: the pre-launch account/environment check failed.
 *
 * Carries the account that triggered the failure and the original exception, so the upper layer can handle them differently.
 */
private class LaunchCheckFailed(
    val account: Account,
    cause: Throwable
) : RuntimeException(cause)

/**
 * 游戏启动流程：把“启动游戏”拆分为若干可观察的任务阶段并异步执行。
 *
 * 阶段包括：
 * 1. 账号校验/刷新（Microsoft 或认证服务器账号，离线账号跳过）；
 * 2. Mod 检查（检测 FPE 模拟器 Mod、TouchController、lwjgl3ify 补丁），必要时下载补丁后的库；
 * 3. 游戏文件完整性校验与修复（VERIFY_AND_REPAIR 模式）；
 * 4. 真正启动游戏（runGame）并退出当前 Activity。
 *
 * 通过 [TaskFlowExecutor] 以 [StateFlow] 形式暴露任务列表，供 UI 展示进度。
 *
 * Game launch flow: splits "launch the game" into several observable task phases and executes them asynchronously.
 *
 * Phases include:
 * 1. Account validation/refresh (Microsoft or auth-server accounts; offline accounts are skipped);
 * 2. Mod checks (detect FPE emulator mods, TouchController, lwjgl3ify patches), downloading patched libraries if needed;
 * 3. Game file integrity verification and repair (VERIFY_AND_REPAIR mode);
 * 4. Actually launch the game (runGame) and finish the current Activity.
 *
 * The task list is exposed as a [StateFlow] via [TaskFlowExecutor] for the UI to display progress.
 */
class GameLaunchFlow(scope: CoroutineScope) {
    private val taskExecutor = TaskFlowExecutor(scope)
    // 任务列表的响应式流，UI 可收集以渲染进度
    // Reactive flow of the task list; the UI can collect it to render progress
    val tasksFlow: StateFlow<List<TitledTask>> = taskExecutor.tasksFlow

    /**
     * 启动游戏流程的入口。
     *
     * 参数说明：
     * - [skipAccountRefresh]：跳过账号刷新（例如刚登录完）；
     * - [exitActivity]：游戏启动后用于退出当前 Activity 的回调；
     * - [onReloginRequired]：需要用户重新登录时的回调；
     * - [onRefreshFailed]：账号刷新失败（但无需重新登录）时的回调；
     * - [isRunning]：已有流程在运行时调用（用于 UI 提示）；
     * - [onComplete]/[onError]：流程完成/出错回调。
     *
     * Entry point of the game launch flow.
     *
     * Parameters:
     * - [skipAccountRefresh]: skip account refresh (e.g. right after login);
     * - [exitActivity]: callback used to finish the current Activity after the game launches;
     * - [onReloginRequired]: callback when the user needs to re-login;
     * - [onRefreshFailed]: callback when account refresh fails (but re-login is not required);
     * - [isRunning]: invoked when a flow is already running (for UI hints);
     * - [onComplete]/[onError]: flow completion/error callbacks.
     */
    fun launch(
        context: Context,
        version: Version,
        skipAccountRefresh: Boolean = false,
        exitActivity: () -> Unit,
        onReloginRequired: (Account) -> Unit = {},
        onRefreshFailed: (Account, Throwable) -> Unit = { _, _ -> },
        isRunning: () -> Unit = {},
        onComplete: () -> Unit,
        onError: (ErrorViewModel.ThrowableMessage) -> Unit,
    ) {
        LaunchTiming.start()
        GameLogTimingWatcher.reset()
        // 已有流程在运行：直接通知 UI 并返回
        // A flow is already running: notify the UI and return
        if (taskExecutor.isRunning()) {

            isRunning()
            return
        }

        val account = AccountsManager.currentAccountFlow.value ?: return
        // 保证错误只上报一次，避免重复弹窗
        // Ensure the error is reported only once, avoiding duplicate dialogs
        var errorReported = false
        val handleError: (ErrorViewModel.ThrowableMessage) -> Unit = { message ->
            if (!errorReported) {
                errorReported = true
                onError(message)
            }
        }

        taskExecutor.executePhasesAsync(
            onStart = {
                taskExecutor.addPhases(
                    listOf(
                        buildLaunchPhases(
                            context = context,
                            version = version,
                            account = account,
                            skipAccountRefresh = skipAccountRefresh,
                            exitActivity = exitActivity,
                            onError = handleError
                        )
                    )
                )
            },
            onComplete = onComplete,
            onError = { th ->
                // 按异常类型分发：需要重新登录 / 检查失败 / 通用错误
                // Dispatch by exception type: re-login required / check failed / generic error
                when (th) {
                    is LaunchReloginRequired -> onReloginRequired(th.account)
                    is LaunchCheckFailed -> onRefreshFailed(th.account, th.cause ?: th)
                    else -> handleError(
                        ErrorViewModel.ThrowableMessage(
                            title = androidText(R.string.generic_error),
                            message = androidText(th.getMessageOrToString())
                        )
                    )
                }
            },
        )
    }

    /**
     * 取消当前启动流程。
     *
     * Cancel the current launch flow.
     */
    fun cancel() {
        taskExecutor.cancel()
    }

    /**
     * 构建启动流程的任务阶段。
     *
     * 关键逻辑：
     * - 无网络且账号非本地账号时，强制切换为离线登录（offlineAccountLogin = true）；
     * - 账号校验任务仅在“有网络 + 未跳过刷新 + 需要校验”时添加；
     * - Mod 检查任务会生成（可能打过补丁的）启动清单并写回 version.launchManifest；
     * - 若 Mod 检查产生了补丁清单，则额外下载补丁后的游戏库；
     * - 完整性校验任务可被版本设置跳过；
     * - 最后一个任务真正调用 runGame 启动游戏。
     *
     * Build the task phases of the launch flow.
     *
     * Key logic:
     * - When there is no network and the account is not a local account, force offline login (offlineAccountLogin = true);
     * - The account validation task is added only when "network available + refresh not skipped + validation needed";
     * - The mod check task generates the (possibly patched) launch manifest and writes it back to version.launchManifest;
     * - If the mod check produced a patched manifest, additionally download the patched game libraries;
     * - The integrity check task can be skipped by version settings;
     * - The last task actually calls runGame to launch the game.
     */
    private fun buildLaunchPhases(
        context: Context,
        version: Version,
        account: Account,
        skipAccountRefresh: Boolean,
        exitActivity: () -> Unit,
        onError: (ErrorViewModel.ThrowableMessage) -> Unit
    ): TaskFlowExecutor.TaskPhase {

        val hasNetwork = isNetworkAvailable(context)
        // 无网络且非本地账号：强制离线登录，避免启动卡在认证
        // No network and not a local account: force offline login to avoid the launch stalling on authentication
        if (!hasNetwork && !account.isLocalAccount()) {
            version.offlineAccountLogin = true
        }

        return buildPhase {
            var launchManifest: GameManifest? = null

            // 账号校验/刷新任务（条件添加）
            // Account validation/refresh task (added conditionally)
            if (hasNetwork && !skipAccountRefresh && AccountsManager.isLaunchCheckNeeded(account)) {

                addTask(
                    icon = R.drawable.ic_login,
                    title = androidText(R.string.account_logging_in, account.username),
                    dispatcher = Dispatchers.IO
                ) { task ->
                    try {
                        if (account.isMicrosoftAccount()) {
                            checkMicrosoftAccount(task, account)
                        } else {
                            checkOtherAccount(task, context, account)
                        }
                        AccountsManager.markSessionValidated(account)
                        AccountsManager.suspendSaveAccount(account)
                    } catch (e: CancellationException) {
                        // 取消异常必须原样抛出，以正确终止协程
                        // Cancellation exceptions must be rethrown as-is to terminate the coroutine properly
                        throw e
                    } catch (e: Throwable) {
                        // 区分“需要重新登录”与“普通检查失败”
                        // Distinguish "re-login required" from "ordinary check failure"
                        if (e.isReloginRequired()) throw LaunchReloginRequired(account)
                        throw LaunchCheckFailed(account, e)
                    }
                }
            }

            LaunchTiming.mark("account_ready")
            // Mod 检查任务：生成启动清单，必要时下载补丁后的库
            // Mod check task: generate the launch manifest, and download patched libraries if needed
            addTask(
                icon = R.drawable.ic_extension_outlined,
                title = androidText(R.string.launch_check_mods),
                dispatcher = Dispatchers.IO
            ) { task ->
                LaunchTiming.mark("mods_begin")
                val patchedManifest = checkMods(version)
                val manifest = patchedManifest ?: VersionInfoParser(version)
                    .setInheriting(skipIfNotExists = true)
                    .build()
                val manifestString = GSON.toJson(manifest)

                launchManifest = manifest
                version.launchManifest = manifestString
                LaunchTiming.mark("mods_ready")

                // 若 Mod 检查产生了补丁清单（如 lwjgl3ify），下载补丁后的游戏库
                // If the mod check produced a patched manifest (e.g. lwjgl3ify), download the patched game libraries
                patchedManifest?.let {
                    val libDownloader = GameLibDownloader(
                        downloader = BaseMinecraftDownloader(version.getGameHome()),
                        gameJson = manifestString
                    )
                    libDownloader.schedule(task)
                    libDownloader.download(task)
                }
            }

            // 游戏文件完整性校验与修复（可被版本设置跳过）
            // Game file integrity verification and repair (can be skipped by version settings)
            if (!version.skipGameIntegrityCheck()) {

                addTask(
                    icon = R.drawable.ic_assignment_filled,
                    title = androidText(R.string.minecraft_download_stat_verify_task),
                    task = createGameDownloadTask(
                        context = context,
                        version = version,
                        onError = onError
                    )
                )
            }

            LaunchTiming.mark("files_ready")
            // 最终任务：真正启动游戏
            // Final task: actually launch the game
            addTask(
                icon = R.drawable.ic_rocket_launch_filled,
                title = androidText(R.string.main_launch_game)
            ) { _ ->
                LaunchTiming.mark("jvm_spawn")
                // 选择游戏日志文件：优先使用游戏目录下的 CMCLauncher/latest_game.log，
                // 不存在时回退到启动器全局日志目录
                // Select the game log file: prefer CMCLauncher/latest_game.log under the game directory,
                // falling back to the launcher's global log directory if it does not exist
                val gameLog = File(File(version.getGameDir(), "CMCLauncher"), "latest_game.log")
                    .takeIf { it.isFile }
                    ?: File(PathManager.DIR_LAUNCHER_LOGS, "latest_game.log")
                GameLogTimingWatcher.start(gameLog)
                // 若之前生成过（补丁）清单，重新构建完整继承清单并写回
                // If a (patched) manifest was generated earlier, rebuild the full inherited manifest and write it back
                launchManifest?.let { manifest ->
                    version.launchManifest = GSON.toJson(
                        VersionInfoParser(version)
                            .setManifest(manifest)
                            .setInheriting()
                            .build()
                    )
                }
                runGame(context, version, account)
                exitActivity()
            }
        }
    }

    /**
     * 校验/刷新 Microsoft 账号。
     *
     * 若访问令牌已过期（提前 5 分钟判定）或本地校验失败，则执行刷新流程。
     *
     * Validate/refresh a Microsoft account.
     *
     * If the access token is expired (judged 5 minutes early) or local validation fails, run the refresh flow.
     */
    private suspend fun checkMicrosoftAccount(task: Task, account: Account) {
        val expired = System.currentTimeMillis() > account.expiresAt - 5 * 60 * 1000
        if (expired || !validateAccessToken(account)) {
            account.refreshMicrosoft(task, currentCoroutineContext())
        }
    }

    /**
     * 校验/刷新认证服务器（Yggdrasil 类）账号。
     *
     * 先尝试校验或刷新现有会话，失败则使用保存的账号密码重新登录。
     *
     * Validate/refresh an auth-server (Yggdrasil-like) account.
     *
     * First try to validate or refresh the existing session; on failure, log in again with the stored credentials.
     */
    private suspend fun checkOtherAccount(task: Task, context: Context, account: Account) {
        task.updateMessage(androidText(R.string.account_logging_in, account.username))
        val helper = AuthServerHelper(
            baseUrl = account.otherBaseUrl!!,
            serverName = account.accountType!!,
            email = account.otherAccount!!,
            password = account.otherPassword!!
        )
        if (!helper.validateOrRefresh(context, account)) {
            helper.passwordLogin(context, account)
        }
    }

    /**
     * 创建游戏文件下载/校验任务（VERIFY_AND_REPAIR 模式）。
     *
     * Create the game file download/verification task (VERIFY_AND_REPAIR mode).
     */
    private fun createGameDownloadTask(
        context: Context,
        version: Version,
        onError: (ErrorViewModel.ThrowableMessage) -> Unit
    ): Task {
        return MinecraftDownloader(
            context = context,
            version = version.getVersionInfo()?.minecraftVersion ?: version.getVersionName(),
            customName = version.getVersionName(),
            gameHome = version.getGameHome(),
            mode = DownloadMode.VERIFY_AND_REPAIR,
            onError = { message ->
                onError(
                    ErrorViewModel.ThrowableMessage(
                        title = androidText(R.string.minecraft_download_failed),
                        message = androidText(message)
                    )
                )
            }
        ).getDownloadTask()
    }

    /**
     * 检查版本目录下的 Mod，并据此调整版本配置。
     *
     * - 检测 FPE 模拟器 Mod（写入 version.fpeEmulatorModDetected）；
     * - 若存在启用的 TouchController Mod，则启用触控代理；
     * - 按需应用 lwjgl3ify 补丁，返回补丁后的清单（无补丁时返回 null）。
     *
     * Check the mods in the version directory and adjust the version configuration accordingly.
     *
     * - Detect FPE emulator mods (written to version.fpeEmulatorModDetected);
     * - If an enabled TouchController mod is present, enable the touch proxy;
     * - Apply the lwjgl3ify patch when needed, returning the patched manifest (null when no patch is applied).
     */
    private suspend fun checkMods(version: Version): GameManifest? {
        val modsDir = VersionFolders.MOD.getDir(version.getGameDir())
        val mods = AllModReader(modsDir).readAllLocals()
        version.fpeEmulatorModDetected = detectFpeEmulatorMods(mods)

        if (mods.any { it.id == "touchcontroller" && it.file.isEnabled() }) {
            version.enableTouchProxy = true
        }

        val patched = patchLwjgl3ifyIfNeeded(version, mods)
        return patched
    }
}
