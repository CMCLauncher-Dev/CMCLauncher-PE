package com.cmc.launcher.game.account

import android.content.Context
import com.cmc.launcher.R
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.context.GlobalContext
import com.cmc.launcher.database.AppDatabase
import com.cmc.launcher.game.account.auth_server.data.AuthServer
import com.cmc.launcher.game.account.auth_server.data.AuthServerDao
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.isNetworkAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.apache.commons.io.FileUtils
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// 日志标签
// Log tag
private const val TAG = "AccountManager"

/**
 * 账号管理器（单例）。
 *
 * 负责账号与 Auth Server 的加载、登录、保存、删除，
 * 以及当前账号状态与衣柜刷新信号的维护。
 * 通过 StateFlow 向 UI 层暴露响应式数据。
 *
 * Account manager (singleton).
 *
 * Responsible for loading, logging in, saving and deleting accounts and
 * Auth Servers, as well as maintaining the current account state and the
 * wardrobe refresh signal. Exposes reactive data to the UI layer via
 * StateFlow.
 */
object AccountsManager {
    // IO 协程作用域，用于后台数据库操作
    // IO coroutine scope for background database operations
    private val scope = CoroutineScope(Dispatchers.IO)

    // 账号列表（线程安全）及其响应式流
    // Account list (thread-safe) and its reactive flow
    private val accountMutex = Mutex()
    private val _accounts get() = _accountsFlow.value
    private val _accountsFlow = MutableStateFlow<List<Account>>(emptyList())
    val accountsFlow = _accountsFlow.asStateFlow()

    // 当前账号的响应式流
    // Reactive flow of the current account
    private val _currentAccountFlow = MutableStateFlow<Account?>(null)
    val currentAccountFlow = _currentAccountFlow.asStateFlow()

    // Auth Server 列表（线程安全）及其响应式流
    // Auth Server list (thread-safe) and its reactive flow
    private val serverMutex = Mutex()
    private val _authServers get() = _authServersFlow.value
    private val _authServersFlow = MutableStateFlow<List<AuthServer>>(emptyList())
    val authServersFlow = _authServersFlow.asStateFlow()

    // 衣柜刷新信号（每次调用 refreshWardrobe 时翻转）
    // Wardrobe refresh signal (toggles on each refreshWardrobe call)
    private val _refreshWardrobe = MutableStateFlow(false)

    val refreshWardrobe = _refreshWardrobe.asStateFlow()

    // 已通过会话验证的账号 UUID 集合（进程内缓存）
    // Set of account UUIDs that have passed session validation (in-process cache)
    private val sessionValidatedAccounts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val database by lazy { AppDatabase.getInstance(GlobalContext) }
    private val accountDao by lazy { database.accountDao() }
    private val authServerDao by lazy { database.authServerDao() }

    /**
     * 重新从数据库加载所有账号（异步）。
     *
     * Reloads all accounts from the database (asynchronously).
     */
    fun reloadAccounts() {
        scope.launch {
            accountMutex.withLock { suspendReloadAccounts() }
        }
    }

    /**
     * 触发衣柜刷新信号（通知 UI 重新拉取皮肤/披风）。
     *
     * Triggers the wardrobe refresh signal (notifies the UI to re-fetch
     * skins/capes).
     */
    fun refreshWardrobe() {
        _refreshWardrobe.update { !it }
    }

    /**
     * 从数据库加载账号并刷新内存列表。
     *
     * 按账号类型优先级、用户名排序；
     * 若当前设置的账号不存在则回退到第一个账号。
     *
     * Loads accounts from the database and refreshes the in-memory list.
     *
     * Sorts by account type priority, then username; falls back to the
     * first account if the currently configured account no longer exists.
     */
    private suspend fun suspendReloadAccounts() {
        // 查询和发布串行执行，读者只会看到完整的排序结果。
        // Serialize reads and publication so consumers see only complete snapshots.
        _accountsFlow.value = accountDao.getAllAccounts().sortedWith(
            compareBy<Account>({ it.accountTypePriority() }, { it.username })
        )

        if (_accounts.isNotEmpty() && !isAccountExists(AllSettings.currentAccount.getValue())) {
            setCurrentAccountInternal(_accounts[0])
        }

        refreshCurrentAccountState()

        Logger.info(TAG, "Loaded ${_accounts.size} accounts")
    }

