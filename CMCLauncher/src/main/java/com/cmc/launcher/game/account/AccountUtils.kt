package com.cmc.launcher.game.account

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.cmc.launcher.R
import com.cmc.launcher.context.COPY_LABEL_DEVICE_CODE
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.game.account.auth_server.AuthServerHelper
import com.cmc.launcher.game.account.auth_server.ResponseException
import com.cmc.launcher.game.account.auth_server.data.AuthServer
import com.cmc.launcher.game.account.auth_server.getAuthServeInfo
import com.cmc.launcher.game.account.microsoft.AsyncStatus
import com.cmc.launcher.game.account.microsoft.AuthType
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException
import com.cmc.launcher.game.account.microsoft.NotPurchasedMinecraftException
import com.cmc.launcher.game.account.microsoft.XboxLoginException
import com.cmc.launcher.game.account.microsoft.fetchDeviceCodeResponse
import com.cmc.launcher.game.account.microsoft.getTokenResponse
import com.cmc.launcher.game.account.microsoft.microsoftAuthAsync
import com.cmc.launcher.game.account.microsoft.toLocal
import com.cmc.launcher.path.DOWNLOAD_OKHTTP_CLIENT
import com.cmc.launcher.path.URL_USER_AGENT
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.ui.screens.content.elements.MicrosoftLoginOperation
import com.cmc.launcher.utils.copyText
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.toLocal
import com.cmc.launcher.viewmodel.ErrorViewModel
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.net.ConnectException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.util.Locale
import java.util.Objects
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import io.ktor.client.plugins.ResponseException as KtorResponseException

// 日志标签
// Log tag
private const val TAG = "AccountUtils"

/**
 * 是否为第三方 Auth Server 账号。
 *
 * Whether this is a third-party Auth Server account.
 */
fun Account.isAuthServerAccount(): Boolean {
    return !isLocalAccount() && !Objects.isNull(otherBaseUrl) && otherBaseUrl != "0"
}

// 是否为微软账号
// Whether this is a Microsoft account
fun Account.isMicrosoftAccount(): Boolean {
    return accountType == AccountType.MICROSOFT.tag
}

// 是否为本地（离线）账号
// Whether this is a local (offline) account
fun Account.isLocalAccount(): Boolean {
    return accountType == AccountType.LOCAL.tag
}

// 是否无需登录（null 或本地账号）
// Whether no login is required (null or local account)
fun Account?.isNoLoginRequired(): Boolean {
    return this == null || isLocalAccount()
}

// 是否允许更换皮肤（微软或本地账号）
// Whether skin changes are allowed (Microsoft or local accounts)
fun Account.isSkinChangeAllowed(): Boolean {
    return isMicrosoftAccount() || isLocalAccount()
}

/**
 * 账号类型排序优先级（用于账号列表排序）。
 *
 * 微软账号优先级最高（0），未知类型排最后。
 *
 * Sort priority of the account type (used for sorting the account list).
 *
 * Microsoft accounts have the highest priority (0); unknown types sort
 * last.
 */
fun Account.accountTypePriority(): Int {
    return when (this.accountType) {
        AccountType.MICROSOFT.tag -> 0
        null -> Int.MAX_VALUE
        else -> 1
    }
}

// 微软登录任务的 ID
// ID of the Microsoft login task
private const val MICROSOFT_LOGGING_TASK = "microsoft_logging_task"

// 是否正在进行微软登录
// Whether a Microsoft login is currently in progress
fun isMicrosoftLogging() = TaskSystem.containsTask(MICROSOFT_LOGGING_TASK)

/**
 * 启动微软账号登录流程（设备码方式）。
 *
 * 流程：获取设备码 -> 打开验证页面（内置 Web 或系统浏览器）
 * -> 轮询令牌 -> 完成微软认证 -> 保存账号。
 *
 * Starts the Microsoft account login flow (device code method).
 *
 * Flow: fetch device code -> open the verification page (built-in Web or
 * system browser) -> poll for the token -> complete Microsoft
 * authentication -> save the account.
 */
