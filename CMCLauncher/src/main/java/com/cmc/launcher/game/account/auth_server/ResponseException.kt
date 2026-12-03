package com.cmc.launcher.game.account.auth_server

/**
 * 认证服务器响应异常。
 *
 * 当认证服务器返回非预期的响应（如错误状态码或错误消息）时抛出。
 *
 * @property responseMessage 服务器返回的响应消息
 * @property statusCode HTTP 状态码（可选）
 *
 * Auth server response exception.
 *
 * Thrown when the auth server returns an unexpected response
 * (e.g. an error status code or error message).
 *
 * @property responseMessage The response message returned by the server
 * @property statusCode HTTP status code (optional)
 */
class ResponseException(
    val responseMessage: String,
    val statusCode: Int? = null
) : RuntimeException(
    responseMessage
)
