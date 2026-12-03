package com.cmc.launcher.game.account.microsoft

import com.cmc.launcher.R
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.BLOCKED_IP
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.FREQUENT
import com.cmc.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.PROFILE_NOT_EXISTS
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText

/**
 * Minecraft 玩家 Profile 异常。
 *
 * 在请求 Minecraft 玩家 Profile 或服务端点时，
 * 根据服务端返回的错误状态抛出，用于向用户展示
 * 对应的本地化错误信息。
 *
 * Minecraft player profile exception.
 *
 * Thrown when requesting the Minecraft player profile or
 * service endpoints, based on the error status returned by
 * the server, so the corresponding localized error message
 * can be shown to the user.
 *
 * @property status 异常状态
 */
class MinecraftProfileException(val status: ExceptionStatus) : RuntimeException() {
    /**
     * 异常状态枚举。
     *
     * Enum of exception statuses.
     */
    enum class ExceptionStatus {
        // 请求过于频繁（429）
        // Too many requests (429)
        FREQUENT,
        // IP 被封锁（403）
        // IP is blocked (403)
        BLOCKED_IP,
        // 玩家 Profile 不存在
        // Player profile does not exist
        PROFILE_NOT_EXISTS
    }
}

/**
 * 将异常转换为本地化的错误提示文本。
 *
 * Converts the exception to a localized error message.
 *
 * @return 本地化错误提示文本
 */
fun MinecraftProfileException.toLocal(): AndroidStringText {
    return androidText(
        when (status) {
            FREQUENT -> R.string.account_logging_frequent
            BLOCKED_IP -> R.string.account_logging_blocked_ip
            PROFILE_NOT_EXISTS -> R.string.account_logging_profile_not_exists
        }
    )
}
