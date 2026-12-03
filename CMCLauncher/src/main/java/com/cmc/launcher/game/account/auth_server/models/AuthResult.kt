package com.cmc.launcher.game.account.auth_server.models

import com.google.gson.annotations.SerializedName
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Yggdrasil 认证结果数据模型。
 *
 * 认证服务器 `/authserver/authenticate` 与
 * `/authserver/refresh` 端点返回的响应数据。
 *
 * Yggdrasil authentication result data model.
 *
 * Response data returned by the `/authserver/authenticate` and
 * `/authserver/refresh` endpoints of the auth server.
 *
 * @property accessToken 访问令牌（用于游戏会话）
 * @property clientToken 客户端令牌
 * @property availableProfiles 可用玩家 Profile 列表
 * @property user 用户信息
 * @property selectedProfile 当前选中的玩家 Profile
 */
@Serializable
class AuthResult(
    @SerializedName("accessToken")
    @SerialName("accessToken")
    val accessToken: String,
    @SerializedName("clientToken")
    @SerialName("clientToken")
    var clientToken: String,
    @SerializedName("availableProfiles")
    @SerialName("availableProfiles")
    var availableProfiles: List<AvailableProfiles>? = null,
    @SerializedName("user")
    @SerialName("user")
    var user: User? = null,
    @SerializedName("selectedProfile")
    @SerialName("selectedProfile")
    var selectedProfile: SelectedProfile? = null
) {
    /**
     * 用户信息。
     *
     * User information.
     *
     * @property id 用户唯一标识
     * @property properties 用户属性（如皮肤等）
     */
    @Serializable
    class User(
        @SerializedName("id")
        @SerialName("id")
        var id: String,
        @SerializedName("properties")
        @SerialName("properties")
        var properties: JsonElement? = null
    )

    /**
     * 当前选中的玩家 Profile。
     *
     * The currently selected player profile.
     *
     * @property id Profile 唯一标识
     * @property name 玩家名称
     */
    @Serializable
    class SelectedProfile(
        @SerializedName("id")
        @SerialName("id")
        var id: String,
        @SerializedName("name")
        @SerialName("name")
        var name: String
    )

    /**
     * 可用玩家 Profile。
     *
     * An available player profile.
     *
     * @property id Profile 唯一标识
     * @property name 玩家名称
     */
    @Serializable
    class AvailableProfiles(
        @SerializedName("id")
        @SerialName("id")
        var id: String,
        @SerializedName("name")
        @SerialName("name")
        var name: String
    )
}
