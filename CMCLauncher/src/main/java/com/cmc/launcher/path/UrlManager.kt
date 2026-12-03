package com.cmc.launcher.path

import com.cmc.launcher.BuildConfig
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.utils.network.ResilientDns
import com.cmc.launcher.utils.network.TLSSecurity
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestPipeline
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import java.util.concurrent.TimeUnit

// 请求 User-Agent 标识：启动器短名/Android_版本号
// Request User-Agent identifier: launcher short name / Android version
val URL_USER_AGENT: String = "${BuildKeys.LAUNCHER_SHORT_NAME}/Android_${BuildConfig.VERSION_NAME}"
// 全局网络超时时间（10 秒）
// Global network timeout (10 seconds)
val TIME_OUT = TimeUnit.SECONDS.toMillis(10L)

// CurseForge API 主机名
// CurseForge API host
const val HOST_CURSEFORGE_API = "api.curseforge.com"
// CurseForge CDN 域名后缀
// CurseForge CDN domain suffix
const val CURSEFORGE_CDN_SUFFIX = "forgecdn.net"

// MC 中文 MOD 站
// MC Chinese mod site
const val URL_MCMOD: String = "https://www.mcmod.cn/"
// Minecraft 官方版本列表（version manifest）
// Official Minecraft version manifest
const val URL_MINECRAFT_VERSION_REPOS: String = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
// Minecraft 官方资源包索引（assets index）
// Official Minecraft assets index
const val URL_MINECRAFT_ASSETS_INDEX: String = "https://launchermeta.mojang.com/v1/packages"
// Minecraft 购买页面（Xbox 商店）
// Minecraft purchase page (Xbox Store)
const val URL_MINECRAFT_PURCHASE = "https://www.xbox.com/games/store/minecraft-java-bedrock-edition-for-pc/9nxp44l49shj"
// 项目主页（GitHub）
// Project homepage (GitHub)
const val URL_PROJECT: String = "https://github.com/CMCLauncher-Dev/CMCLauncher-PE"
// 社区贡献者页面
// Community contributors page
const val URL_COMMUNITY: String = "https://github.com/CMCLauncher-Dev/CMCLauncher-PE/graphs/contributors"

// 渲染器插件（GitHub 发布页）
// Renderer plugins (GitHub releases)
const val URL_GITHUB_RENDERER_PLUGINS = "https://github.com/ShirosakiMio/FCLRendererPlugin/releases/tag/Renderer"
// 驱动插件（GitHub 发布页）
// Driver plugins (GitHub releases)
const val URL_GITHUB_DRIVER_PLUGINS = "https://github.com/FCL-Team/FCLDriverPlugin/releases/tag/Turnip"
// 原生库插件（GitHub 发布页）
// Native library plugins (GitHub releases)
const val URL_GITHUB_NATIVE_LIB_PLUGINS = "https://github.com/CMCLauncher/NativeLibPlugin/releases"

// 渲染器插件（网盘备用下载）
// Renderer plugins (cloud drive fallback)
const val URL_CLOUD_RENDERER_PLUGINS = "https://www.123865.com/s/YLIUVv-hae0v"
// 驱动插件（网盘备用下载）
// Driver plugins (cloud drive fallback)
const val URL_CLOUD_DRIVE_DRIVER_PLUGINS = "https://www.123865.com/s/YLIUVv-3ae0v"
// 原生库插件（网盘备用下载）
// Native library plugins (cloud drive fallback)
const val URL_CLOUD_NATIVE_LIB_PLUGINS = "https://www.123865.com/s/YLIUVv-Hae0v"

/**
 * 判断给定主机名是否属于 CurseForge（API 或 CDN）。
 *
 * Checks whether the given host belongs to CurseForge (API or CDN).
 */
private fun isCurseForgeHost(host: String): Boolean =
    host == HOST_CURSEFORGE_API ||
            host == CURSEFORGE_CDN_SUFFIX ||
            host.endsWith(".$CURSEFORGE_CDN_SUFFIX")

// CurseForge 拦截器：为 CurseForge 请求附加 x-api-key 请求头
// CurseForge interceptor: attaches the x-api-key header to CurseForge requests
private val CURSEFORGE_INTERCEPTOR = Interceptor { chain ->
    val request = chain.request()
    if (isCurseForgeHost(request.url.host)) {
        val apiKey = BuildKeys.CURSEFORGE_API
        if (apiKey.isNotBlank()) {
            val newRequest = request.newBuilder()
                .header("x-api-key", apiKey)
                .build()
            return@Interceptor chain.proceed(newRequest)
        }
    }
    chain.proceed(request)
}

// User-Agent 拦截器：若请求未设置 User-Agent，则补上默认值
// User-Agent interceptor: fills in the default User-Agent when missing
private val USER_AGENT_INTERCEPTOR = Interceptor { chain ->
    val request = chain.request()
    if (request.header("User-Agent") != null) {
        chain.proceed(request)
    } else {
        val newRequest = request.newBuilder()
            .header("User-Agent", URL_USER_AGENT)
            .build()
        chain.proceed(newRequest)
    }
}