    /**
     * 重新从数据库加载所有 Auth Server（异步）。
     *
     * 按服务器名称排序后更新响应式流。
     *
     * Reloads all Auth Servers from the database (asynchronously).
     *
     * Sorts by server name before updating the reactive flow.
     */
    fun reloadAuthServers() {
        scope.launch {
            serverMutex.withLock {
                _authServersFlow.value = authServerDao.getAllServers().sortedBy { it.serverName }
            }
            Logger.info(TAG, "Loaded ${_authServers.size} auth servers")
        }
    }

    /**
     * 执行账号登录（异步任务）。
     *
     * 根据账号类型分发到对应的登录流程，
     * 无需登录的账号直接忽略。
     *
     * Performs account login (asynchronous task).
     *
     * Dispatches to the corresponding login flow based on the account
     * type; accounts that require no login are ignored.
     */
    fun performLogin(
        context: Context,
        account: Account,
        onSuccess: suspend (Account, task: Task) -> Unit = { _, _ -> },
        onFailed: (th: Throwable) -> Unit = {}
    ) {
        val task = performLoginTask(context, account, onSuccess, onFailed)
        task?.let { TaskSystem.submitTask(it) }
    }

    /**
     * 创建账号登录任务（不提交）。
     *
     * 返回 null 表示该账号无需登录（如离线账号）。
     *
     * Creates an account login task (without submitting it).
     *
     * Returns null if the account requires no login (e.g. offline).
     */
    fun performLoginTask(
        context: Context,
        account: Account,
        onSuccess: suspend (Account, task: Task) -> Unit = { _, _ -> },
        onFailed: (th: Throwable) -> Unit = {},
        onFinally: () -> Unit = {}
    ): Task? =
        when {
            account.isNoLoginRequired() -> null
            account.isAuthServerAccount() -> {
                otherLogin(context = context, account = account, onSuccess = onSuccess, onFailed = onFailed, onFinally = onFinally)
            }
            account.isMicrosoftAccount() -> {
                microsoftRefresh(account = account, onSuccess = onSuccess, onFailed = onFailed, onFinally = onFinally)
            }
            else -> null
        }

    /**
     * 刷新账号（重新登录并保存）。
     *
     * 仅在网络可用时执行：登录成功后下载皮肤/披风、
     * 标记会话已验证并保存账号。
     *
     * Refreshes an account (re-login and save).
     *
     * Only runs when the network is available: after a successful login it
     * downloads the skin/cape, marks the session as validated and saves
     * the account.
     */
    fun refreshAccount(
        context: Context,
        account: Account,
        onFailed: (th: Throwable) -> Unit = {},
    ) {
        if (isNetworkAvailable(context)) {
            performLogin(
                context = context,
                account = account,
                onSuccess = { account, task ->
                    task.updateMessage(androidText(R.string.account_logging_in_saving))
                    account.downloadYggdrasil()
                    markSessionValidated(account)
                    suspendSaveAccount(account)
                },
                onFailed = onFailed
            )
        }
    }

    // 账号会话是否已通过验证（进程内缓存）
    // Whether the account session has been validated (in-process cache)
    fun isSessionValidated(account: Account): Boolean =
        sessionValidatedAccounts.contains(account.uniqueUUID)

    // 标记账号会话已通过验证
    // Marks the account session as validated
    fun markSessionValidated(account: Account) {
        sessionValidatedAccounts.add(account.uniqueUUID)
    }

    /**
     * 判断启动游戏前是否需要检查/刷新登录状态。
     *
     * 微软账号在令牌临近过期（5 分钟内）时也需要刷新。
     *
     * Determines whether a login check/refresh is needed before launching
     * the game.
     *
     * Microsoft accounts also need a refresh when the token is close to
     * expiring (within 5 minutes).
     */
    fun isLaunchCheckNeeded(account: Account): Boolean = when {
        account.isNoLoginRequired() -> false
        account.isMicrosoftAccount() -> !isSessionValidated(account) ||
                System.currentTimeMillis() > account.expiresAt - 5 * 60 * 1000
        else -> !isSessionValidated(account)
    }