fun microsoftLogin(
    context: Context,
    useSystemBrowser: Boolean,
    toWeb: (url: String) -> Unit,
    toSystemBrowser: (url: String) -> Unit,
    backToMain: () -> Unit,
    checkIfInWebScreen: () -> Boolean,
    updateOperation: (MicrosoftLoginOperation) -> Unit,
    showToast: (AndroidStringText, duration: Int) -> Unit,
    submitError: (ErrorViewModel.ThrowableMessage) -> Unit,
    onSuccess: () -> Unit = {}
) {
    val task = Task.runTask(
        id = MICROSOFT_LOGGING_TASK,
        dispatcher = Dispatchers.IO,
        task = { task ->
            Logger.info(TAG, "Starting Microsoft account login")
            task.updateProgress(-1f)
            task.updateMessage(androidText(R.string.account_microsoft_fetch_device_code))
            val deviceCode = fetchDeviceCodeResponse(coroutineContext)
            Logger.debug(TAG, "Device code received, verification url: ${deviceCode.verificationUrl}, expires in ${deviceCode.expiresIn}s")
            withContext(Dispatchers.Main) {
                copyText(COPY_LABEL_DEVICE_CODE, deviceCode.userCode, context, false)
            }
            showToast(
                androidText(R.string.account_microsoft_coped_device_code, deviceCode.userCode),
                Toast.LENGTH_SHORT
            )
            if (useSystemBrowser) {
                toSystemBrowser(deviceCode.verificationUrl)
            } else {
                toWeb(deviceCode.verificationUrl)
            }
            task.updateProgress(-1f)
            task.updateMessage(androidText(R.string.account_microsoft_get_token, deviceCode.userCode))
            val tokenResponse = getTokenResponse(deviceCode, coroutineContext) { time ->
                if (useSystemBrowser) {

                    false
                } else {
                    (!checkIfInWebScreen()).also { exit ->
                        if (exit && time > 0) {

                            Logger.debug(TAG, "User left the web page during device code polling")
                            showToast(
                                androidText(R.string.account_microsoft_exit_by_user),
                                Toast.LENGTH_LONG
                            )
                        }
                    }
                }
            }
            if (!useSystemBrowser) {
                backToMain()
            }
            val account = microsoftAuth(
                AuthType.Access,
                tokenResponse.refreshToken,
                tokenResponse.accessToken,
                coroutineContext = coroutineContext,
                updateProgress = task::updateProgress,
                updateMessage = task::updateMessage,
            )
            task.updateMessage(androidText(R.string.account_logging_in_saving))
            account.downloadYggdrasil()
            AccountsManager.saveAccount(account)
            AccountsManager.markSessionValidated(account)
            Logger.info(TAG, "Microsoft account login successful: ${account.username}")
            onSuccess()
        },
        onError = { th ->
            if (th !is CancellationException) {
                Logger.error(TAG, "Microsoft account login failed", th)
            }
            when (th) {
                is HttpRequestTimeoutException -> androidText(R.string.account_logging_time_out)
                is NotPurchasedMinecraftException -> toLocal()
                is MinecraftProfileException -> th.toLocal()
                is XboxLoginException -> th.toLocal()
                is UnknownHostException, is UnresolvedAddressException -> androidText(R.string.error_network_unreachable)
                is ConnectException -> androidText(R.string.error_connection_failed)
                is KtorResponseException -> th.toLocal()
                is CancellationException -> { null }
                else -> {
                    androidText(
                        th.localizedMessage ?: th.message ?: th::class.qualifiedName ?: "Unknown error"
                    )
                }
            }?.let { message ->
                submitError(
                    ErrorViewModel.ThrowableMessage(
                        title = androidText(R.string.account_logging_in_failed),
                        message = message
                    )
                )
            }
        },
        onFinally = {
            updateOperation(MicrosoftLoginOperation.None)
        }
    )

    TaskSystem.submitTask(task)
}

