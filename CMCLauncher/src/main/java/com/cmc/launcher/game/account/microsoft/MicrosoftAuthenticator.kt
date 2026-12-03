package com.cmc.launcher.game.account.microsoft

import com.cmc.launcher.BuildKeys
import com.cmc.launcher.game.account.Account
import com.cmc.launcher.game.account.AccountType
import com.cmc.launcher.game.account.AccountsManager
import com.cmc.launcher.game.account.CredentialsExpiredException
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.BLOCKED_IP
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.FREQUENT
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.BANNED
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.BLOCKED_REGION
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.NOT_ACCEPTED_SERVICE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.REACHED_PLAYTIME_LIMIT
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.REQUIRES_PROOF_OF_AGE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.RESTRICTED
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.UNDERAGE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.UNREGISTERED
import com.cmc.launcher.game.account.microsoft.models.DeviceCodeResponse
import com.cmc.launcher.game.account.microsoft.models.MinecraftAuthResponse
import com.cmc.launcher.game.account.microsoft.models.TokenResponse
import com.cmc.launcher.game.account.microsoft.models.XBLProperties
import com.cmc.launcher.game.account.microsoft.models.XBLRequest
import com.cmc.launcher.game.account.microsoft.models.XSTSAuthResult
import com.cmc.launcher.game.account.microsoft.models.XSTSProperties
import com.cmc.launcher.game.account.microsoft.models.XSTSRequest
import com.cmc.launcher.game.account.wardrobe.SkinModelType
import com.cmc.launcher.game.account.yggdrasil.findUsing
import com.cmc.launcher.game.account.yggdrasil.getPlayerProfile
import com.cmc.launcher.game.account.yggdrasil.getSkinModel
import com.cmc.launcher.path.GLOBAL_CLIENT
import com.cmc.launcher.path.GLOBAL_JSON
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.httpPostJson
import com.cmc.launcher.utils.network.safeBodyAsJson
import com.cmc.launcher.utils.network.safeBodyAsText
import com.cmc.launcher.utils.network.submitForm
import com.cmc.launcher.utils.string.toUuidStr
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.ServerResponseException
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import io.ktor.client.request.forms.submitForm as submitFormRequest

// 日志标签
// Log tag
private const val TAG = "MicrosoftAuth"

// OAuth 授权范围列表
// List of OAuth authorization scopes
private val SCOPES = listOf("XboxLive.signin", "offline_access", "openid", "profile", "email")
// 消费者租户（个人微软账号）
// Consumer tenant (personal Microsoft accounts)
private const val TENANT = "/consumers"

// 设备码轮询的最大连续失败次数
// Maximum number of consecutive polling failures for the device code
private const val MAX_CONSECUTIVE_POLL_FAILURES = 5

// 微软 OAuth 认证端点
// Microsoft OAuth authentication endpoint
const val MICROSOFT_AUTH_URL = "https://login.microsoftonline.com"
// 微软 Live 令牌刷新端点
// Microsoft Live token refresh endpoint
const val LIVE_AUTH_URL = "https://login.live.com"
// Xbox Live 认证端点
// Xbox Live authentication endpoint
const val XBL_AUTH_URL = "https://user.auth.xboxlive.com"
// Xbox Secure Token Service 端点
// Xbox Secure Token Service endpoint
const val XSTS_AUTH_URL = "https://xsts.auth.xboxlive.com"
// Minecraft 服务端点
// Minecraft services endpoint
const val MINECRAFT_SERVICES_URL = "https://api.minecraftservices.com"

/**
 * 获取设备码响应（OAuth 2.0 设备授权流程）。
 *
 * 向微软 OAuth 端点发送表单请求，获取设备码与验证 URL，
 * 用户需在浏览器中完成授权。
 *
 * Fetches the device code response (OAuth 2.0 Device Authorization
 * Grant flow).
 *
 * Sends a form request to the Microsoft OAuth endpoint to obtain the
 * device code and verification URL; the user must complete
 * authorization in a browser.
 */
