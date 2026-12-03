package com.cmc.launcher.game.account.auth_server

import android.content.Context
import com.cmc.launcher.R
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.AccountsManager
import com.cmc.launcher.game.account.auth_server.data.AuthServer
import com.cmc.launcher.game.account.auth_server.models.AuthResult
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import java.util.Objects

// 日志标签
// Log tag
private const val TAG = "AuthServerHelper"

/**
 * 第三方（Yggdrasil 协议）认证服务器登录辅助类。
 *
 * 封装了与第三方认证服务器交互的完整登录流程，
 * 包括密码登录、会话验证/刷新、角色选择与账号信息更新。
 *
 * Third-party (Yggdrasil protocol) auth server login helper.
 *
 * Encapsulates the complete login flow with a third-party auth server,
 * including password login, session validation/refresh, role selection
 * and account info updates.
 *
 * @param baseUrl 认证服务器基础地址
 * @param serverName 认证服务器名称
 * @param email 登录邮箱/用户名
 * @param password 登录密码
 * @param onSuccess 登录成功回调
 * @param onFailed 登录失败回调
 * @param onFinally 登录结束回调（无论成功或失败）
 */
class AuthServerHelper(
    private val baseUrl: String,
    private val serverName: String,
    private val email: String,
    private val password: String,
    private val onSuccess: suspend (Account, Task) -> Unit = { _, _ -> },
    private val onFailed: (th: Throwable) -> Unit = {},
    private val onFinally: () -> Unit = {}
) {
    /**
     * 辅助构造函数，直接从 [AuthServer] 对象获取服务器信息。
     *
     * Convenience constructor that takes server info directly from an
     * [AuthServer] object.
     */
    constructor(
        server: AuthServer,
        email: String,
        password: String,
        onSuccess: suspend (Account, Task) -> Unit = { _, _ -> },
        onFailed: (th: Throwable) -> Unit = {},
        onFinally: () -> Unit = {}
    ): this(server.baseUrl, server.serverName, email, password, onSuccess, onFailed, onFinally)

    // 认证服务器 API 客户端实例
    // Auth server API client instance
    private val apiServer = AuthServerApi(baseUrl)

    /**
     * 创建并执行登录任务。
     *
     * 向认证服务器发送登录请求，根据返回结果区分
     * 单角色（[onlyOneRole]）和多角色（[hasMultipleRoles]）两种情况。
     *
     * Creates and executes a login task.
     *
     * Sends a login request to the auth server and distinguishes between
     * single-role ([onlyOneRole]) and multi-role ([hasMultipleRoles])
     * responses.
     *
     * @param context Android 上下文
     * @param taskId 任务 ID（用于去重）
     * @param loggingString 登录提示中显示的服务器名称
     * @param onlyOneRole 单角色登录成功回调
     * @param hasMultipleRoles 多角色登录成功回调（需用户选择角色）
     */
    private fun login(
        context: Context,
        taskId: String? = null,
        loggingString: String = serverName,
        onlyOneRole: suspend (AuthResult, Task) -> Unit = { _, _ -> },
        hasMultipleRoles: suspend (AuthResult, Task) -> Unit = { _, _ -> }
    ) : Task {
        return Task.runTask(
            id = taskId,
            dispatcher = Dispatchers.IO,
            task = { task ->
                apiServer.login(
                    context, email, password,
                    onSuccess = { authResult ->
                        if (!Objects.isNull(authResult.selectedProfile)) {
                            onlyOneRole(authResult, task)
                        } else if (!Objects.isNull(authResult.availableProfiles)) {
                            hasMultipleRoles(authResult, task)
                        }
                    },
                    onFailed = onFailed
                )
            },
            onError = { e ->
                Logger.error(TAG, "An exception was encountered while performing the login task.", e)
                onFailed(e)
            },
            onFinally = onFinally
        ).apply {
            updateMessage(
                androidText(R.string.account_logging_in, loggingString)
            )
        }
    }

    /**
     * 将认证结果写入账号对象。
     *
     * 更新账号的访问令牌、客户端令牌、服务器地址、
     * 凭据、类型、用户名与 Profile ID。
     *
     * Writes the authentication result into the account object.
     *
     * Updates the account's access token, client token, server URL,
     * credentials, type, username and profile ID.
     */
    private fun updateAccountInfo(
        account: Account,
        authResult: AuthResult,
        userName: String,
        profileId: String
    ) {
        account.apply {
            this.accessToken = authResult.accessToken
            this.clientToken = authResult.clientToken
            this.otherBaseUrl = baseUrl
            this.otherAccount = email
            this.otherPassword = password
            this.accountType = serverName
            this.username = userName
            this.profileId = profileId
        }
    }

    /**
     * 验证或刷新当前会话。
     *
     * 先尝试验证令牌是否有效，若无效则尝试刷新；
     * 刷新失败且状态码为 403 时返回 false，
     * 其他错误则向上抛出。
     *
     * Validates or refreshes the current session.
     *
     * First tries to validate the token; if invalid, attempts a refresh.
     * Returns false if the refresh fails with a 403 status code;
     * other errors are rethrown.
     */
    suspend fun validateOrRefresh(context: Context, account: Account): Boolean {
        if (apiServer.validate(context, account)) return true

        return try {
            val authResult = apiServer.refreshToken(context, account, select = true)
            account.accessToken = authResult.accessToken
            true
        } catch (e: ResponseException) {
            if (e.statusCode == 403) false else throw e
        }
    }

    /**
     * 使用密码登录并匹配指定角色。
     *
     * 执行认证后，优先匹配已选中的 Profile；
     * 若未匹配则从可用 Profile 列表中查找，
     * 找不到则抛出 [ResponseException]。
     *
     * Logs in with a password and matches the specified role.
     *
     * After authentication, first tries to match the selected profile;
     * if not matched, searches the available profiles list;
     * throws [ResponseException] if not found.
     */
    suspend fun passwordLogin(context: Context, account: Account) {
        val authResult = apiServer.authenticate(context, account.otherAccount!!, password)
        val selected = authResult.selectedProfile
        val matchedName: String
        val matchedId: String
        if (selected != null && selected.id == account.profileId) {
            matchedId = selected.id
            matchedName = selected.name
        } else {
            val profile = authResult.availableProfiles?.find { it.id == account.profileId }
                ?: throw ResponseException(context.getString(R.string.account_other_login_role_not_found))
            matchedId = profile.id
            matchedName = profile.name
        }
        updateAccountInfo(account, authResult, matchedName, matchedId)
    }

    // 根据 Profile ID 从本地加载已有账号，不存在则返回空账号
    // Loads an existing account from local storage by profile ID;
    // returns an empty account if not found
    private fun loadFromProfileID(profileId: String): Account {
        return AccountsManager.loadFromProfileID(profileId, serverName) ?: Account()
    }

    /**
     * 创建新账号（支持多角色选择）。
     *
     * 执行登录任务，若服务器返回多个角色则通过
     * [selectRole] 回调让用户选择，选择后刷新令牌并保存账号。
     *
     * Creates a new account (supports multi-role selection).
     *
     * Executes a login task; if the server returns multiple roles,
     * the user is prompted to select one via the [selectRole] callback,
     * after which the token is refreshed and the account is saved.
     *
     * @param context Android 上下文
     * @param selectRole 角色选择回调，参数为可用角色列表和选择回调
     */
    fun createNewAccount(
        context: Context,
        selectRole: (List<AuthResult.AvailableProfiles>, (AuthResult.AvailableProfiles) -> Unit) -> Unit
    ) {
        val task = login(
            context,
            onlyOneRole = { authResult, task ->
                val profileId = authResult.selectedProfile!!.id
                val account: Account = loadFromProfileID(profileId)
                updateAccountInfo(account, authResult, authResult.selectedProfile!!.name, profileId)
                onSuccess(account, task)
            },
            hasMultipleRoles = { authResult, _ ->
                selectRole(authResult.availableProfiles!!) { selectedProfile ->
                    val profileId = selectedProfile.id
                    val account: Account = loadFromProfileID(profileId)
                    updateAccountInfo(account, authResult, selectedProfile.name, profileId)
                    refresh(context, account)
                }
            }
        )
        TaskSystem.submitTask(task)
    }

    /**
     * 使用已有账号直接登录（不创建新账号）。
     *
     * 执行登录任务并验证返回的角色是否与当前账号匹配；
     * 若角色不匹配则调用 [onFailed] 报告错误。
     *
     * Logs in directly with an existing account (does not create a new one).
     *
     * Executes a login task and verifies that the returned role matches
     * the current account; if the role does not match, [onFailed] is
     * called to report the error.
     *
     * @param context Android 上下文
     * @param account 要登录的已有账号
     * @return 登录任务
     */
    fun justLogin(context: Context, account: Account): Task {
        fun roleNotFound() {
            onFailed(ResponseException(context.getString(R.string.account_other_login_role_not_found)))
        }

        return login(
            context,
            onlyOneRole = { authResult, task ->
                if (authResult.selectedProfile!!.id != account.profileId) {
                    roleNotFound()
                    return@login
                }
                updateAccountInfo(account, authResult, authResult.selectedProfile!!.name, authResult.selectedProfile!!.id)
                onSuccess(account, task)
            },
            hasMultipleRoles = { authResult, task ->
                authResult.availableProfiles!!.forEach { profile ->
                    if (profile.id == account.profileId) {

                        updateAccountInfo(account, authResult, profile.name, profile.id)
                        onSuccess(account, task)
                        return@login
                    }
                }
                roleNotFound()
            },
            taskId = account.uniqueUUID,
            loggingString = account.username
        )
    }

    /**
     * 刷新账号令牌（内部方法）。
     *
     * 创建刷新任务，成功后更新账号的访问令牌
     * 并调用 [onSuccess] 回调。
     *
     * Refreshes the account token (internal method).
     *
     * Creates a refresh task; on success, updates the account's access
     * token and invokes the [onSuccess] callback.
     */
    private fun refresh(context: Context, account: Account) {
        val task = Task.runTask(
            task = { task ->
                apiServer.refresh(context, account, true,
                    onSuccess = { authResult ->
                        account.accessToken = authResult.accessToken
                        onSuccess(account, task)
                    },
                    onFailed = onFailed
                )
            },
            onError = { e ->
                Logger.error(TAG, "An exception was encountered while performing the refresh task.", e)
                onFailed(e)
            }
        ).apply {
            updateMessage(
                androidText(R.string.account_other_login_select_role_logging, account.username)
            )
        }

        TaskSystem.submitTask(task)
    }
}