/**
 * 执行微软认证（挂起函数）。
 *
 * 根据认证类型（Access/Refresh）完成令牌交换、
 * XBL/XSTS 令牌获取、Minecraft 认证与游戏所有权验证，
 * 并通过回调更新进度与提示信息。
 *
 * Performs Microsoft authentication (suspend function).
 *
 * Depending on the auth type (Access/Refresh) it completes the token
 * exchange, XBL/XSTS token retrieval, Minecraft authentication and game
 * ownership verification, updating progress and messages via the
 * callback.
 */
private suspend fun microsoftAuth(
    authType: AuthType,
    refreshToken: String,
    accessToken: String = "NULL",
    coroutineContext: CoroutineContext,
    updateProgress: (Float) -> Unit,
    updateMessage: (AndroidStringText?) -> Unit,
): Account {
    return microsoftAuthAsync(authType, refreshToken, accessToken, coroutineContext) { asyncStatus ->
        when (asyncStatus) {
            AsyncStatus.GETTING_ACCESS_TOKEN -> {
                updateProgress(0.25f)
                updateMessage(androidText(R.string.account_microsoft_getting_access_token))
            }
            AsyncStatus.GETTING_XBL_TOKEN -> {
                updateProgress(0.4f)
                updateMessage(androidText(R.string.account_microsoft_getting_xbl_token))
            }
            AsyncStatus.GETTING_XSTS_TOKEN -> {
                updateProgress(0.55f)
                updateMessage(androidText(R.string.account_microsoft_getting_xsts_token))
            }
            AsyncStatus.AUTHENTICATE_MINECRAFT -> {
                updateProgress(0.7f)
                updateMessage(androidText(R.string.account_microsoft_authenticate_minecraft))
            }
            AsyncStatus.VERIFY_GAME_OWNERSHIP -> {
                updateProgress(0.85f)
                updateMessage(androidText(R.string.account_microsoft_verify_game_ownership))
            }
            AsyncStatus.GETTING_PLAYER_PROFILE -> {
                updateProgress(1f)
                updateMessage(androidText(R.string.account_microsoft_getting_player_profile))
            }
        }
    }
}

/**
 * 刷新微软账号（使用 Refresh Token 重新认证）。
 *
 * 若该账号已有刷新任务在运行则返回 null。
 *
 * Refreshes a Microsoft account (re-authenticates with the refresh token).
 *
 * Returns null if a refresh task for this account is already running.
 */
fun microsoftRefresh(
    account: Account,
    onSuccess: suspend (Account, Task) -> Unit,
    onFailed: (th: Throwable) -> Unit = {},
    onFinally: () -> Unit = {}
): Task? {
    if (TaskSystem.containsTask(account.profileId)) return null

    return Task.runTask(
        id = account.profileId,
        dispatcher = Dispatchers.IO,
        task = { task ->
            account.refreshMicrosoft(task, coroutineContext)
            onSuccess(account, task)
        },
        onError = { e ->
            if (e is CancellationException) return@runTask
            onFailed(e)
        },
        onFinally = onFinally
    )
}

/**
 * 使用 Refresh Token 刷新微软账号（挂起函数）。
 *
 * 刷新成功后将新的令牌与 Profile 信息写回当前账号。
 *
 * Refreshes a Microsoft account using the refresh token (suspend
 * function).
 *
 * On success the new tokens and profile info are written back to the
 * current account.
 */
suspend fun Account.refreshMicrosoft(
    task: Task,
    coroutineContext: CoroutineContext = Dispatchers.IO
) {
    val newAcc = microsoftAuth(
        AuthType.Refresh,
        refreshToken,
        accessToken,
        coroutineContext = coroutineContext,
        updateProgress = task::updateProgress,
        updateMessage = task::updateMessage,
    )
    apply {
        this.accessToken = newAcc.accessToken
        this.clientToken = newAcc.clientToken
        this.profileId = newAcc.profileId
        this.username = newAcc.username
        this.refreshToken = newAcc.refreshToken
        this.xUid = newAcc.xUid
    }
}

/**
 * 第三方 Auth Server 账号登录。
 *
 * 若该账号已有登录任务在运行则返回 null。
 *
 * Third-party Auth Server account login.
 *
 * Returns null if a login task for this account is already running.
 */