suspend fun fetchDeviceCodeResponse(context: CoroutineContext): DeviceCodeResponse = coroutineScope {
    withRetry {
        submitForm(
            url = "$MICROSOFT_AUTH_URL$TENANT/oauth2/v2.0/devicecode",
            parameters = Parameters.build {
                append("client_id", BuildKeys.OAUTH_CLIENT_ID)
                append("scope", SCOPES.joinToString(" "))
            },
            context = context
        )
    }
}

/**
 * 轮询获取令牌响应（OAuth 2.0 设备授权流程第二步）。
 *
 * 按设备码响应中的间隔轮询令牌端点，直到用户完成授权、
 * 设备码过期或用户离开验证页面。支持 slow_down 降速、
 * 连续失败重试与取消检测。
 *
 * Polls for the token response (second step of the OAuth 2.0 Device
 * Authorization Grant flow).
 *
 * Polls the token endpoint at the interval specified in the device
 * code response until the user completes authorization, the device
 * code expires, or the user leaves the verification page. Supports
 * slow_down throttling, consecutive-failure retries and cancellation
 * detection.
 *
 * @param codeResponse 设备码响应
 * @param context 协程上下文
 * @param tokenUrl 令牌端点 URL
 * @param checkCancelled 取消检测回调（返回 true 表示用户已离开）
 */