// 全局 JSON 配置：忽略未知字段、显式输出 null、对输入值做强制转换
// Global JSON config: ignore unknown keys, explicit nulls, coerce input values
val GLOBAL_JSON = Json {
    ignoreUnknownKeys = true
    explicitNulls = true
    coerceInputValues = true
}

// 图片加载专用 HTTP 客户端（懒加载）
// HTTP client dedicated to image loading (lazy)
val IMAGE_LOADER_CLIENT: HttpClient by lazy {
    HttpClient(OkHttp) {
        engine {
            preconfigured = createOkHttpClientBuilder().build()
        }
    }
}

// 全局 Ktor HTTP 客户端：带超时、JSON 协商、默认 User-Agent，
// 并对 CurseForge 请求附加 API Key
// Global Ktor HTTP client: with timeout, JSON negotiation, default User-Agent,
// and API key attachment for CurseForge requests
val GLOBAL_CLIENT = HttpClient(OkHttp) {
    install(HttpTimeout) {
        requestTimeoutMillis = TIME_OUT
    }
    install(ContentNegotiation) {
        json(GLOBAL_JSON)
    }
    expectSuccess = true

    defaultRequest {
        header(HttpHeaders.UserAgent, URL_USER_AGENT)
    }
    engine {

        preconfigured = createOkHttpClientBuilder().build()
    }
}.apply {
    requestPipeline.intercept(HttpRequestPipeline.State) {
        if (isCurseForgeHost(context.url.host)) {
            val apiKey = BuildKeys.CURSEFORGE_API
            if (apiKey.isNotBlank()) {
                context.header("x-api-key", apiKey)
            }
        }
    }
}

/**
 * 创建带默认 User-Agent 的 OkHttp 请求构建器（无请求体）。
 *
 * Creates an OkHttp request builder with the default User-Agent (no body).
 */
fun createRequestBuilder(url: String): Request.Builder {
    return createRequestBuilder(url, null)
}

/**
 * 创建带默认 User-Agent 的 OkHttp 请求构建器；
 * 若提供 [body]，则构建为 POST 请求。
 *
 * Creates an OkHttp request builder with the default User-Agent;
 * builds a POST request when [body] is provided.
 */
fun createRequestBuilder(url: String, body: RequestBody?): Request.Builder {
    val request = Request.Builder().url(url).header("User-Agent", URL_USER_AGENT)
    body?.let{ request.post(it) }
    return request
}

/**
 * 创建通用 OkHttp 客户端构建器：
 * 使用弹性 DNS、自定义 TLS、HTTP/1.1、全局超时，
 * 并挂载 CurseForge 与 User-Agent 拦截器。
 * 可通过 [action] 追加自定义配置。
 *
 * Creates a general-purpose OkHttp client builder:
 * resilient DNS, custom TLS, HTTP/1.1, global timeout,
 * with the CurseForge and User-Agent interceptors attached.
 * Additional configuration can be applied via [action].
 */
fun createOkHttpClientBuilder(action: (OkHttpClient.Builder) -> Unit = { }): OkHttpClient.Builder {
    return OkHttpClient.Builder()
        .dns(ResilientDns)
        .sslSocketFactory(TLSSecurity.sslSocketFactory, TLSSecurity.trustManager)
        .protocols(listOf(Protocol.HTTP_1_1))
        .callTimeout(TIME_OUT, TimeUnit.MILLISECONDS)
        .addInterceptor(CURSEFORGE_INTERCEPTOR)
        .addInterceptor(USER_AGENT_INTERCEPTOR)
        .apply(action)
}

// 下载专用 OkHttp 客户端（懒加载），使用 HTTP/1.1
// Download-dedicated OkHttp client (lazy), using HTTP/1.1
val DOWNLOAD_OKHTTP_CLIENT: OkHttpClient by lazy {
    buildDownloadClient(listOf(Protocol.HTTP_1_1))
}

/**
 * 构建下载专用 OkHttp 客户端：
 * 大连接池（64 连接 / 5 分钟）、较长的读写超时、
 * 连接失败自动重试，适合大文件下载场景。
 *
 * Builds a download-dedicated OkHttp client:
 * large connection pool (64 connections / 5 minutes), longer read/write
 * timeouts, and automatic retry on connection failure — suited for
 * large file downloads.
 */
private fun buildDownloadClient(
    allowedProtocols: List<Protocol>?,
    readTimeoutMillis: Long = 15_000L
): OkHttpClient {
    return OkHttpClient.Builder()
        .dns(ResilientDns)
        .sslSocketFactory(TLSSecurity.sslSocketFactory, TLSSecurity.trustManager)
        .apply { allowedProtocols?.let { protocols(it) } }
        .connectionPool(ConnectionPool(64, 5, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(CURSEFORGE_INTERCEPTOR)
        .addInterceptor(USER_AGENT_INTERCEPTOR)
        .build()

}
