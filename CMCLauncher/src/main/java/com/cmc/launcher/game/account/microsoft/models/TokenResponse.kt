package com.cmc.launcher.game.account.microsoft.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * OAuth 2.0 令牌响应模型。
 *
 * 对应微软 OAuth 2.0 令牌端点返回的响应数据，
 * 包含访问令牌、刷新令牌和过期时间。
 *
 * OAuth 2.0 token response model.
 *
 * Corresponds to the response data returned by the Microsoft
 * OAuth 2.0 token endpoint, containing the access token,
 * refresh token, and expiration time.
 *
 * @property expiresIn 过期时间（秒）
 * @property accessToken 访问令牌
 * @property refreshToken 刷新令牌
 */
@Serializable
data class TokenResponse(
    @SerialName("expires_in")
    val expiresIn: Int,
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String
)