    // 获取当前账号（按设置中的 UUID 查找，找不到则取第一个）
    // Gets the current account (looked up by the configured UUID, falling
    // back to the first account)
    private fun getCurrentAccount(): Account? {
        return _accounts.find {
            it.uniqueUUID == AllSettings.currentAccount.getValue()
        } ?: _accounts.firstOrNull()
    }

    // 设置当前账号并刷新状态流
    // Sets the current account and refreshes the state flow
    fun setCurrentAccount(account: Account) {
        setCurrentAccountInternal(account)
        refreshCurrentAccountState()
    }

    // 将当前账号 UUID 持久化到设置
    // Persists the current account UUID to settings
    private fun setCurrentAccountInternal(account: Account) {
        AllSettings.currentAccount.save(account.uniqueUUID)
    }

    // 刷新当前账号状态流
    // Refreshes the current account state flow
    private fun refreshCurrentAccountState() {
        _currentAccountFlow.update { getCurrentAccount() }
    }

    // 保存账号（异步）
    // Saves an account (asynchronously)
    fun saveAccount(account: Account) {
        scope.launch {
            suspendSaveAccount(account)
        }
    }

    /**
     * 保存账号到数据库（挂起函数）。
     *
     * 保存成功后将其设为当前账号，
     * 最后重新加载账号列表。
     *
     * Saves an account to the database (suspend function).
     *
     * On success it becomes the current account, then the account list is
     * reloaded.
     */
    suspend fun suspendSaveAccount(account: Account) = accountMutex.withLock {
        runCatching {
            accountDao.saveAccount(account)
            Logger.info(TAG, "Saved account: ${account.username}")

            setCurrentAccountInternal(account)
        }.onFailure { e ->
            Logger.error(TAG, "Failed to save account: ${account.username}", e)
        }
        suspendReloadAccounts()
    }

    /**
     * 删除账号（异步）。
     *
     * 同时删除本地皮肤文件，并重新加载账号列表。
     *
     * Deletes an account (asynchronously).
     *
     * Also removes the local skin file and reloads the account list.
     */
    fun deleteAccount(account: Account) {
        scope.launch {
            accountMutex.withLock {
                accountDao.deleteAccount(account)
                FileUtils.deleteQuietly(account.getSkinFile())
                suspendReloadAccounts()
            }
        }
    }

    /**
     * 保存 Auth Server 到数据库（挂起函数）。
     *
     * Saves an Auth Server to the database (suspend function).
     */
    suspend fun saveAuthServer(server: AuthServer) {
        runCatching {
            authServerDao.saveServer(server)
            Logger.info(TAG, "Saved auth server: ${server.serverName} -> ${server.baseUrl}")
        }.onFailure { e ->
            Logger.error(TAG, "Failed to save auth server: ${server.serverName}", e)
        }
        reloadAuthServers()
    }

    /**
     * 删除 Auth Server（异步）。
     *
     * Deletes an Auth Server (asynchronously).
     */
    fun deleteAuthServer(server: AuthServer) {
        scope.launch {
            authServerDao.deleteServer(server)
            reloadAuthServers()
        }
    }

    /**
     * 根据 Profile ID 查找账号。
     *
     * 可选地按账号类型过滤。
     *
     * Finds an account by its Profile ID.
     *
     * Optionally filters by account type.
     */
    fun loadFromProfileID(
        profileId: String,
        accountType: String? = null
    ): Account? =
        _accounts.find { it.profileId == profileId && it.accountType == accountType }

    // 判断指定 UUID 的账号是否存在
    // Checks whether an account with the given UUID exists
    fun isAccountExists(uniqueUUID: String): Boolean {
        return uniqueUUID.isNotEmpty() && _accounts.any { it.uniqueUUID == uniqueUUID }
    }

    // 判断指定 baseUrl 的 Auth Server 是否存在
    // Checks whether an Auth Server with the given baseUrl exists
    fun isAuthServerExists(baseUrl: String): Boolean {
        return baseUrl.isNotEmpty() && _authServers.any { it.baseUrl == baseUrl }
    }
}