fun otherLogin(
    context: Context,
    account: Account,
    onSuccess: suspend (Account, task: Task) -> Unit = { _, _ -> },
    onFailed: (th: Throwable) -> Unit = {},
    onFinally: () -> Unit = {}
): Task? {
    if (TaskSystem.containsTask(account.uniqueUUID)) return null

    return AuthServerHelper(
        baseUrl = account.otherBaseUrl!!,
        serverName = account.accountType!!,
        email = account.otherAccount!!,
        password = account.otherPassword!!,
        onSuccess = onSuccess,
        onFailed = onFailed,
        onFinally = onFinally
    ).justLogin(context, account)
}

// 判断异常是否表示需要重新登录（凭据过期或 403）
// Determines whether the exception indicates a re-login is required
// (expired credentials or 403)
fun Throwable.isReloginRequired(): Boolean {
    return this is CredentialsExpiredException ||
            (this is ResponseException && statusCode == 403)
}

/**
 * 将账号相关异常转换为本地化的错误提示文本。
 *
 * Converts an account-related exception into a localized error message.
 */
fun accountErrorText(th: Throwable): AndroidStringText = when (th) {
    is NotPurchasedMinecraftException -> toLocal()
    is MinecraftProfileException -> th.toLocal()
    is XboxLoginException -> th.toLocal()
    is HttpRequestTimeoutException -> androidText(R.string.error_timeout)
    is UnknownHostException, is UnresolvedAddressException -> androidText(R.string.error_network_unreachable)
    is ConnectException -> androidText(R.string.error_connection_failed)
    is KtorResponseException -> th.toLocal()
    is ResponseException -> androidText(th.responseMessage)
    else -> {
        Logger.error(TAG, "An unknown exception was caught!", th)
        androidText(
            th.localizedMessage ?: th.message ?: th::class.qualifiedName ?: "Unknown error"
        )
    }
}

/**
 * 创建并保存一个本地（离线）账号。
 *
 * Creates and saves a local (offline) account.
 */
fun localLogin(userName: String, userUUID: String?) {
    val account = if (userUUID != null) {
        Account(
            username = userName,
            profileId = userUUID,
            accountType = AccountType.LOCAL.tag
        )
    } else {

        Account(
            username = userName,
            accountType = AccountType.LOCAL.tag
        )
    }
    AccountsManager.saveAccount(account)
}

// 用于将 32 位无连字符 UUID 字符串格式化为标准形式的正则
// Regex used to format a 32-char hyphen-less UUID string into the
// standard form
private val regex = Regex("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})")

// 将无连字符的 UUID 字符串解析为 UUID
// Parses a hyphen-less UUID string into a UUID
fun accountUUID(input: String): UUID {
    val formatted = regex.replace(input, "$1-$2-$3-$4-$5")
    return UUID.fromString(formatted)
}

// 将 UUID 转换为无连字符的字符串
// Converts a UUID to a hyphen-less string
fun accountUUID(input: UUID): String {
    return input.toString().replace("-", "")
}

// 根据用户名生成离线模式下的确定性 UUID
// Generates a deterministic UUID for offline mode from the username
fun getUUIDFromUserName(username: String): UUID {
    return UUID.nameUUIDFromBytes(("OfflinePlayer:$username").toByteArray(Charsets.UTF_8))
}

/**
 * 添加第三方 Auth Server（异步任务）。
 *
 * 解析服务器完整 URL（支持 Nide8 通行证 ID），
 * 获取服务器元信息后保存。
 *
 * Adds a third-party Auth Server (asynchronous task).
 *
 * Resolves the full server URL (supports Nide8 passport IDs), fetches
 * the server meta info and saves it.
 */