suspend fun getTokenResponse(
    codeResponse: DeviceCodeResponse,
    context: CoroutineContext,
    tokenUrl: String = "$MICROSOFT_AUTH_URL$TENANT/oauth2/v2.0/token",
    checkCancelled: suspend (time: Int) -> Boolean
): TokenResponse = coroutineScope {
    var pollingInterval = codeResponse.interval * 1000L
    val expireTime = System.currentTimeMillis() + codeResponse.expiresIn * 1000L

    var cancelled = 0
    suspend fun checkIsReallyCancelled(): Boolean {
        if (checkCancelled(cancelled)) cancelled++
        return cancelled > 1
    }

    var consecutiveFailures = 0

    Logger.debug(TAG, "Polling for token, interval = ${pollingInterval}ms, expires in ${codeResponse.expiresIn}s")

    while (System.currentTimeMillis() < expireTime) {
        context.ensureActive()

        try {
            val (httpResponse, responseBody) = withContext(context) {
                val response = GLOBAL_CLIENT.submitFormRequest(
                    url = tokenUrl,
                    formParameters = Parameters.build {
                        append("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                        append("device_code", codeResponse.deviceCode)
                        append("client_id", BuildKeys.OAUTH_CLIENT_ID)
                        append("tenant", TENANT)
                    }
                ) {
                    contentType(ContentType.Application.FormUrlEncoded)
                    expectSuccess = false
                }
                response to response.safeBodyAsText()
            }
            val response = GLOBAL_JSON.decodeFromString<JsonObject>(responseBody)
            consecutiveFailures = 0

            when (val error = response["error"].text()) {
                "authorization_pending" -> Unit
                "slow_down" -> {
                    pollingInterval += 1000L
                    Logger.debug(TAG, "Slowing down polling to ${pollingInterval}ms")
                }
                else -> {
                    if (response["token_type"]?.jsonPrimitive?.content == "Bearer") {
                        Logger.debug(TAG, "Access token successfully retrieved")
                        return@coroutineScope TokenResponse(
                            accessToken = response["access_token"].text(),
                            refreshToken = response["refresh_token"].text(),
                            expiresIn = response["expires_in"]?.jsonPrimitive?.int ?: 0
                        )
                    }
                    when (httpResponse.status.value) {
                        in 400..499 -> {
                            val exception = ClientRequestException(httpResponse, responseBody)
                            Logger.error(TAG, "Token endpoint rejected the polling request: error = $error", exception)
                            throw exception
                        }
                        !in 200..299 -> throw ServerResponseException(httpResponse, responseBody)
                    }
                    Logger.warning(TAG, "Token endpoint responded without a Bearer token, continuing to poll")
                }
            }
        } catch (e: ClientRequestException) {
            throw e
        } catch (e: CancellationException) {
            Logger.debug(TAG, "Authentication cancelled")
            throw e
        } catch (e: Exception) {

            consecutiveFailures++
            if (consecutiveFailures >= MAX_CONSECUTIVE_POLL_FAILURES ||
                System.currentTimeMillis() + pollingInterval >= expireTime
            ) {
                Logger.error(TAG, "Polling failed $consecutiveFailures time(s) in a row, giving up", e)
                throw e
            }
            Logger.warning(TAG, "Polling failed, will retry in ${pollingInterval}ms: ${e::class.simpleName}: ${e.message}")
        }

        if (checkIsReallyCancelled()) {
            Logger.debug(TAG, "The user left the web page, cancelling the authentication")
            throw CancellationException("Authentication cancelled")
        }

        delay(pollingInterval.milliseconds).also {
            context.ensureActive()
        }
    }
    Logger.warning(TAG, "Device code expired before the user completed authorization")
    throw HttpRequestTimeoutException("Authentication timed out!", expireTime)
}

/**
 * 从客户端请求异常中提取 OAuth 错误码。
 *
 * Extracts the OAuth error code from a client request exception.
 */
private suspend fun ClientRequestException.errorCode(): String? {
    return runCatching {
        response.safeBodyAsJson<JsonObject>()["error"]?.jsonPrimitive?.content
    }.getOrNull()
}

/**
 * 执行完整的微软账号异步认证流程。
 *
 * 依次完成：刷新/获取访问令牌 → XBL 认证 → XSTS 认证 →
 * Minecraft 认证 → 验证游戏所有权 → 创建账号对象。
 *
 * Executes the full asynchronous Microsoft account authentication flow.
 *
 * Steps: refresh/obtain access token → XBL authentication → XSTS
 * authentication → Minecraft authentication → verify game ownership →
 * create the account object.
 *
 * @param authType 认证类型（首次登录或令牌刷新）
 * @param refreshToken 刷新令牌
 * @param accessToken 访问令牌（首次登录时使用）
 * @param context 协程上下文
 * @param statusUpdate 状态更新回调
 * @return 认证完成后创建的账号对象
 */
suspend fun microsoftAuthAsync(
    authType: AuthType,
    refreshToken: String,
    accessToken: String = "NULL",
    context: CoroutineContext,
    statusUpdate: (AsyncStatus) -> Unit,
): Account = coroutineScope {
    val (finalAccessToken, newRefreshToken) = when (authType) {
        AuthType.Refresh -> refreshAccessToken(refreshToken, statusUpdate, context)
        else -> Pair(accessToken, refreshToken)
    }

    Logger.debug(TAG, "Authenticating with Xbox Live (XBL)")
    val xblToken = authenticateXBL(finalAccessToken, statusUpdate)
    Logger.debug(TAG, "Authenticating with Xbox Secure Token Service (XSTS)")
    val xstsToken = authenticateXSTS(xblToken.first, xblToken.second, statusUpdate, context)
    Logger.debug(TAG, "Authenticating with Minecraft services")
    val authResponse = authenticateMinecraft(xstsToken, statusUpdate, context)
    Logger.debug(TAG, "Verifying Minecraft ownership")
    verifyGameOwnership(authResponse.accessToken, statusUpdate)

    return@coroutineScope createAccount(authResponse, newRefreshToken, xblToken.second, statusUpdate)
}

/**
 * 验证访问令牌是否仍然有效。
 *
 * 通过请求玩家 Profile 来验证；401/403 或
 * Minecraft Profile 异常表示令牌已失效。
 *
 * Validates whether the access token is still valid.
 *
 * Validates by requesting the player profile; 401/403 or a
 * Minecraft profile exception indicates the token has expired.
 *
 * @param account 待验证的账号
 * @return 令牌有效返回 true，否则返回 false
 */
suspend fun validateAccessToken(account: Account): Boolean = try {
    getPlayerProfile(MINECRAFT_SERVICES_URL, account.accessToken)
    true
} catch (e: MinecraftProfileException) {
    false
} catch (e: ResponseException) {
    when (e.response.status.value) {
        401, 403 -> false
        else -> throw e
    }
}

/**
 * 使用刷新令牌换取新的访问令牌。
 *
 * 若服务端返回 invalid_grant 错误，则抛出凭据过期异常，
 * 提示用户重新登录。
 *
 * Exchanges a refresh token for a new access token.
 *
 * If the server returns an invalid_grant error, a credentials
 * expired exception is thrown, prompting the user to log in again.
 *
 * @param refreshToken 刷新令牌
 * @param update 状态更新回调
 * @param context 协程上下文
 * @return 新的访问令牌与刷新令牌
 */
private suspend fun refreshAccessToken(
    refreshToken: String,
    update: (AsyncStatus) -> Unit,
    context: CoroutineContext
): Pair<String, String> {
    update(AsyncStatus.GETTING_ACCESS_TOKEN)

    return withRetry {
        try {
            val response = submitForm<JsonObject>(
                url = "$LIVE_AUTH_URL/oauth20_token.srf",
                parameters = Parameters.build {
                    append("client_id", BuildKeys.OAUTH_CLIENT_ID)
                    append("refresh_token", refreshToken)
                    append("grant_type", "refresh_token")
                },
                context = context
            )
            Pair(
                response["access_token"].text(),
                response["refresh_token"]?.jsonPrimitive?.content ?: refreshToken
            )
        } catch (e: ClientRequestException) {

            if (e.errorCode() == "invalid_grant") throw CredentialsExpiredException()
            throw e
        }
    }
}

/**
 * 使用微软访问令牌进行 Xbox Live（XBL）认证。
 *
 * 优先使用 "d=" 前缀的 RpsTicket 格式；若被拒绝（400），
 * 则回退为不带前缀的原始令牌重试。
 *
 * Authenticates with Xbox Live (XBL) using the Microsoft access token.
 *
 * Prefers the "d="-prefixed RpsTicket format; if rejected (400),
 * falls back to retrying with the raw token without the prefix.
 *
 * @param accessToken 微软访问令牌
 * @param update 状态更新回调
 * @return XBL 令牌与用户哈希（uhs）
 */
private suspend fun authenticateXBL(accessToken: String, update: (AsyncStatus) -> Unit): Pair<String, String> {
    update(AsyncStatus.GETTING_XBL_TOKEN)

    suspend fun requestXblToken(rpsTicket: String): Pair<String, String> {
        val requestBody = XBLRequest(
            properties = XBLProperties(
                authMethod = "RPS",
                siteName = "user.auth.xboxlive.com",
                rpsTicket = rpsTicket
            ),
            relyingParty = "http://auth.xboxlive.com",
            tokenType = "JWT"
        )

        val response = GLOBAL_CLIENT.post("$XBL_AUTH_URL/user/authenticate") {
            contentType(ContentType.Application.Json)
            setBody(requestBody)
        }.safeBodyAsJson<JsonObject>()

        val uhs = response["DisplayClaims"]?.jsonObject
            ?.get("xui")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("uhs")?.jsonPrimitive
            ?.content ?: throw Exception("Missing uhs in XBL response")

        return Pair(response["Token"].text(), uhs)
    }

    return withRetry {
        try {
            requestXblToken("d=$accessToken")
        } catch (e: ClientRequestException) {

            if (e.response.status.value == 400) {
                Logger.warning(TAG, "XBL authentication rejected the d= prefixed RpsTicket, retrying without the prefix")
                requestXblToken(accessToken)
            } else throw e
        }
    }
}

/**
 * 使用 XBL 令牌进行 Xbox Secure Token Service（XSTS）认证。
 *
 * 将 XBL 令牌提交给 XSTS 服务，换取用于 Minecraft 服务的
 * 安全令牌。根据 XErr 错误码映射为对应的 Xbox 登录异常
 * （封禁、受限、未注册、区域封锁等）。
 *
 * Authenticates with the Xbox Secure Token Service (XSTS) using the
 * XBL token.
 *
 * Submits the XBL token to the XSTS service to obtain a secure token
 * for the Minecraft services. Maps XErr error codes to the
 * corresponding Xbox login exceptions (banned, restricted,
 * unregistered, region-blocked, etc.).
 *
 * @param xblToken XBL 令牌
 * @param uhs 用户哈希
 * @param update 状态更新回调
 * @param context 协程上下文
 * @return XSTS 认证结果（令牌与 uhs）
 */
private suspend fun authenticateXSTS(
    xblToken: String,
    uhs: String,
    update: (AsyncStatus) -> Unit,
    context: CoroutineContext
): XSTSAuthResult {
    update(AsyncStatus.GETTING_XSTS_TOKEN)

    return withRetry {
        try {
            val response = httpPostJson<JsonObject>(
                url = "$XSTS_AUTH_URL/xsts/authorize",
                body = XSTSRequest(
                    properties = XSTSProperties(
                        sandboxId = "RETAIL",
                        userTokens = listOf(xblToken)
                    ),
                    relyingParty = "rp://api.minecraftservices.com/",
                    tokenType = "JWT"
                ),
                context = context
            )

            XSTSAuthResult(token = response["Token"].text(), uhs = uhs)
        } catch (e: ClientRequestException) {

            val errorBody = runCatching { e.response.safeBodyAsJson<JsonObject>() }.getOrNull()
            when (val xErr = errorBody?.get("XErr").text()) {

                "2148916227" -> throw XboxLoginException(BANNED)
                "2148916229" -> throw XboxLoginException(RESTRICTED)
                "2148916233" -> throw XboxLoginException(UNREGISTERED)
                "2148916234" -> throw XboxLoginException(NOT_ACCEPTED_SERVICE)
                "2148916235" -> throw XboxLoginException(BLOCKED_REGION)
                "2148916236" -> throw XboxLoginException(REQUIRES_PROOF_OF_AGE)
                "2148916237" -> throw XboxLoginException(REACHED_PLAYTIME_LIMIT)
                "2148916238" -> throw XboxLoginException(UNDERAGE)
                else -> {
                    Logger.error(
                        TAG,
                        "XSTS authentication failed: status = ${e.response.status}, XErr = $xErr, message = ${errorBody?.get("Message").text()}"
                    )
                    throw e
                }
            }
        }
    }
}

/**
 * 使用 XSTS 令牌进行 Minecraft 服务认证。
 *
 * 将 XSTS 令牌以 "XBL3.0" 格式提交给 Minecraft 服务，
 * 换取 Minecraft 访问令牌。429 表示请求过于频繁，
 * 403 表示 IP 被封锁。
 *
 * Authenticates with the Minecraft services using the XSTS token.
 *
 * Submits the XSTS token in "XBL3.0" format to the Minecraft
 * services to obtain a Minecraft access token. 429 indicates
 * too many requests; 403 indicates the IP is blocked.
 *
 * @param xstsResult XSTS 认证结果
 * @param update 状态更新回调
 * @param context 协程上下文
 * @return Minecraft 认证响应
 */
private suspend fun authenticateMinecraft(
    xstsResult: XSTSAuthResult,
    update: (AsyncStatus) -> Unit,
    context: CoroutineContext
): MinecraftAuthResponse {
    update(AsyncStatus.AUTHENTICATE_MINECRAFT)

    return withRetry {
        runCatching {
            httpPostJson<MinecraftAuthResponse>(
                url = "$MINECRAFT_SERVICES_URL/authentication/login_with_xbox",
                body = mapOf("identityToken" to "XBL3.0 x=${xstsResult.uhs};${xstsResult.token}"),
                context = context
            )
        }.onFailure { e ->
            if (e is ResponseException) {
                when (e.response.status.value) {
                    429 -> throw MinecraftProfileException(FREQUENT)
                    403 -> throw MinecraftProfileException(BLOCKED_IP)
                }
            }
        }.getOrThrow()
    }
}

/**
 * 验证用户是否拥有 Minecraft 游戏的所有权。
 *
 * 请求 Minecraft 服务的权益（entitlements）接口，
 * 若返回的 items 列表为空，则说明用户未购买游戏，
 * 抛出 NotPurchasedMinecraftException。
 *
 * Verifies whether the user owns the Minecraft game.
 *
 * Requests the Minecraft services entitlements endpoint; if the
 * returned items list is empty, the user has not purchased the
 * game and a NotPurchasedMinecraftException is thrown.
 *
 * @param accessToken Minecraft 访问令牌
 * @param update 状态更新回调
 */
private suspend fun verifyGameOwnership(accessToken: String, update: (AsyncStatus) -> Unit) {
    update(AsyncStatus.VERIFY_GAME_OWNERSHIP)
    withRetry {
        val response = GLOBAL_CLIENT.get("$MINECRAFT_SERVICES_URL/entitlements/mcstore") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (response.safeBodyAsJson<JsonObject>()["items"]?.jsonArray?.isEmpty() != false) {
            throw NotPurchasedMinecraftException()
        }
    }
}

/**
 * 根据认证响应创建（或更新）账号对象。
 *
 * 获取玩家 Profile，若本地已存在相同 profileId 的账号则复用，
 * 否则创建新账号。填充用户名、访问令牌、刷新令牌、
 * 皮肤模型等字段。
 *
 * Creates (or updates) the account object from the authentication
 * response.
 *
 * Fetches the player profile; if an account with the same profileId
 * already exists locally it is reused, otherwise a new account is
 * created. Fills in the username, access token, refresh token,
 * skin model and other fields.
 *
 * @param authResponse Minecraft 认证响应
 * @param refreshToken 刷新令牌
 * @param uhs 用户哈希
 * @param statusUpdate 状态更新回调
 * @return 创建或更新后的账号对象
 */
private suspend fun createAccount(
    authResponse: MinecraftAuthResponse,
    refreshToken: String,
    uhs: String,
    statusUpdate: (AsyncStatus) -> Unit
): Account {
    statusUpdate(AsyncStatus.GETTING_PLAYER_PROFILE)

    val profile = getPlayerProfile(
        apiUrl = MINECRAFT_SERVICES_URL,
        accessToken = authResponse.accessToken
    )

    val profileId = profile.id

    val account = AccountsManager.loadFromProfileID(profileId, AccountType.MICROSOFT.tag) ?: Account()

    return account.apply {
        this.username = profile.name
        this.accessToken = authResponse.accessToken
        this.expiresAt = System.currentTimeMillis() + authResponse.expiresIn * 1000
        this.accountType = AccountType.MICROSOFT.tag
        this.clientToken = BuildKeys.LAUNCHER_NAME.toUuidStr().replace("-", "")
        this.profileId = profileId
        this.refreshToken = refreshToken.ifEmpty { "None" }
        this.xUid = uhs
        this.skinModelType = profile.skins.findUsing()?.getSkinModel() ?: SkinModelType.NONE
    }
}

private fun JsonElement?.text() = this?.jsonPrimitive?.content.orEmpty()

private suspend fun <T> withRetry(
    maxRetries: Int = 3,
    initialDelay: Long = 1000,
    maxDelay: Long = 10_000,
    block: suspend () -> T
): T = com.cmc.launcher.utils.network.withRetry(
    "MicrosoftAuthenticator", maxRetries, initialDelay, maxDelay, block
)
