package com.cmc.launcher.game.account.microsoft.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 设备码登录响应模型。
 *
 * 对应微软 OAuth 2.0 设备授权流程（Device Code Flow）中
 * 服务端返回的响应数据，包含用户需要输入的设备码、
 * 验证网址、过期时间、轮询间隔以及提示信息。
 *
 * Device code login response model.
 *
 * Corresponds to the server response in the Microsoft OAuth 2.0
 * Device Authorization Grant flow, containing the user code to
 * enter, the verification URL, expiration time, polling interval,
 * and the message to display.
 *
 * @property userCode 用户需要输入的设备码
 * @property deviceCode 设备码（用于轮询令牌）
 * @property verificationUrl 用户验证网址
 * @property expiresIn 过期时间（秒）
 * @property interval 轮询间隔（秒）
 * @property message 提示信息
 */
@Serializable
data class DeviceCodeResponse(
    @SerialName("user_code")
    val userCode: String,
    @SerialName("device_code")
    val deviceCode: String,
    @SerialName("verification_uri")
    val verificationUrl: String,
    @SerialName("expires_in")
    val expiresIn: Int,
    @SerialName("interval")
    val interval: Int,
    @SerialName("message")
    val message: String
)
