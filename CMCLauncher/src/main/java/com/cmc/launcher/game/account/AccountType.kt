package com.cmc.launcher.game.account

/**
 * 账号类型。
 *
 * Account type.
 *
 * @property tag 账号类型的标签字符串
 * @property tag The tag string of the account type
 */
enum class AccountType(val tag: String) {
    // 微软账号
    // Microsoft account
    MICROSOFT("Microsoft"),
    // 本地（离线）账号
    // Local (offline) account
    LOCAL("Local")
}
