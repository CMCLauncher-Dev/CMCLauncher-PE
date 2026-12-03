package com.cmc.launcher.game.account.auth_server.models

import com.google.gson.annotations.SerializedName
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Yggdrasil 认证请求数据模型。
 *
 * 用于向认证服务器的 `/authserver/authenticate` 端点
 * 发送登录认证请求。
 *
 * Yggdrasil authentication request data model.
 *
 * Used to send a login authentication request to the
 * `/authserver/authenticate` endpoint of the auth server.
 *
 * @property agent 客户端代理信息（名称与版本）
 * @property username 用户名
 * @property password 密码
 * @property clientToken 客户端令牌（唯一标识启动器）
 * @property requestUser 是否请求返回用户信息
 */
@Serializable
class AuthRequest(
    @SerializedName("agent")
    @SerialName("agent")
    var agent: Agent,
    @SerializedName("username")
    @SerialName("username")
    var username: String,
    @SerializedName("password")
    @SerialName("password")
    var password: String,
    @SerializedName("clientToken")
    @SerialName("clientToken")
    var clientToken: String,
    @SerializedName("requestUser")
    @SerialName("requestUser")
    var requestUser: Boolean
) {
    @Serializable
    class Agent(
        @SerializedName("name")
        @SerialName("name")
        var name: String,
        @SerializedName("version")
        @SerialName("version")
        var version: Int
    )
}
