package com.cmc.launcher.game.account.microsoft

import com.cmc.launcher.R
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText

/**
 * 未购买 Minecraft 游戏异常。
 *
 * 在验证游戏所有权时，若用户账号未购买 Minecraft 游戏，
 * 则抛出此异常，用于向用户展示对应的本地化错误信息。
 *
 * Not purchased Minecraft exception.
 *
 * Thrown when verifying game ownership if the user's account has
 * not purchased Minecraft, so the corresponding localized error
 * message can be shown to the user.
 */
class NotPurchasedMinecraftException : RuntimeException()

/**
 * 将异常转换为本地化的错误提示文本。
 *
 * Converts the exception to a localized error message.
 *
 * @return 本地化错误提示文本
 */
fun toLocal(): AndroidStringText {
    return androidText(R.string.account_logging_not_purchased_minecraft)
}
