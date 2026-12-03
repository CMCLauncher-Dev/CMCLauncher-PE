package com.cmc.launcher.game.account.auth_server.models

import com.google.gson.annotations.SerializedName
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Yggdrasil 会话刷新请求数据模型。
 *
 * 用于向认证服务器的 `/authserver/refresh` 端点
 * 发送会话刷新请求。
 *
 * Yggdrasil session refresh request data model.
 *
 * Used to send a session refresh request to the
 * `/authserver/refresh` endpoint of the auth server.
 *
 * @property selectedProfile 选中的玩家 Profile（可选）
 * @property accessToken 当前访问令牌
 * @property clientToken 客户端令牌
 */
@Serializable
class Refresh(
    @SerializedName("selectedProfile")
    @SerialName("selectedProfile")
    var selectedProfile: SelectedProfile? = null,
    @SerializedName("accessToken")
    @SerialName("accessToken")
    var accessToken: String,
    @SerializedName("clientToken")
    @SerialName("clientToken")
    var clientToken: String
) {
    @Serializable
    class SelectedProfile(
        @SerializedName("name")
        @SerialName("name")
        var name: String,
        @SerializedName("id")
        @SerialName("id")
        var id: String
    )
}
