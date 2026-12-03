package com.cmc.launcher.game.account.auth_server

import android.content.Context
import com.google.gson.Gson
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.R
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.auth_server.models.AuthRequest
import com.cmc.launcher.game.account.auth_server.models.AuthResult
import com.cmc.launcher.game.account.auth_server.models.Refresh
import com.cmc.launcher.path.GLOBAL_CLIENT
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.safeBodyAsJson
import com.cmc.launcher.utils.network.safeBodyAsText
import com.cmc.launcher.utils.string.decodeUnicode
import com.cmc.launcher.utils.string.toUuidStr
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Objects

// 日志标签
// Log tag
private const val TAG = "AuthServerApi"

/**
 * Yggdrasil 认证服务器 API 客户端。
 *
 * 封装第三方（Yggdrasil 协议）认证服务器的
 * 登录、令牌刷新与会话验证等 HTTP 接口。
 *
 * Yggdrasil auth server API client.
 *
 * Wraps the HTTP endpoints of a third-party (Yggdrasil protocol)
 * auth server for login, token refresh and session validation.
 *
 * @param baseUrl 认证服务器基础地址（自动去除末尾斜杠）
 */
class AuthServerApi(private var baseUrl: String) {
    // 规范化 URL：去除末尾的斜杠
    // Normalizes the URL: strips a trailing slash
    fun formatUrl(baseUrl: String): String {
        var url = baseUrl
        if (baseUrl.endsWith("/")) {
            url = baseUrl.dropLast(1)
        }
        return url
    }

    init {
        baseUrl = formatUrl(baseUrl)
    }

    /**
     * 使用用户名/密码登录认证服务器。
     *
     * 向 `/authserver/authenticate` 端点发送认证请求，
     * 返回包含访问令牌、刷新令牌与玩家信息的 [AuthResult]。
     *
     * Logs in to the auth server with a username/password.
     *
     * Sends an authentication request to the `/authserver/authenticate`
     * endpoint and returns an [AuthResult] containing the access token,
     * refresh token and player information.
     */
    @Throws(IOException::class)
    suspend fun authenticate(context: Context, userName: String, password: String): AuthResult {
        requireBaseUrl(context)

        val authRequest = AuthRequest(
            username = userName,
            password = password,
            agent = AuthRequest.Agent(
                name = "Minecraft",
                version = 1
            ),
            requestUser = true,
            clientToken = BuildKeys.LAUNCHER_NAME.toUuidStr().replace("-", "")
        )

        return requestAuth(Gson().toJson(authRequest), "/authserver/authenticate")
    }

    /**
     * 登录认证服务器（带回调）。
     *
     * 成功时调用 [onSuccess]，失败时调用 [onFailed]；
     * 协程取消异常会直接向上抛出。
     *
     * Logs in to the auth server (with callbacks).
     *
     * Invokes [onSuccess] on success and [onFailed] on failure;
     * coroutine cancellation exceptions are rethrown.
     */
    @Throws(IOException::class)
    suspend fun login(
        context: Context,
        userName: String,
        password: String,
        onSuccess: suspend (AuthResult) -> Unit = {},
        onFailed: suspend (th: Throwable) -> Unit = {}
    ) {
        try {
            onSuccess(authenticate(context, userName, password))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailed(e)
        }
    }

    /**
     * 使用现有令牌刷新会话。
     *
     * 向 `/authserver/refresh` 端点发送刷新请求；
     * [select] 为 true 时附带所选玩家 Profile 信息。
     *
     * Refreshes the session using existing tokens.
     *
     * Sends a refresh request to the `/authserver/refresh` endpoint;
     * when [select] is true, the selected player profile is included.
     */
    @Throws(IOException::class)
    suspend fun refreshToken(context: Context, account: Account, select: Boolean): AuthResult {
        requireBaseUrl(context)

        val refresh = Refresh(
            clientToken = account.clientToken,
            accessToken = account.accessToken
        )

        if (select) {
            refresh.selectedProfile = Refresh.SelectedProfile(
                name = account.username,
                id = account.profileId
            )
        }

        return requestAuth(Gson().toJson(refresh), "/authserver/refresh")
    }

    /**
     * 刷新会话（带回调）。
     *
     * 成功时调用 [onSuccess]，失败时调用 [onFailed]；
     * 协程取消异常会直接向上抛出。
     *
     * Refreshes the session (with callbacks).
     *
     * Invokes [onSuccess] on success and [onFailed] on failure;
     * coroutine cancellation exceptions are rethrown.
     */
    @Throws(IOException::class)
    suspend fun refresh(
        context: Context,
        account: Account,
        select: Boolean,
        onSuccess: suspend (AuthResult) -> Unit = {},
        onFailed: suspend (th: Throwable) -> Unit = {}
    ) {
        try {
            onSuccess(refreshToken(context, account, select))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailed(e)
        }
    }

