package com.cmc.launcher.game.account.microsoft

import com.cmc.launcher.R
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.BANNED
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.BLOCKED_REGION
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.NOT_ACCEPTED_SERVICE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.REACHED_PLAYTIME_LIMIT
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.REQUIRES_PROOF_OF_AGE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.RESTRICTED
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.UNDERAGE
import com.cmc.launcher.game.account.microsoft.XboxLoginException.ExceptionStatus.UNREGISTERED
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText

/**
 * Xbox 登录异常。
 *
 * 在 Xbox Live / XSTS 认证过程中，根据服务端返回的
 * XErr 错误码抛出，用于向用户展示对应的本地化错误信息
 * （封禁、受限、未注册、区域封锁等）。
 *
 * Xbox login exception.
 *
 * Thrown during Xbox Live / XSTS authentication based on the
 * XErr error code returned by the server, so the corresponding
 * localized error message (banned, restricted, unregistered,
 * region-blocked, etc.) can be shown to the user.
 *
 * @property status 异常状态
 */
class XboxLoginException(val status: ExceptionStatus) : RuntimeException() {
    /**
     * 异常状态枚举。
     *
     * Enum of exception statuses.
     */
    enum class ExceptionStatus {
        // 账号被封禁
        // Account is banned
        BANNED,
        // 账号受限
        // Account is restricted
        RESTRICTED,
        // 账号未注册
        // Account is not registered
        UNREGISTERED,
        // 未接受服务条款
        // Service terms not accepted
        NOT_ACCEPTED_SERVICE,
        // 所在区域被封锁
        // Region is blocked
        BLOCKED_REGION,
        // 需要年龄验证
        // Proof of age is required
        REQUIRES_PROOF_OF_AGE,
        // 已达到游戏时长限制
        // Playtime limit has been reached
        REACHED_PLAYTIME_LIMIT,
        // 未成年账号
        // Underage account
        UNDERAGE
    }
}

/**
 * 将异常转换为本地化的错误提示文本。
 *
 * Converts the exception to a localized error message.
 *
 * @return 本地化错误提示文本
 */
fun XboxLoginException.toLocal(): AndroidStringText {
    return androidText(
        when(status) {
            BANNED -> R.string.account_logging_xbox_banned
            RESTRICTED -> R.string.account_logging_xbox_restricted
            UNREGISTERED -> R.string.account_logging_xbox_unregistered
            NOT_ACCEPTED_SERVICE -> R.string.account_logging_xbox_not_accepted_service
            BLOCKED_REGION -> R.string.account_logging_xbox_blocked_region
            REQUIRES_PROOF_OF_AGE -> R.string.account_logging_xbox_requires_proof_of_age
            REACHED_PLAYTIME_LIMIT -> R.string.account_logging_xbox_reached_playtime_limit
            UNDERAGE -> R.string.account_logging_xbox_underage
        }
    )
}