fun addOtherServer(
    serverUrl: String,
    onThrowable: (Throwable) -> Unit = {}
) {
    val task = Task.runTask(
        task = { task ->
            task.updateProgress(-1f)
            task.updateMessage(androidText(R.string.account_other_login_getting_full_url))
            val isNide8 = isValidPassportId(serverUrl)
            val fullServerUrl = if (isNide8) {

                "https://auth.mc-user.com:233/$serverUrl"
            } else {
                tryGetFullServerUrl(serverUrl)
            }
            ensureActive()
            task.updateProgress(0.5f)
            task.updateMessage(androidText(R.string.account_other_login_getting_server_info))
            runCatching {
                getAuthServeInfo(fullServerUrl)
            }.onFailure { th ->
                Logger.error(TAG, "Failed to get server info", th)
                onThrowable(th)
            }.getOrNull()?.let { data ->
                JSONObject(data).optJSONObject("meta")?.let { meta ->
                    if (AccountsManager.isAuthServerExists(fullServerUrl)) {

                        return@runTask
                    }
                    val server = AuthServer(
                        serverName = meta.optString("serverName"),
                        baseUrl = fullServerUrl,
                        register = if (!isNide8) {
                            meta.optJSONObject("links")?.optString("register") ?: ""
                        } else "https://login.mc-user.com:233/$serverUrl"
                    )
                    task.updateProgress(0.8f)
                    task.updateMessage(androidText(R.string.account_other_login_saving_server))
                    AccountsManager.saveAuthServer(server)
                    task.updateProgress(1f)
                    task.updateMessage(androidText(R.string.generic_done))
                }
            }
        },
        onError = { e ->
            onThrowable(e)
            Logger.error(TAG, "Failed to add auth server", e)
        }
    )

    TaskSystem.submitTask(task)
}

/**
 * 获取账号类型的显示名称（可组合函数）。
 *
 * Gets the display name of the account type (composable function).
 */
@Composable
fun getAccountTypeName(account: Account): String {
    return if (account.isMicrosoftAccount()) {
        stringResource(R.string.account_type_microsoft)
    } else if (account.isAuthServerAccount()) {
        account.accountType ?: "Unknown"
    } else {
        stringResource(R.string.account_type_local)
    }
}

/**
 * 尝试解析 Auth Server 的完整 URL。
 *
 * 会探测响应头中的 x-authlib-injector-api-location 以重定向到
 * 实际 API 位置；失败时返回补全 https 后的原始 URL。
 *
 * Tries to resolve the full URL of an Auth Server.
 *
 * Probes the x-authlib-injector-api-location response header to
 * redirect to the actual API location; falls back to the original URL
 * with https added on failure.
 */
fun tryGetFullServerUrl(baseUrl: String): String {
    fun String.addSlashIfMissing(): String {
        if (!endsWith("/")) return "$this/"
        return this
    }

    val initialUrl = addHttpsIfMissing(baseUrl)

    fun probe(url: String): Response =
        DOWNLOAD_OKHTTP_CLIENT.newCall(
            Request.Builder().url(url).header("User-Agent", URL_USER_AGENT).build()
        ).execute()

    return runCatching {
        var finalUrl = initialUrl

        probe(finalUrl).use { response ->
            response.header("x-authlib-injector-api-location")?.let { ali ->
                val resolved = response.request.url.resolve(ali)?.toString()?.addSlashIfMissing()
                if (resolved != null && resolved != finalUrl.addSlashIfMissing()) {
                    finalUrl = resolved
                }
            }
        }

        finalUrl.addSlashIfMissing()
    }.getOrElse { e ->
        Logger.error(TAG, "Failed to get full server url", e)
        initialUrl
    }
}

// 若 URL 缺少协议前缀则补全 https，并统一转为小写
// Adds the https prefix if the URL lacks a protocol, and lowercases it
private fun addHttpsIfMissing(baseUrl: String): String {
    return if (!baseUrl.startsWith("http://", true) && !baseUrl.startsWith("https://")) {
        "https://$baseUrl".lowercase(Locale.ROOT)
    } else baseUrl.lowercase(Locale.ROOT)
}

// 判断是否为合法的 Nide8 通行证 ID（32 位十六进制字符串）
// Checks whether the input is a valid Nide8 passport ID (32 hex chars)
private fun isValidPassportId(id: String): Boolean {
    val pattern = Regex("^[0-9a-f]{32}$", RegexOption.IGNORE_CASE)
    return pattern.matches(id)
}
