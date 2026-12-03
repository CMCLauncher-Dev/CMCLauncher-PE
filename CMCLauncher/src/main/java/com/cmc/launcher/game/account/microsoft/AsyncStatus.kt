package com.cmc.launcher.game.account.microsoft

/**
 * 微软账号异步认证流程的状态枚举。
 *
 * 用于在认证过程中向 UI 层反馈当前所处的阶段，
 * 以便更新进度条与提示信息。
 *
 * Enum of the asynchronous Microsoft account authentication flow states.
 *
 * Used to report the current stage of the authentication process to the
 * UI layer, so the progress bar and messages can be updated.
 */
enum class AsyncStatus {
    // 正在获取访问令牌
    // Getting the access token
    GETTING_ACCESS_TOKEN,
    // 正在获取 XBL（Xbox Live）令牌
    // Getting the XBL (Xbox Live) token
    GETTING_XBL_TOKEN,
    // 正在获取 XSTS（Xbox Secure Token Service）令牌
    // Getting the XSTS (Xbox Secure Token Service) token
    GETTING_XSTS_TOKEN,
    // 正在认证 Minecraft 账号
    // Authenticating the Minecraft account
    AUTHENTICATE_MINECRAFT,
    // 正在验证游戏所有权
    // Verifying game ownership
    VERIFY_GAME_OWNERSHIP,
    // 正在获取玩家 Profile
    // Getting the player profile
    GETTING_PLAYER_PROFILE
}
