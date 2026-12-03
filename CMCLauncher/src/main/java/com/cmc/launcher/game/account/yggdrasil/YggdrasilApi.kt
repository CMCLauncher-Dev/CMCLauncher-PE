package com.cmc.launcher.game.account.yggdrasil

import com.cmc.launcher.game.account.microsoft.MinecraftProfileException
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.FREQUENT
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.PROFILE_NOT_EXISTS
import com.cmc.launcher.game.account.wardrobe.SkinModelType
import com.cmc.launcher.game.download.engine.BatchDownloader
import com.cmc.launcher.game.version.download.DownloadTask
import com.cmc.launcher.path.GLOBAL_CLIENT
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import com.cmc.launcher.utils.network.safeBodyAsJson
import com.cmc.launcher.utils.network.withRetry
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.headers
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "YggdrasilApi"

/**
 * 上传皮肤到 Yggdrasil 服务器。
 *
 * 以 multipart 表单方式提交皮肤文件，附带模型类型变体。
 *
 * Uploads a skin to the Yggdrasil server.
 *
 * Submits the skin file as a multipart form with the model type variant.
 *
 * @param apiUrl Yggdrasil API 地址
 * @param accessToken 访问令牌
 * @param file 皮肤文件
 * @param modelType 皮肤模型类型
 * @param maxRetries 最大重试次数
 */
suspend fun uploadSkin(
    apiUrl: String,
    accessToken: String,
    file: File,
    modelType: SkinModelType,
    maxRetries: Int = 1
) {
    val skinData = file.readBytes()
    val logTag = "YggdrasilApi.uploadSkin"

    Logger.info(TAG, "$logTag: uploading skin -> ${file.name}")
    withRetry(logTag = logTag, maxRetries = maxRetries) {
        GLOBAL_CLIENT.submitFormWithBinaryData(
            url = "$apiUrl/minecraft/profile/skins",
            formData = formData {
                append("variant", modelType.modelType)
                append("file", skinData, Headers.build {
                    append(HttpHeaders.ContentDisposition, "filename=\"${file.name}\"")
                })
            }
        ) {
            method = HttpMethod.Post
            headers {
                append(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        }
    }
}

/**
 * 切换当前激活的披风。
 *
 * capeId 为空时执行 DELETE 请求重置披风，
 * 否则执行 PUT 请求激活指定披风。
 *
 * Switches the currently active cape.
 *
 * When capeId is blank, a DELETE request resets the cape;
 * otherwise a PUT request activates the specified cape.
 *
 * @param apiUrl Yggdrasil API 地址
 * @param accessToken 访问令牌
 * @param capeId 要激活的披风 ID，为空则重置
 * @param maxRetries 最大重试次数
 */
suspend fun changeCape(
    apiUrl: String,
    accessToken: String,
    capeId: String = "",
    maxRetries: Int = 1
) {
    val url = "$apiUrl/minecraft/profile/capes/active"
    val logTag = "YggdrasilApi.changeCape"

    if (capeId.isBlank()) {

        Logger.info(TAG, "$logTag: reset cape")
        withRetry(logTag = logTag, maxRetries = maxRetries) {
            GLOBAL_CLIENT.request(url) {
                method = HttpMethod.Delete
                headers {
                    append("Authorization", "Bearer $accessToken")
                    append("Content-Type", "application/json")
                }
            }
        }
    } else {
        Logger.info(TAG, "$logTag: capeId -> $capeId")
        withRetry(logTag = logTag, maxRetries = maxRetries) {
            GLOBAL_CLIENT.request(url) {
                method = HttpMethod.Put
                headers {
                    append("Authorization", "Bearer $accessToken")
                    append("Content-Type", "application/json")
                }
                setBody(JsonObject(mapOf("capeId" to JsonPrimitive(capeId))))
            }
        }
    }
}

/**
 * 获取玩家资料。
 *
 * 请求 Yggdrasil 服务器的玩家资料接口，
 * 429 状态码抛出频繁请求异常，404 抛出资料不存在异常。
 *
 * Gets the player profile.
 *
 * Requests the player profile endpoint of the Yggdrasil server.
 * A 429 status throws a frequent-request exception, and 404
 * throws a profile-not-exists exception.
 *
 * @param apiUrl Yggdrasil API 地址
 * @param accessToken 访问令牌
 * @return 玩家资料
 */
suspend fun getPlayerProfile(
    apiUrl: String,
    accessToken: String
) = runCatching {
    GLOBAL_CLIENT.get("$apiUrl/minecraft/profile") {
        header(HttpHeaders.Authorization, "Bearer $accessToken")
    }.safeBodyAsJson<PlayerProfile>()
}.onFailure { e ->
    if (e is ResponseException) {
        when (e.response.status.value) {
            429 -> throw MinecraftProfileException(FREQUENT)
            404 -> throw MinecraftProfileException(PROFILE_NOT_EXISTS)
        }
    }
}.getOrThrow()

/**
 * 批量缓存玩家资料中的所有披风到本地。
 *
 * 已存在且未超过 7 天的本地文件会被跳过，
 * 过期文件会被删除后重新下载。
 *
 * Caches all capes from the player profile to local storage.
 *
 * Existing local files newer than 7 days are skipped;
 * expired files are deleted and re-downloaded.
 *
 * @param profile 玩家资料
 * @param maxThreads 最大并发下载线程数
 */
suspend fun cacheAllCapes(
    profile: PlayerProfile,
    maxThreads: Int = 6
) = runCatching {
    withContext(Dispatchers.IO) {
        val tasks = profile.capes.mapNotNull { cape ->
            val file = cape.getFile(PathManager.DIR_ACCOUNT_CAPE)
            if (file.exists()) {
                if (file.lastModified() + TimeUnit.DAYS.toMillis(7) < System.currentTimeMillis()) {

                    FileUtils.deleteQuietly(file)
                } else {
                    return@mapNotNull null
                }
            }
            DownloadTask(
                urls = listOf(cape.url),
                verifyIntegrity = false,
                targetFile = file
            )
        }

        if (tasks.isNotEmpty()) {
            BatchDownloader(
                requests = tasks.map { it.toRequest() },
                maxConnections = maxThreads,
                retryRounds = 0
            ).run()
        }
    }
}.onFailure { e ->
    if (e is ResponseException) {
        when (e.response.status.value) {
            429 -> throw MinecraftProfileException(FREQUENT)
            404 -> throw MinecraftProfileException(PROFILE_NOT_EXISTS)
        }
    }
}.getOrThrow()

/**
 * 带授权自动刷新的执行包装器。
 *
 * 执行 block 时若遇到 401 Unauthorized，
 * 会调用 onRefreshRequest 刷新令牌后重试一次；
 * 刷新后仍失败则抛出原始异常。
 *
 * An execution wrapper with automatic authorization refresh.
 *
 * When block encounters a 401 Unauthorized response,
 * it calls onRefreshRequest to refresh the token and retries once;
 * if it still fails after refresh, the original exception is thrown.
 *
 * @param block 要执行的操作
 * @param onRefreshRequest 令牌刷新回调
 */
suspend fun executeWithAuthorization(
    block: suspend () -> Unit,
    onRefreshRequest: suspend () -> Unit
) {
    var refreshed = false
    while (true) {
        try {
            block()
            break
        } catch (e: ResponseException) {
            if (e.response.status == HttpStatusCode.Unauthorized) {
                if (refreshed) throw e
                onRefreshRequest()
                refreshed = true
                continue
            } else throw e
        }
    }
}
