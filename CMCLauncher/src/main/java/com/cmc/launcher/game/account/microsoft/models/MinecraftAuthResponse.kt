package com.cmc.launcher.game.account.microsoft.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Minecraft 认证响应模型。
 *
 * 对应 Minecraft 服务端认证端点返回的响应数据，
 * 包含访问令牌、令牌类型、过期时间、用户名、
 * 角色、权益（游戏所有权）以及元数据。
 *
 * Minecraft authentication response model.
 *
 * Corresponds to the response data returned by the Minecraft
 * server authentication endpoint, containing the access token,
 * token type, expiration time, username, roles, entitlements
 * (game ownership), and metadata.
 *
 * @property accessToken 访问令牌
 * @property tokenType 令牌类型（默认为 Bearer）
 * @property expiresIn 过期时间（秒）
 * @property username 用户名（可选）
 * @property _rawRoles 原始角色数据（保留用于扩展）
 * @property entitlements 权益列表（用于验证游戏所有权）
 * @property rawMetadata 原始元数据（保留用于扩展）
 */
@Serializable
data class MinecraftAuthResponse(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("token_type")
    val tokenType: String = "Bearer",
    @SerialName("expires_in")
    val expiresIn: Int,
    @SerialName("username")
    val username: String? = null,
    @SerialName("roles")
    private val _rawRoles: JsonElement? = null,
    @SerialName("entitlements")
    val entitlements: List<Entitlement> = emptyList(),
    @SerialName("metadata")
    val rawMetadata: JsonObject? = null
)

/**
 * 权益（Entitlement）模型。
 *
 * 表示用户拥有的某项权益，例如游戏所有权。
 * 通过名称和签名来标识具体的权益。
 *
 * Entitlement model.
 *
 * Represents an entitlement owned by the user, such as game
 * ownership. Identified by its name and signature.
 *
 * @property name 权益名称
 * @property signature 权益签名
 */
@Serializable
data class Entitlement(
    @SerialName("name")
    val name: String,
    @SerialName("signature")
    val signature: String
)