    /**
     * 验证当前会话令牌是否仍然有效。
     *
     * 向 `/authserver/validate` 端点发送验证请求；
     * 返回 403 时视为无效（返回 false），
     * 其他客户端错误则抛出 [ResponseException]。
     *
     * Validates whether the current session token is still valid.
     *
     * Sends a validation request to the `/authserver/validate` endpoint;
     * a 403 response is treated as invalid (returns false),
     * other client errors throw a [ResponseException].
     */
    @Throws(IOException::class)
    suspend fun validate(context: Context, account: Account): Boolean {
        requireBaseUrl(context)

        return withContext(Dispatchers.IO) {
            try {
                val response = GLOBAL_CLIENT.post("$baseUrl/authserver/validate") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        Gson().toJson(
                            Refresh(
                                clientToken = account.clientToken,
                                accessToken = account.accessToken
                            )
                        )
                    )
                }
                response.status.isSuccess()
            } catch (e: ClientRequestException) {
                if (e.response.status.value == 403) false
                else throw ResponseException(e.response.getErrorMessage(), e.response.status.value)
            }
        }
    }

    // 校验 baseUrl 是否已设置，未设置则抛出异常
    // Validates that baseUrl is set; throws an exception if not
    private fun requireBaseUrl(context: Context) {
        if (Objects.isNull(baseUrl)) {
            throw ResponseException(context.getString(R.string.account_other_login_baseurl_not_set))
        }
    }

    /**
     * 发送认证/刷新请求的通用方法。
     *
     * 向 [url] 端点发送 POST 请求，
     * 成功时解析 JSON 响应为 [AuthResult]，
     * 失败时抛出 [ResponseException]。
     *
     * Generic method for sending authentication/refresh requests.
     *
     * Sends a POST request to the [url] endpoint;
     * on success, parses the JSON response into an [AuthResult];
     * on failure, throws a [ResponseException].
     */
    private suspend fun requestAuth(data: String, url: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val response = GLOBAL_CLIENT.post(baseUrl + url) {
                contentType(ContentType.Application.Json)
                setBody(data)
            }
            if (response.status.isSuccess()) response.safeBodyAsJson()
            else throw ResponseException(response.getErrorMessage(), response.status.value)
        } catch (e: ClientRequestException) {
            throw ResponseException(e.response.getErrorMessage(), e.response.status.value)
        }
    }

    // 从 HTTP 响应中提取格式化的错误信息（含状态码）
    // Extracts a formatted error message (with status code) from an HTTP response
    private suspend fun HttpResponse.getErrorMessage(): String {
        return "(${status.value}) ${parseError(this)}"
    }

    /**
     * 解析错误响应体中的错误消息。
     *
     * 依次尝试从 JSON 响应的 `errorMessage` 和 `message` 字段提取错误文本，
     * 并处理 Unicode 转义序列。解析失败时返回 "Unknown error"。
     *
     * Parses the error message from an error response body.
     *
     * Attempts to extract the error text from the `errorMessage` and `message`
     * fields of the JSON response, handling Unicode escape sequences.
     * Returns "Unknown error" if parsing fails.
     */
    private suspend fun parseError(response: HttpResponse): String {
        return try {
            val json = response.safeBodyAsJson<JsonObject>()
            var message = when {
                "errorMessage" in json -> json["errorMessage"]?.jsonPrimitive?.content ?: "Unknown error"
                "message" in json -> json["message"]?.jsonPrimitive?.content ?: "Unknown error"
                else -> "Unknown error"
            }
            if (message.contains("\\u")) {
                message = decodeUnicode(message.replace("\\\\u", "\\u"))
            }
            message
        } catch (e: Exception) {
            Logger.error(TAG, "Failed to parse error", e)
            "Unknown error"
        }
    }
}

/**
 * 获取认证服务器信息页面内容。
 *
 * 向指定 [url] 发送 GET 请求，
 * 成功（HTTP 200）时返回响应文本，否则返回 null。
 *
 * Fetches the auth server info page content.
 *
 * Sends a GET request to the given [url];
 * returns the response text on success (HTTP 200), otherwise null.
 */
suspend fun getAuthServeInfo(url: String): String? = withContext(Dispatchers.IO) {
    val response = GLOBAL_CLIENT.get(url)
    if (response.status == HttpStatusCode.OK) {
        response.safeBodyAsText()
    } else {
        null
    }
}
